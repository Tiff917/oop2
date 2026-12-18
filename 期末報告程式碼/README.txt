消失的五分鐘 — 多人連線說明
========================================
需求：Java 17 以上（終端機輸入 java -version 確認）
所有人連同一個 Wi-Fi（教室 Wi-Fi 若連不上，改用手機熱點）

【主機（一台）】
  Mac：雙擊 start-server.command     Windows：雙擊 start-server.bat
  視窗會顯示本機 IP，告訴其他人。主機自己要玩，再開 start-client，IP 輸入 localhost
  跳出防火牆/「允許傳入連線」時請按允許

【其他玩家】
  Mac：雙擊 start-client.command     Windows：雙擊 start-client.bat
  輸入主機 IP 與暱稱（Windows 會跳出視窗輸入暱稱）

【開始】
  主機按「建立房間」→ 告訴大家房號 → 其他人輸入房號按「加入房間」→ 主機按「開始遊戲」

【Mac 雙擊顯示「無法打開」】
  對檔案按右鍵 → 打開；或在終端機進入此資料夾執行： sh start-client.command

【連不上】
  Mac： nc -vz 主機IP 5555
  Windows PowerShell： Test-NetConnection 主機IP -Port 5555
  失敗通常是 Wi-Fi 擋裝置互連（換手機熱點）或防火牆未允許 Java

【單機四分割 demo / 備案】
  Mac：雙擊 start-demo-4.command     Windows：雙擊 start-demo-4.bat
  自動開伺服器與 4 個玩家視窗（各佔螢幕 1/4，左上阿北、右上阿安、左下阿洋、右下阿館）
  依序：阿北建立房間 → 阿安、阿洋、阿館輸入房號加入 → 阿北開始遊戲
  手動指定格位：java -cp out:lib/gson-2.11.0.jar client.ClientApp localhost 5555 暱稱 格位(1~4)
