#!/bin/bash
# Mac：雙擊啟動伺服器（主機用）
cd "$(dirname "$0")"
javac -encoding UTF-8 -cp lib/gson-2.11.0.jar -d out src/shared/*.java src/server/*.java src/client/*.java || exit 1
echo "本機 IP：$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1)  ← 告訴其他玩家"
java -cp out:lib/gson-2.11.0.jar server.GameServer 5555
