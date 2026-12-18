@echo off
chcp 65001 >nul
REM Windows: double-click to start the game client
cd /d "%~dp0"
javac -encoding UTF-8 -cp lib\gson-2.11.0.jar -d out src\shared\*.java src\server\*.java src\client\*.java || pause
set /p HOST=Host IP (host itself: localhost): 
java -cp "out;lib\gson-2.11.0.jar" client.ClientApp %HOST% 5555
pause
