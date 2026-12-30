param(
    [string]$JdkHome,
    # Also operates the real windows with temporary data, which takes about a minute.
    [switch]$WindowTests
)

$ErrorActionPreference = 'Stop'
if (!$JdkHome) {
    $adoptium = Join-Path $env:LOCALAPPDATA 'Programs/Eclipse Adoptium'
    $installed = Get-ChildItem -LiteralPath $adoptium -Directory -Filter 'jdk-25*' -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | Select-Object -First 1
    $JdkHome = if ($installed) { $installed.FullName } else { $env:JAVA_HOME }
}
if (!$JdkHome -or !(Test-Path -LiteralPath (Join-Path $JdkHome 'bin/jpackage.exe'))) {
    throw 'Set JAVA_HOME to a Windows JDK 25 installation or pass -JdkHome.'
}
$jdkBin = (Resolve-Path -LiteralPath (Join-Path $JdkHome 'bin')).Path
$sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Filter '*.java' -File -Recurse |
    Sort-Object FullName)
$tests = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'test') -Filter '*.java' -File -Recurse |
    Sort-Object FullName)
$appName = 'JobApplicationTracker'
$dist = (New-Item -ItemType Directory -Force -Path (Join-Path $PSScriptRoot 'dist')).FullName
$destination = Join-Path $dist $appName
$executable = Join-Path $destination "$appName.exe"
$stamp = Join-Path $destination 'app/build.sha256'
$fingerprint = (@(
    (Get-FileHash -LiteralPath $PSCommandPath).Hash
    (Get-FileHash -LiteralPath (Join-Path $jdkBin '../release')).Hash
    $sources + $tests | ForEach-Object { "$($_.Name):$((Get-FileHash -LiteralPath $_.FullName).Hash)" }
)) -join '|'
$upToDate = (Test-Path -LiteralPath $executable) -and (Test-Path -LiteralPath $stamp) -and
    (Get-Content -LiteralPath $stamp -Raw).Trim() -eq $fingerprint
if ($upToDate -and !$WindowTests) {
    Write-Output "Executable is up to date at $executable"
    return
}

$stage = Join-Path $dist ('.build-' + [guid]::NewGuid().ToString('N'))
$classes = Join-Path $stage 'classes'
$testClasses = Join-Path $stage 'test-classes'
$inputDir = Join-Path $stage 'input'
$imageDir = Join-Path $stage 'image'
$previous = Join-Path $stage 'previous'
New-Item -ItemType Directory -Path $classes, $testClasses, $inputDir, $imageDir | Out-Null
try {
    $sourcePaths = @($sources.FullName)
    & (Join-Path $jdkBin 'javac.exe') --release 25 -encoding UTF-8 -d $classes @sourcePaths
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed.' }

    & (Join-Path $jdkBin 'javac.exe') --release 25 -encoding UTF-8 -cp $classes -d $testClasses @($tests.FullName)
    if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed.' }
    & (Join-Path $jdkBin 'java.exe') -cp "$classes;$testClasses" TrackerTests
    if ($LASTEXITCODE -ne 0) { throw 'Tests failed.' }
    if ($WindowTests) {
        & (Join-Path $jdkBin 'java.exe') -cp "$classes;$testClasses" WindowTests (Join-Path $dist 'window-tests')
        if ($LASTEXITCODE -ne 0) { throw 'Window tests failed.' }
        if ($upToDate) {
            Write-Output "Executable is up to date at $executable"
            return
        }
    }

    $version = & (Join-Path $jdkBin 'java.exe') -cp $classes App --version
    if ($LASTEXITCODE -ne 0 -or $version -notmatch '^\d+\.\d+\.\d+$') {
        throw 'Could not determine the application version.'
    }

    $icon = Join-Path $stage "$appName.ico"
    & (Join-Path $jdkBin 'java.exe') -cp $classes AppIcon $icon
    if ($LASTEXITCODE -ne 0) { throw 'Icon creation failed.' }

    $jar = Join-Path $inputDir 'tracker.jar'
    & (Join-Path $jdkBin 'jar.exe') --create --file $jar --main-class App -C $classes .
    if ($LASTEXITCODE -ne 0) { throw 'JAR packaging failed.' }

    & (Join-Path $jdkBin 'jpackage.exe') --type app-image --name $appName --app-version $version `
        --description 'Job Application Tracker' --icon $icon --dest $imageDir --input $inputDir `
        --main-jar 'tracker.jar' --main-class App --add-modules 'java.desktop,java.net.http,java.prefs,jdk.crypto.ec'
    if ($LASTEXITCODE -ne 0) { throw 'Windows executable packaging failed.' }

    $newImage = Join-Path $imageDir $appName
    if (!(Test-Path -LiteralPath (Join-Path $newImage "$appName.exe") -PathType Leaf)) {
        throw 'Packaging did not produce the executable.'
    }
    Set-Content -LiteralPath (Join-Path $newImage 'app/build.sha256') -Value $fingerprint -Encoding Ascii

    # Keep the existing executable available until the new package is complete.
    if (Test-Path -LiteralPath $destination) {
        try {
            [IO.Directory]::Move($destination, $previous)
        } catch {
            throw 'Could not replace the current package. Close the tracker if it is running and build again.'
        }
    }
    try {
        [IO.Directory]::Move($newImage, $destination)
    } catch {
        if (Test-Path -LiteralPath $previous) {
            [IO.Directory]::Move($previous, $destination)
        }
        throw
    }
    Write-Output "Built v$version at $executable"
} finally {
    # Preserve the old package if the replacement and rollback both failed.
    if ((Test-Path -LiteralPath $destination) -or !(Test-Path -LiteralPath $previous)) {
        $resolvedStage = (Resolve-Path -LiteralPath $stage).Path
        $resolvedDist = (Resolve-Path -LiteralPath $dist).Path
        if ([IO.Path]::GetDirectoryName($resolvedStage) -eq $resolvedDist -and
            [IO.Path]::GetFileName($resolvedStage) -match '^\.build-[0-9a-f]{32}$') {
            Remove-Item -LiteralPath $resolvedStage -Recurse -Force
        }
    }
}
