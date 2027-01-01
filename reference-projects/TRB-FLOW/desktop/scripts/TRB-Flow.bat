@echo off
setlocal
set SCRIPT_DIR=%~dp0
java -jar "%SCRIPT_DIR%trb-flow-desktop-v2.0.0.jar" %*
if errorlevel 1 (
  echo.
  echo Java 17+ is required to run TRB Flow Desktop. Download from https://adoptium.net/
  pause
)
