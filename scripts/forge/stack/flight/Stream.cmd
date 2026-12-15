@echo off
setlocal
cd /d "%~dp0"
echo Close Minecraft before applying the profile.
echo 1. Keep current DH distance and enable flight streaming
echo 2. Far view - 384 horizontal and 96 vertical
echo 3. Light - 96 horizontal and 32 vertical
echo 4. Exit
choice /c 1234
if errorlevel 4 exit /b 0
if errorlevel 3 (set "mode=light") else if errorlevel 2 (set "mode=far") else if errorlevel 1 (set "mode=keep") else (exit /b 1)
java -cp flight FlightProfile %mode%
pause
