#!/bin/bash
# Mac：一台電腦同時開伺服器＋4 個玩家視窗（四分割），單機 demo / 備案用
cd "$(dirname "$0")"
javac -encoding UTF-8 -cp lib/gson-2.11.0.jar -d out src/shared/*.java src/server/*.java src/client/*.java || exit 1
java -cp out:lib/gson-2.11.0.jar server.GameServer 5555 &
SERVER=$!
trap "kill $SERVER 2>/dev/null" EXIT
sleep 2
i=1
for NAME in 阿北 阿安 阿洋 阿館; do
  java -cp out:lib/gson-2.11.0.jar client.ClientApp localhost 5555 "$NAME" $i &
  i=$((i+1))
  sleep 1
done
echo "依序：阿北按「建立房間」→ 阿安、阿洋、阿館輸入房號加入 → 阿北按「開始遊戲」"
echo "關閉此視窗會結束伺服器"
wait
