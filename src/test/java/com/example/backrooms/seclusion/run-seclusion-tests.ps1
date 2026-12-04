param(
    [switch]$CompileOnly,
    [string]$JavaHome,
    [string]$ClasspathFile,
    [switch]$KeepOutput
)

$ErrorActionPreference = 'Stop'
# No Gradle, downloads or writes to build/: reuse only the existing mapped classpath/classes.
$root = [IO.Path]::GetFullPath([IO.Path]::Combine($PSScriptRoot, '..\..\..\..\..\..\..'))
if ([string]::IsNullOrWhiteSpace($ClasspathFile)) {
    $ClasspathFile = 'build\classpath\runServer_minecraftClasspath.txt'
}
if (![IO.Path]::IsPathRooted($ClasspathFile)) {
    $ClasspathFile = [IO.Path]::Combine($root, $ClasspathFile)
}
$ClasspathFile = [IO.Path]::GetFullPath($ClasspathFile)
if (!(Test-Path -LiteralPath $ClasspathFile -PathType Leaf)) {
    throw "Missing mapped classpath file: $ClasspathFile. Prepare the Gradle build first or specify -ClasspathFile."
}

if ([string]::IsNullOrWhiteSpace($JavaHome)) { $JavaHome = $env:JAVA_HOME }
if (![string]::IsNullOrWhiteSpace($JavaHome)) {
    if (![IO.Path]::IsPathRooted($JavaHome)) { $JavaHome = [IO.Path]::Combine($root, $JavaHome) }
    $JavaHome = [IO.Path]::GetFullPath($JavaHome)
}
$javaTools = @{}
foreach ($tool in @('java', 'javac')) {
    if (![string]::IsNullOrWhiteSpace($JavaHome)) {
        $executable = [IO.Path]::Combine($JavaHome, 'bin', "$tool.exe")
        if (!(Test-Path -LiteralPath $executable -PathType Leaf)) {
            throw "Missing JDK executable: $executable. Set -JavaHome or JAVA_HOME to a JDK 17+ installation."
        }
    } else {
        try {
            $executable = (Get-Command -Name $tool -CommandType Application -ErrorAction Stop).Path
        } catch {
            throw "Cannot find $tool on PATH. Set -JavaHome or JAVA_HOME to a JDK 17+ installation."
        }
    }
    $javaTools[$tool] = $executable
}

$classes = [IO.Path]::Combine($root, 'build\classes\java\main')
# Resolve relative entries before changing directory; preserve JVM classpath wildcards.
$classpathEntries = foreach ($line in [IO.File]::ReadAllLines($ClasspathFile)) {
    foreach ($entry in $line.Split([IO.Path]::PathSeparator)) {
        if (![string]::IsNullOrWhiteSpace($entry)) {
            if ([IO.Path]::IsPathRooted($entry)) { $entry }
            else { [IO.Path]::Combine($root, $entry) }
        }
    }
}
$classpath = (@($classpathEntries) + @($classes)) -join [IO.Path]::PathSeparator
$main = [IO.Path]::Combine($root, 'src\main\java\com\example\backrooms\world\level0')
$sources = @([IO.Path]::Combine($main, 'Level0SeclusionService.java'), [IO.Path]::Combine($main, 'Level0SeclusionNetFilter.java'))
$sources += [IO.Directory]::GetFiles([IO.Path]::Combine($main, 'seclusion'), '*.java')
$sources += [IO.Directory]::GetFiles($PSScriptRoot, '*.java')

$tempParent = [IO.Path]::GetTempPath()
if (!(Test-Path -LiteralPath $tempParent -PathType Container)) { throw "Missing temporary parent: $tempParent" }
$output = [IO.Path]::Combine($tempParent, 'seclusion-tests-' + [Guid]::NewGuid().ToString('N'))
$outputCreated = $false
try {
    # Do not reuse/overwrite an existing directory, even on a name collision.
    [void](New-Item -ItemType Directory -Path $output -ErrorAction Stop)
    $outputCreated = $true
    Push-Location -LiteralPath $output
    try {
        & $javaTools['javac'] --release 17 -encoding UTF-8 -proc:none -implicit:none -sourcepath $PSScriptRoot -classpath $classpath -d $output $sources
        if ($LASTEXITCODE -ne 0) { throw 'Seclusion javac failed' }
        "Compiled only seclusion sources/tests into $output"
        if (!$CompileOnly) {
            $runtimeClasspath = $output + [IO.Path]::PathSeparator + $classpath
            foreach ($mainClass in @('SeclusionStateTest', 'SeclusionNetworkTest', 'SeclusionTeamsTest', 'SeclusionConvergenceTest')) {
                & $javaTools['java'] '-Dlog4j2.disableJmx=true' ('-Djava.io.tmpdir=' + $output) -ea -classpath $runtimeClasspath ('com.example.backrooms.seclusion.' + $mainClass)
                if ($LASTEXITCODE -ne 0) { throw "$mainClass failed" }
            }
            & $javaTools['java'] '-Dlog4j2.disableJmx=true' ('-Djava.io.tmpdir=' + $output) -ea -classpath $runtimeClasspath 'com.example.backrooms.seclusion.SeclusionTrackingLayoutTest' ([IO.Path]::Combine($root, 'build\createMcpToSrg\output.tsrg'))
            if ($LASTEXITCODE -ne 0) { throw 'SeclusionTrackingLayoutTest failed' }
        }
    } finally {
        Pop-Location
    }
} finally {
    if ($outputCreated) {
        if ($KeepOutput) { "Kept test output: $output" }
        else { Remove-Item -LiteralPath $output -Recurse -Force }
    }
}
