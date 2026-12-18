@echo off
REM Windows: double-click to start the game server (host only)
cd /d "%~dp0"
javac -encoding UTF-8 -cp lib\gson-2.11.0.jar -d out src\shared\*.java src\server\*.java src\client\*.java || pause
ipconfig | findstr IPv4
echo Tell other players the IPv4 address above.
java -cp "out;lib\gson-2.11.0.jar" server.GameServer 5555
pause
