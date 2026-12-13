@echo off
setlocal
set "JVM=java"
if exist "%JAVA_HOME%\bin\java.exe" set "JVM=%JAVA_HOME%\bin\java.exe"
for %%P in ("%APPDATA%\.minecraft" "%ProgramFiles(x86)%\Minecraft Launcher" "%ProgramFiles%\Minecraft Launcher") do (
  if exist "%%~P\runtime\java-runtime-delta\windows-x64\java-runtime-delta\bin\java.exe" set "JVM=%%~P\runtime\java-runtime-delta\windows-x64\java-runtime-delta\bin\java.exe"
)
"%JVM%" -jar "%~dp0Ungravity-Setup.jar"
if errorlevel 1 (
  echo Setup failed. Make sure Java 21 and Ungravity-Setup.jar are available.
  pause
  exit /b 1
)
