[CmdletBinding(PositionalBinding = $false)]
param(
    [Parameter(Position = 0)]
    [ValidateSet('test', 'build', 'app')]
    [string]$Task = 'test',
    [string]$EvidencePath,
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$AppArgs
)

# Builds Mimir: ANTLR code generation, compile, then either the JUnit 5 suite or the app.
#   .\run.ps1                        run every test (assertions enabled)
#   .\run.ps1 test -EvidencePath evidence\green.txt
#   .\run.ps1 app demo               Assignment 2 demo
#   .\run.ps1 app check policies\default.mimir
#   .\run.ps1 app simulate policies\default.mimir 60 4
#   .\run.ps1 app serve 8080        showcase page at http://127.0.0.1:8080/
$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $MyInvocation.MyCommand.Path
$localJdk = Join-Path $project '..\..\Labs\Lab4\jdk8\jdk8u504-b01\bin'
# JDK 8 or newer: Labs/Lab4/jdk8 if present, else JAVA_HOME, else java and javac on PATH
$jdkBin = if (Test-Path (Join-Path $localJdk 'javac.exe')) { $localJdk }
    elseif ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\javac.exe'))) { Join-Path $env:JAVA_HOME 'bin' }
    else { $null }
$javac = if ($jdkBin) { Join-Path $jdkBin 'javac.exe' } else { 'javac' }
$java = if ($jdkBin) { Join-Path $jdkBin 'java.exe' } else { 'java' }
$antlr = Join-Path $project 'lib\antlr4-4.9.3-complete.jar'
$junit = Join-Path $project 'lib\junit-platform-console-standalone-1.10.5.jar'
$gen = Join-Path $project 'build\gen\mimir\dsl\parser'
Set-Location $project
$classes = Join-Path $project 'build\classes'

foreach ($dir in @($gen, $classes)) {
    if (Test-Path $dir) { Remove-Item $dir -Recurse -Force }
    New-Item -ItemType Directory -Path $dir -Force | Out-Null
}

& $java -jar $antlr -Dlanguage=Java -visitor -no-listener -package mimir.dsl.parser -Xexact-output-dir -o $gen (Join-Path $project 'grammar\Mimir.g4')
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$sources = @(Get-ChildItem (Join-Path $project 'build\gen') -Filter '*.java' -Recurse -File | ForEach-Object FullName)
$sources += @(Get-ChildItem (Join-Path $project 'src') -Filter '*.java' -Recurse -File | ForEach-Object FullName)
if ($Task -eq 'test') {
    $sources += @(Get-ChildItem (Join-Path $project 'test') -Filter '*.java' -Recurse -File | ForEach-Object FullName)
}
$classPath = "$antlr;$junit"
# javac writes errors to stderr; let them print in full and judge success by the exit code
$ErrorActionPreference = 'Continue'
& $javac -encoding UTF-8 -Xlint:unchecked -cp $classPath -d $classes $sources 2>&1 | ForEach-Object { "$_" }
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
if ($Task -eq 'build') { exit 0 }

if ($Task -eq 'app') {
    & $java -ea -cp "$classes;$antlr" mimir.app.MimirApp @AppArgs
    exit $LASTEXITCODE
}

$arguments = @('-ea', '-jar', $junit, 'execute', '--disable-banner', '--disable-ansi-colors', '--details=tree',
    '--details-theme=ascii', '--class-path', "$classes;$antlr", '--select-package', 'mimir')
if ($EvidencePath) {
    $destination = Join-Path $project $EvidencePath
    New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
    $lines = @(& $java $arguments 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -ne 'System.Management.Automation.RemoteException' })
    $exit = $LASTEXITCODE
    [IO.File]::WriteAllLines($destination, $lines, (New-Object Text.UTF8Encoding($false)))
    $lines
    exit $exit
}
& $java $arguments
exit $LASTEXITCODE
