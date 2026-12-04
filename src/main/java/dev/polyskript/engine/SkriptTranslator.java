package dev.polyskript.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Translates the supported built-in Skript subset into the same restricted runtime
 * used by JavaScript. Unsupported syntax fails with a line-specific diagnostic.
 */
public final class SkriptTranslator {
    private static final Pattern EVENT = Pattern.compile("on\\s+(?:player\\s+)?(join|quit|leave|chat|death|respawn|block\\s+break|break|mine):", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMMAND = Pattern.compile("command\\s+/([a-z0-9_-]{1,32}):", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEND = Pattern.compile("send\\s+(.+?)\\s+to\\s+player", Pattern.CASE_INSENSITIVE);
    private static final Pattern GIVE_ITEM = Pattern.compile("give\\s+(?:(\\d{1,2})\\s+(?:of\\s+)?)?([a-z0-9_.-]+(?::[a-z0-9_./-]+)?)\\s+to\\s+player", Pattern.CASE_INSENSITIVE);
    private static final Pattern GIVE_ITEM_TO_PLAYER = Pattern.compile("give\\s+player\\s+(?:(\\d{1,2})\\s+)?([a-z0-9_.-]+(?::[a-z0-9_./-]+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BROADCAST = Pattern.compile("broadcast\\s+(.+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOG = Pattern.compile("log\\s+(.+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SET_VARIABLE = Pattern.compile("set\\s+\\{([A-Za-z0-9_.-]{1,64})}\\s+to\\s+(.+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE_VARIABLE = Pattern.compile("delete\\s+\\{([A-Za-z0-9_.-]{1,64})}", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE_LIST = Pattern.compile("delete\\s+\\{([A-Za-z0-9_.-]{1,64})::\\*}", Pattern.CASE_INSENSITIVE);
    private static final Pattern ADD_LIST = Pattern.compile("add\\s+(.+?)\\s+to\\s+\\{([A-Za-z0-9_.-]{1,64})::\\*}", Pattern.CASE_INSENSITIVE);
    private static final Pattern REMOVE_LIST = Pattern.compile("remove\\s+(.+?)\\s+from\\s+\\{([A-Za-z0-9_.-]{1,64})::\\*}", Pattern.CASE_INSENSITIVE);
    private static final Pattern ADD_NUMBER = Pattern.compile("add\\s+([0-9]{1,9}(?:\\.[0-9]{1,6})?)\\s+to\\s+\\{([A-Za-z0-9_.-]{1,64})}", Pattern.CASE_INSENSITIVE);
    private static final Pattern REMOVE_NUMBER = Pattern.compile("remove\\s+([0-9]{1,9}(?:\\.[0-9]{1,6})?)\\s+from\\s+\\{([A-Za-z0-9_.-]{1,64})}", Pattern.CASE_INSENSITIVE);
    private static final Pattern CANCEL = Pattern.compile("(un)?cancel\\s+event", Pattern.CASE_INSENSITIVE);
    private static final Pattern IF = Pattern.compile("if\\s+(.+?)\\s+(is greater than or equal to|is less than or equal to|is not equal to|is equal to|is greater than|is less than|does not contain|is not|contains|is)\\s+(.+):", Pattern.CASE_INSENSITIVE);
    private static final Pattern IF_LIST_IN = Pattern.compile("if\\s+(.+?)\\s+(is not in|is in)\\s+\\{([A-Za-z0-9_.-]{1,64})::\\*}:", Pattern.CASE_INSENSITIVE);
    private static final Pattern IF_LIST_CONTAINS = Pattern.compile("if\\s+\\{([A-Za-z0-9_.-]{1,64})::\\*}\\s+(does not contain|contains)\\s+(.+):", Pattern.CASE_INSENSITIVE);
    private static final Pattern IF_SET = Pattern.compile("if\\s+\\{([A-Za-z0-9_.-]{1,64})(::\\*)?}\\s+is\\s+(not\\s+)?set:", Pattern.CASE_INSENSITIVE);
    private static final Pattern IF_OPERATOR = Pattern.compile("if\\s+player\\s+is\\s+(not\\s+)?op:", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOP = Pattern.compile("loop\\s+(.+):", Pattern.CASE_INSENSITIVE);
    private static final Pattern LIST_LOOP = Pattern.compile("\\{([A-Za-z0-9_.-]{1,64})::\\*}");
    private static final Pattern LIST_NAME = Pattern.compile("\\{([A-Za-z0-9_.-]{1,64})::\\*}");
    private static final Pattern PLACEHOLDER = Pattern.compile("%(player(?:'s name)?|message|event-block|block|arg-[1-9][0-9]*|arguments|loop-value|loop-number|loop-iteration|loop-index|\\{[A-Za-z0-9_.-]{1,64}})%", Pattern.CASE_INSENSITIVE);

    private SkriptTranslator() { }

    public static String translate(String source, String fileName) {
        StringBuilder output = new StringBuilder();
        Block block = null;
        List<FlowFrame> flow = new ArrayList<>();
        int generatedLoopId = 0;
        String[] lines = source.split("\\R", -1);
        for (int index = 0; index < lines.length; index++) {
            String raw = lines[index];
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int indentation = raw.length() - raw.stripLeading().length();
            if (indentation == 0) {
                while (!flow.isEmpty()) {
                    output.append("}\n");
                    flow.remove(flow.size() - 1);
                }
                if (block != null) output.append("});\n");
                Matcher event = EVENT.matcher(line);
                Matcher command = COMMAND.matcher(line);
                if (event.matches()) {
                    String type = event.group(1).toLowerCase();
                    if (type.equals("join")) {
                        output.append("events.onPlayerJoin((player) => {\n");
                        block = new Block("event", "join");
                    } else if (type.equals("chat")) {
                        output.append("events.onPlayerChat((player, message, event) => {\n");
                        block = new Block("chat", "chat");
                    } else if (type.equals("death")) {
                        output.append("events.onPlayerDeath((player) => {\n");
                        block = new Block("event", "death");
                    } else if (type.equals("respawn")) {
                        output.append("events.onPlayerRespawn((player) => {\n");
                        block = new Block("event", "respawn");
                    } else if (type.contains("break") || type.equals("mine")) {
                        output.append("events.onBlockBreak((player, blockId, event) => {\n");
                        block = new Block("block_break", "block_break");
                    } else {
                        output.append("events.onPlayerQuit((player) => {\n");
                        block = new Block("event", "quit");
                    }
                    continue;
                }
                if (command.matches()) {
                    String name = command.group(1).toLowerCase();
                    output.append("commands.register(\"").append(name).append("\", (player, args) => {\n");
                    block = new Block("command", name);
                    continue;
                }
                throw syntaxError(fileName, index + 1, "Expected an event such as 'on join:' or a command such as 'command /hello:'.");
            }

            if (block == null) throw syntaxError(fileName, index + 1, "This statement is not inside an event or command.");
            boolean isElse = line.equalsIgnoreCase("else:");
            while (!flow.isEmpty()
                    && (indentation < flow.get(flow.size() - 1).indentation
                    || (!isElse && indentation == flow.get(flow.size() - 1).indentation))) {
                output.append("}\n");
                flow.remove(flow.size() - 1);
            }
            if (line.equalsIgnoreCase("trigger:")) {
                if (!block.kind().equals("command")) throw syntaxError(fileName, index + 1, "'trigger:' is only valid inside a command.");
                continue;
            }
            if (line.equalsIgnoreCase("else:")) {
                if (flow.isEmpty() || !flow.get(flow.size() - 1).kind.equals("if") || flow.get(flow.size() - 1).elseSeen) {
                    throw syntaxError(fileName, index + 1, "'else:' must follow an 'if' block and may appear only once.");
                }
                if (indentation != flow.get(flow.size() - 1).indentation) {
                    throw syntaxError(fileName, index + 1, "'else:' must line up with its matching 'if'.");
                }
                output.append("} else {\n");
                flow.get(flow.size() - 1).elseSeen = true;
                continue;
            }
            Matcher listIn = IF_LIST_IN.matcher(line);
            Matcher listContains = IF_LIST_CONTAINS.matcher(line);
            if (listIn.matches() || listContains.matches()) {
                String name = listIn.matches() ? listIn.group(3) : listContains.group(1);
                String item = listIn.matches() ? listIn.group(1) : listContains.group(3);
                String operator = listIn.matches() ? listIn.group(2) : listContains.group(2);
                output.append("if (");
                if (operator.equalsIgnoreCase("is not in") || operator.equalsIgnoreCase("does not contain")) output.append("!");
                output.append("vars.listContains(\"").append(name).append("\", String(")
                        .append(expression(item, block, flow, fileName, index + 1)).append("))) {\n");
                flow.add(new FlowFrame(indentation, "if", null, null, null));
                continue;
            }
            Matcher variableSet = IF_SET.matcher(line);
            if (variableSet.matches()) {
                boolean isList = variableSet.group(2) != null;
                boolean negate = variableSet.group(3) != null;
                output.append("if (");
                if (negate) output.append("!");
                if (isList) output.append("(vars.listSize(\"").append(variableSet.group(1)).append("\") > 0)");
                else output.append("vars.isSet(\"").append(variableSet.group(1)).append("\")");
                output.append(") {\n");
                flow.add(new FlowFrame(indentation, "if", null, null, null));
                continue;
            }
            Matcher operator = IF_OPERATOR.matcher(line);
            if (operator.matches()) {
                output.append("if (player.isOperator()")
                        .append(operator.group(1) == null ? "" : " === false")
                        .append(") {\n");
                flow.add(new FlowFrame(indentation, "if", null, null, null));
                continue;
            }
            Matcher condition = IF.matcher(line);
            if (condition.matches()) {
                if (indentation == 0) throw syntaxError(fileName, index + 1, "Conditions must be indented inside an event or command.");
                String left = expression(condition.group(1), block, flow, fileName, index + 1);
                String right = expression(condition.group(3), block, flow, fileName, index + 1);
                String operator = condition.group(2).toLowerCase();
                if (operator.contains("greater than") || operator.contains("less than")) {
                    String comparator = switch (operator) {
                        case "is greater than" -> ">";
                        case "is less than" -> "<";
                        case "is greater than or equal to" -> ">=";
                        default -> "<=";
                    };
                    output.append("if (Number(").append(left).append(") ").append(comparator)
                            .append(" Number(").append(right).append(")) {\n");
                } else if (operator.contains("contain")) {
                    output.append("if (");
                    if (operator.startsWith("does not")) output.append("!");
                    output.append("String(").append(left).append(").toLowerCase().includes(String(")
                            .append(right).append(").toLowerCase())) {\n");
                } else if (operator.equals("is") || operator.equals("is not")
                        || operator.equals("is equal to") || operator.equals("is not equal to")) {
                    boolean numeric = isNumericExpression(condition.group(1)) || isNumericExpression(condition.group(3));
                    boolean notEqual = operator.equals("is not") || operator.equals("is not equal to");
                    if (numeric) {
                        output.append("if (Number(").append(left).append(") ")
                                .append(notEqual ? "!==" : "===")
                                .append(" Number(").append(right).append(")) {\n");
                    } else {
                        output.append("if (String(").append(left).append(").toLowerCase() ")
                                .append(notEqual ? "!==" : "===")
                                .append(" String(").append(right).append(").toLowerCase()) {\n");
                    }
                } else {
                    output.append("if (String(").append(left).append(").toLowerCase() ")
                            .append(operator.equals("is not") ? "!==" : "===")
                            .append(" String(").append(right).append(").toLowerCase()) {\n");
                }
                flow.add(new FlowFrame(indentation, "if", null, null, null));
                continue;
            }
            Matcher loop = LOOP.matcher(line);
            if (loop.matches()) {
                String target = loop.group(1).strip();
                String loopNumber = "__polyLoop" + generatedLoopId++;
                String loopValue = "__polyValue" + generatedLoopId;
                String loopIndex = "__polyIndex" + generatedLoopId;
                if (target.toLowerCase().endsWith(" times")) {
                    String count = target.substring(0, target.length() - 6).strip();
                    output.append("for (let ").append(loopNumber).append(" = 1; ").append(loopNumber)
                            .append(" <= Math.min(1000, Math.max(0, Number(")
                            .append(expression(count, block, flow, fileName, index + 1))
                            .append("))); ").append(loopNumber).append("++) { const ").append(loopValue)
                            .append(" = ").append(loopNumber).append("; const ").append(loopIndex)
                            .append(" = ").append(loopNumber).append(";\n");
                    flow.add(new FlowFrame(indentation, "loop", loopValue, loopNumber, loopIndex));
                    continue;
                }
                Matcher list = LIST_LOOP.matcher(target);
                if (!list.matches()) throw syntaxError(fileName, index + 1, "Loops support '<number> times' or a list variable such as '{items::*}'.");
                output.append("const ").append(loopValue).append("List = vars.listSnapshot(\"").append(list.group(1)).append("\");\n")
                        .append("for (let ").append(loopIndex).append(" = 0; ").append(loopIndex).append(" < ")
                        .append(loopValue).append("List.length; ").append(loopIndex).append("++) { const ")
                        .append(loopNumber).append(" = ").append(loopIndex).append(" + 1; const ").append(loopValue)
                        .append(" = ").append(loopValue).append("List[").append(loopIndex).append("];\n");
                flow.add(new FlowFrame(indentation, "loop", loopValue, loopNumber, loopIndex));
                continue;
            }
            appendEffect(output, line, block, flow, fileName, index + 1);
        }
        while (!flow.isEmpty()) {
            output.append("}\n");
            flow.remove(flow.size() - 1);
        }
        if (block != null) output.append("});\n");
        if (output.isEmpty()) throw syntaxError(fileName, 1, "No supported event or command was found.");
        return output.toString();
    }

    private static void appendEffect(StringBuilder output, String line, Block block, List<FlowFrame> flow,
                                     String fileName, int lineNumber) {
        Matcher send = SEND.matcher(line);
        Matcher giveItem = GIVE_ITEM.matcher(line);
        Matcher giveItemToPlayer = GIVE_ITEM_TO_PLAYER.matcher(line);
        Matcher broadcast = BROADCAST.matcher(line);
        Matcher log = LOG.matcher(line);
        Matcher setVariable = SET_VARIABLE.matcher(line);
        Matcher deleteVariable = DELETE_VARIABLE.matcher(line);
        Matcher deleteList = DELETE_LIST.matcher(line);
        Matcher addList = ADD_LIST.matcher(line);
        Matcher removeList = REMOVE_LIST.matcher(line);
        Matcher addNumber = ADD_NUMBER.matcher(line);
        Matcher removeNumber = REMOVE_NUMBER.matcher(line);
        Matcher cancel = CANCEL.matcher(line);
        if (send.matches()) {
            output.append("player.sendMessage(").append(expression(send.group(1), block, flow, fileName, lineNumber)).append(");\n");
        } else if (giveItem.matches() || giveItemToPlayer.matches()) {
            Matcher item = giveItem.matches() ? giveItem : giveItemToPlayer;
            String itemId = item.group(2);
            String count = item.group(1) == null ? "1" : item.group(1);
            output.append("player.giveItem(\"").append(itemId).append("\", ").append(count).append(");\n");
        } else if (broadcast.matches()) {
            output.append("server.broadcast(").append(expression(broadcast.group(1), block, flow, fileName, lineNumber)).append(");\n");
        } else if (log.matches()) {
            output.append("console.log(").append(expression(log.group(1), block, flow, fileName, lineNumber)).append(");\n");
        } else if (setVariable.matches()) {
            output.append("vars.set(\"").append(setVariable.group(1)).append("\", String(")
                    .append(expression(setVariable.group(2), block, flow, fileName, lineNumber)).append("));\n");
        } else if (deleteList.matches()) {
            output.append("vars.deleteList(\"").append(deleteList.group(1)).append("\");\n");
        } else if (deleteVariable.matches()) {
            output.append("vars.delete(\"").append(deleteVariable.group(1)).append("\");\n");
        } else if (addList.matches()) {
            output.append("vars.addListValue(\"").append(addList.group(2)).append("\", String(")
                    .append(expression(addList.group(1), block, flow, fileName, lineNumber)).append("));\n");
        } else if (removeList.matches()) {
            output.append("vars.removeListValue(\"").append(removeList.group(2)).append("\", String(")
                    .append(expression(removeList.group(1), block, flow, fileName, lineNumber)).append("));\n");
        } else if (addNumber.matches()) {
            output.append("vars.addNumber(\"").append(addNumber.group(2)).append("\", ")
                    .append(addNumber.group(1)).append(");\n");
        } else if (removeNumber.matches()) {
            output.append("vars.addNumber(\"").append(removeNumber.group(2)).append("\", -")
                    .append(removeNumber.group(1)).append(");\n");
        } else if (cancel.matches()) {
            if (!block.kind().equals("chat") && !block.kind().equals("block_break")) {
                throw syntaxError(fileName, lineNumber, "cancel event is supported only inside a cancellable event, currently 'on chat' and 'on break'.");
            }
            output.append("event.").append(cancel.group(1) == null ? "cancel" : "uncancel").append("();\n");
        } else {
            throw syntaxError(fileName, lineNumber, "Unsupported statement. Supported effects: send, broadcast, log, set {name} to text, and delete {name}.");
        }
    }

    private static String expression(String token, Block block, List<FlowFrame> flow) {
        String value = token.strip();
        if (value.equalsIgnoreCase("player")) return "player.getName()";
        if (value.equalsIgnoreCase("message") || value.equalsIgnoreCase("event-message")) {
            return block.kind().equals("chat") ? "message" : "\"\"";
        }
        if (value.equalsIgnoreCase("event-block") || value.equalsIgnoreCase("block")) {
            return block.kind().equals("block_break") ? "blockId" : "\"\"";
        }
        if (value.equalsIgnoreCase("arguments")) return block.kind().equals("command") ? "args" : "\"\"";
        if (value.equalsIgnoreCase("loop-value")) return nearestLoop(flow, "value");
        if (value.equalsIgnoreCase("loop-number") || value.equalsIgnoreCase("loop-iteration")) return nearestLoop(flow, "number");
        if (value.equalsIgnoreCase("loop-index")) return nearestLoop(flow, "index");
        Matcher listName = LIST_NAME.matcher(value);
        if (listName.matches()) return "vars.listValue(\"" + listName.group(1) + "\", 0)";
        if (value.matches("-?(?:0|[1-9][0-9]{0,8})(?:\\.[0-9]{1,6})?")) return "String(" + value + ")";
        if (value.matches("\\{[A-Za-z0-9_.-]{1,64}}")) {
            return "vars.get(\"" + value.substring(1, value.length() - 1) + "\")";
        }
        if (value.matches("(?i)arg-[1-9][0-9]*")) {
            if (!block.kind().equals("command")) return "\"\"";
            int argument = Integer.parseInt(value.substring(4)) - 1;
            return "(args.trim().split(/\\s+/)[" + argument + "] || \"\")";
        }
        if (value.length() < 2 || value.charAt(0) != '"' || value.charAt(value.length() - 1) != '"') {
            throw new IllegalArgumentException("Text values must be quoted or use a supported expression such as player or arg-1.");
        }
        String text = value.substring(1, value.length() - 1);
        Matcher matcher = PLACEHOLDER.matcher(text);
        List<String> parts = new ArrayList<>();
        int last = 0;
        while (matcher.find()) {
            if (matcher.start() > last) parts.add(jsString(text.substring(last, matcher.start())));
            String placeholder = matcher.group(1).toLowerCase();
            if (placeholder.startsWith("player")) parts.add("player.getName()");
            else if (placeholder.equals("message")) parts.add(block.kind().equals("chat") ? "message" : "\"\"");
            else if (placeholder.equals("event-block") || placeholder.equals("block")) parts.add(block.kind().equals("block_break") ? "blockId" : "\"\"");
            else if (placeholder.equals("loop-value")) parts.add(nearestLoop(flow, "value"));
            else if (placeholder.equals("loop-number") || placeholder.equals("loop-iteration")) parts.add(nearestLoop(flow, "number"));
            else if (placeholder.equals("loop-index")) parts.add(nearestLoop(flow, "index"));
            else if (placeholder.startsWith("{")) parts.add("vars.get(\"" + placeholder.substring(1, placeholder.length() - 1) + "\")");
            else if (block.kind().equals("command")) {
                if (placeholder.equals("arguments")) parts.add("args");
                else {
                    int argument = Integer.parseInt(placeholder.substring(4)) - 1;
                    parts.add("(args.trim().split(/\\s+/)[" + argument + "] || \"\")");
                }
            }
            else parts.add("\"\"");
            last = matcher.end();
        }
        if (last < text.length() || parts.isEmpty()) parts.add(jsString(text.substring(last)));
        return String.join(" + ", parts);
    }

    private static String expression(String token, Block block, List<FlowFrame> flow, String fileName, int lineNumber) {
        try {
            return expression(token, block, flow);
        } catch (IllegalArgumentException exception) {
            throw syntaxError(fileName, lineNumber, exception.getMessage());
        }
    }

    private static String nearestLoop(List<FlowFrame> flow, String kind) {
        for (int index = flow.size() - 1; index >= 0; index--) {
            FlowFrame frame = flow.get(index);
            if (frame.kind.equals("loop")) {
                return switch (kind) {
                    case "value" -> frame.loopValue;
                    case "number" -> frame.loopNumber;
                    default -> frame.loopIndex;
                };
            }
        }
        return "\"\"";
    }

    private static boolean isNumericExpression(String expression) {
        String value = expression.strip();
        return value.matches("-?(?:0|[1-9][0-9]{0,8})(?:\\.[0-9]{1,6})?")
                || value.matches("(?i)arg-[1-9][0-9]*|loop-number|loop-iteration");
    }

    private static String jsString(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t") + "\"";
    }

    private static IllegalArgumentException syntaxError(String fileName, int line, String message) {
        return new IllegalArgumentException(fileName + ":" + line + ": " + message);
    }

    private record Block(String kind, String name) { }
    private static final class FlowFrame {
        private final int indentation;
        private final String kind;
        private final String loopValue;
        private final String loopNumber;
        private final String loopIndex;
        private boolean elseSeen;

        private FlowFrame(int indentation, String kind, String loopValue, String loopNumber, String loopIndex) {
            this.indentation = indentation;
            this.kind = kind;
            this.loopValue = loopValue;
            this.loopNumber = loopNumber;
            this.loopIndex = loopIndex;
        }
    }
}
