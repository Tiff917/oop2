#!/bin/bash
# Mac：雙擊啟動遊戲（每位玩家）
cd "$(dirname "$0")"
javac -encoding UTF-8 -cp lib/gson-2.11.0.jar -d out src/shared/*.java src/server/*.java src/client/*.java || exit 1
read -p "主機 IP（主機自己輸入 localhost）：" HOST
read -p "暱稱：" NAME
java -cp out:lib/gson-2.11.0.jar client.ClientApp "${HOST:-localhost}" 5555 "$NAME"
