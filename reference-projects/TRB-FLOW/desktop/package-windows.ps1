param(
  [string]$Version = "2.0.0"
)
$ErrorActionPreference = "Stop"

$RootDir = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$DesktopDir = Join-Path $RootDir "desktop"
$BuildDir = Join-Path $DesktopDir "build"
$ClassesDir = Join-Path $BuildDir "classes"
$WinOutDir = Join-Path $RootDir "releases\windows"

Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $BuildDir
New-Item -ItemType Directory -Force -Path $ClassesDir | Out-Null
New-Item -ItemType Directory -Force -Path $WinOutDir | Out-Null

javac --release 17 -d $ClassesDir (Join-Path $DesktopDir "src\io\github\hackoilll000\trbflow\desktop\TrbFlowDesktopApp.java")

@"
Manifest-Version: 1.0
Main-Class: io.github.hackoilll000.trbflow.desktop.TrbFlowDesktopApp
Implementation-Title: TRB Flow Desktop
Implementation-Version: $Version
"@ | Set-Content -Encoding ASCII (Join-Path $BuildDir "MANIFEST.MF")

$JarPath = Join-Path $BuildDir "trb-flow-desktop-v$Version.jar"
jar cfm $JarPath (Join-Path $BuildDir "MANIFEST.MF") -C $ClassesDir .

$StageDir = Join-Path $BuildDir "stage-windows\TRB-Flow-v$Version-windows-x64"
New-Item -ItemType Directory -Force -Path $StageDir | Out-Null
Copy-Item $JarPath $StageDir
Copy-Item (Join-Path $DesktopDir "scripts\TRB-Flow.bat") $StageDir
Copy-Item (Join-Path $DesktopDir "README.md") $StageDir

# Optional native jpackage app-image if WiX / JDK jpackage is installed
if (Get-Command jpackage -ErrorAction SilentlyContinue) {
  try {
    jpackage --type app-image --name "TRB-Flow" --input $BuildDir --main-jar "trb-flow-desktop-v$Version.jar" --dest $StageDir --app-version $Version 2>$null
  } catch {
    Write-Host "jpackage native app-image skipped; portable JAR + TRB-Flow.bat included."
  }
}

$ZipPath = Join-Path $WinOutDir "TRB-Flow-v$Version-windows-x64.zip"
Remove-Item -Force -ErrorAction SilentlyContinue $ZipPath
Compress-Archive -Path $StageDir -DestinationPath $ZipPath
Write-Host "Created Windows package at $ZipPath"
