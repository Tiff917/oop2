@echo off
REM Windows: server + 4 player windows in quarters (single-PC demo / backup)
cd /d "%~dp0"
javac -encoding UTF-8 -cp lib\gson-2.11.0.jar -d out src\shared\*.java src\server\*.java src\client\*.java || pause
start "GameServer" java -cp "out;lib\gson-2.11.0.jar" server.GameServer 5555
timeout /t 2 >nul
start "" javaw -cp "out;lib\gson-2.11.0.jar" client.ClientApp localhost 5555 ABei 1
timeout /t 1 >nul
start "" javaw -cp "out;lib\gson-2.11.0.jar" client.ClientApp localhost 5555 AAn 2
timeout /t 1 >nul
start "" javaw -cp "out;lib\gson-2.11.0.jar" client.ClientApp localhost 5555 AYang 3
timeout /t 1 >nul
start "" javaw -cp "out;lib\gson-2.11.0.jar" client.ClientApp localhost 5555 AGuan 4
