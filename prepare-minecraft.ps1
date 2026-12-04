$ErrorActionPreference = 'Stop'
$version = '26.3'
$target = Join-Path $PSScriptRoot '.maven-cache'
$serverZip = Join-Path $target "minecraft-$version-server.jar"
$namedJar = Join-Path $target 'minecraft-server-named.jar'
New-Item -ItemType Directory -Force -Path $target | Out-Null

# The versioned Minecraft server classes are stable for this project. Reuse the
# prepared jar so normal builds do not need to contact Mojang every time.
if ((Test-Path -LiteralPath $namedJar) -and (Get-Item -LiteralPath $namedJar).Length -gt 1000000) {
    Write-Host "Minecraft server classes are already ready in .maven-cache."
    exit 0
}

try {
    $manifest = Invoke-RestMethod 'https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'
    $entry = $manifest.versions | Where-Object { $_.id -eq $version -and $_.type -eq 'release' } | Select-Object -First 1
    if (-not $entry) { throw "Minecraft $version was not found in Mojang's version manifest." }
    $metadata = Invoke-RestMethod $entry.url
    $url = $metadata.downloads.server.url
    if (-not $url) { throw "Mojang metadata has no server download for $version." }
    if (-not (Test-Path -LiteralPath $serverZip)) {
        Write-Host "Downloading the official Minecraft $version server jar..."
        Invoke-WebRequest -Uri $url -OutFile $serverZip
    }

    $nested = Join-Path $target "server-$version.jar"
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [System.IO.Compression.ZipFile]::OpenRead($serverZip)
    try {
        $serverEntry = $archive.Entries | Where-Object { $_.FullName -eq "META-INF/versions/$version/server-$version.jar" } | Select-Object -First 1
        if ($serverEntry) {
            [System.IO.Compression.ZipFileExtensions]::ExtractToFile($serverEntry, $nested, $true)
            Copy-Item -LiteralPath $nested -Destination $namedJar -Force
        } else {
            # Some official releases publish the executable server jar directly.
            Copy-Item -LiteralPath $serverZip -Destination $namedJar -Force
        }
    } finally { $archive.Dispose() }
    if ((Get-Item -LiteralPath $namedJar).Length -lt 1000000) { throw 'The downloaded server classes jar looks incomplete.' }
    Write-Host "Minecraft server classes are ready in .maven-cache."
} catch {
    Write-Error "Could not prepare Minecraft $version classes: $_"
    exit 1
}

