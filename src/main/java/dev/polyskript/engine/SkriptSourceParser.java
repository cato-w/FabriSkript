package dev.polyskript.engine;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Pattern;

/** Parses Skript source into indentation-aware sections and statements. */
public final class SkriptSourceParser {
    private static final Pattern EVENT = Pattern.compile("(?i)^on\\s+.+:$");
    private static final Pattern COMMAND = Pattern.compile("(?i)^command\\s+/.+:$");

    private SkriptSourceParser() { }

    public static Program parse(String source, String fileName) {
        if (source == null) throw new IllegalArgumentException(fileName + ":1: script source is missing.");

        List<Trigger> triggers = new ArrayList<>();
        MutableTrigger trigger = null;
        Deque<MutableSection> sections = new ArrayDeque<>();
        String[] lines = source.split("\\R", -1);

        for (int index = 0; index < lines.length; index++) {
            String raw = lines[index];
            if (raw.isBlank()) continue;
            if (raw.stripLeading().startsWith("#")) continue;

            int indentation = indentation(raw, fileName, index + 1);
            String text = raw.strip();

            if (indentation == 0) {
                if (trigger != null) {
                    triggers.add(trigger.freeze());
                }
                sections.clear();
                TriggerType type;
                if (EVENT.matcher(text).matches()) type = TriggerType.EVENT;
                else if (COMMAND.matcher(text).matches()) type = TriggerType.COMMAND;
                else throw syntaxError(fileName, index + 1, "Expected an event or command trigger.");
                trigger = new MutableTrigger(type, text, index + 1);
                continue;
            }

            if (trigger == null) throw syntaxError(fileName, index + 1, "A statement must be inside an event or command.");
            while (!sections.isEmpty() && indentation <= sections.peek().indentation) sections.pop();
            int parentIndentation = sections.isEmpty() ? 0 : sections.peek().indentation;
            if (indentation <= parentIndentation) {
                throw syntaxError(fileName, index + 1, "This line is indented at the same level as its parent.");
            }

            List<Node> children = sections.isEmpty() ? trigger.body : sections.peek().children;
            if (text.endsWith(":")) {
                MutableSection section = new MutableSection(text, index + 1, indentation);
                children.add(section);
                sections.push(section);
            } else {
                children.add(new Statement(text, index + 1));
            }
        }

        if (trigger != null) triggers.add(trigger.freeze());
        if (triggers.isEmpty()) throw syntaxError(fileName, 1, "No event or command trigger was found.");
        return new Program(fileName, List.copyOf(triggers));
    }

    private static int indentation(String line, String fileName, int lineNumber) {
        int columns = 0;
        boolean sawSpace = false;
        boolean sawTab = false;
        for (int index = 0; index < line.length(); index++) {
            char character = line.charAt(index);
            if (character == ' ') {
                sawSpace = true;
                columns++;
            } else if (character == '\t') {
                sawTab = true;
                columns += 4 - (columns % 4);
            } else {
                break;
            }
        }
        if (sawSpace && sawTab) throw syntaxError(fileName, lineNumber, "Do not mix tabs and spaces for indentation.");
        return columns;
    }

    private static IllegalArgumentException syntaxError(String fileName, int line, String message) {
        return new IllegalArgumentException(fileName + ":" + line + ": " + message);
    }

    private static List<Node> freezeNodes(List<Node> nodes) {
        List<Node> frozen = new ArrayList<>(nodes.size());
        for (Node node : nodes) {
            frozen.add(node instanceof MutableSection section ? section.freeze() : node);
        }
        return List.copyOf(frozen);
    }

    public enum TriggerType { EVENT, COMMAND }

    public interface Node {
        int line();
    }

    public record Statement(String text, int line) implements Node { }

    public record Section(String header, int line, List<Node> children) implements Node {
        public Section {
            children = List.copyOf(children);
        }
    }

    public record Trigger(TriggerType type, String header, int line, List<Node> body) {
        public Trigger {
            body = List.copyOf(body);
        }
    }

    public record Program(String fileName, List<Trigger> triggers) {
        public Program {
            triggers = List.copyOf(triggers);
        }
    }

    private static final class MutableTrigger {
        private final TriggerType type;
        private final String header;
        private final int line;
        private final List<Node> body = new ArrayList<>();

        private MutableTrigger(TriggerType type, String header, int line) {
            this.type = type;
            this.header = header;
            this.line = line;
        }

        private Trigger freeze() {
            return new Trigger(type, header, line, freezeNodes(body));
        }
    }

    private static final class MutableSection implements Node {
        private final String header;
        private final int line;
        private final int indentation;
        private final List<Node> children = new ArrayList<>();

        private MutableSection(String header, int line, int indentation) {
            this.header = header;
            this.line = line;
            this.indentation = indentation;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public String text() {
            return header;
        }

        private Section freeze() {
            return new Section(header, line, freezeNodes(children));
        }
    }
}
