@echo off
setlocal
chcp 65001 >nul
echo Ungravity Sol - TL MODS / Minecraft 1.21.1
echo Close TLauncher and Minecraft before installation.
set "JVM=java"
if exist "%JAVA_HOME%\bin\java.exe" set "JVM=%JAVA_HOME%\bin\java.exe"
for %%P in ("%APPDATA%\.minecraft" "%ProgramFiles(x86)%\Minecraft Launcher" "%ProgramFiles%\Minecraft Launcher") do (
  if exist "%%~P\runtime\java-runtime-delta\windows-x64\java-runtime-delta\bin\java.exe" set "JVM=%%~P\runtime\java-runtime-delta\windows-x64\java-runtime-delta\bin\java.exe"
)
if "%~1"=="" (
  "%JVM%" -jar "%~dp0Ungravity-Setup.jar" --tlauncher
) else (
  "%JVM%" -jar "%~dp0Ungravity-Setup.jar" --tlauncher "%~1"
)
set "RESULT=%ERRORLEVEL%"
if not "%RESULT%"=="0" echo Check the profile, Java 21 and Ungravity-Setup.jar.
pause
exit /b %RESULT%
