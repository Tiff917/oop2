package server;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import shared.Message;
import shared.MsgType;

/**
 * 一條連線一個讀取執行緒：只負責「讀一行 → 解析 → 丟進 GameServer 佇列」，不碰任何遊戲狀態。
 * playerId / name / roomCode 三個欄位只由 GameServer 的派發執行緒讀寫。
 */
public class ClientHandler implements Runnable {
    private final Socket socket;
    private final GameServer server;
    private final PrintWriter out;

    // ---- 只由派發執行緒存取 ----
    String playerId;
    String name;
    String roomCode;

    public ClientHandler(Socket socket, GameServer server) throws IOException {
        this.socket = socket;
        this.server = server;
        this.out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
    }

    @Override
    public void run() {
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isBlank()) continue;
                try {
                    Message msg = Message.fromJson(line);
                    if (msg.type() == MsgType.PLAYER_LEFT || msg.type() == MsgType.TICK) {
                        send(GameServer.error("FORBIDDEN", "內部訊息不可由 Client 送出", msg.type()));
                        continue;
                    }
                    server.enqueue(this, msg);
                } catch (IllegalArgumentException e) {
                    send(GameServer.error("BAD_MESSAGE", "格式錯誤", null));
                }
            }
        } catch (IOException ignored) {
            // 連線中斷，交給 finally 處理
        } finally {
            server.enqueue(this, Message.of(MsgType.PLAYER_LEFT));
        }
    }

    /** 可能被多條執行緒呼叫（派發緒、讀取緒回 ERROR），所以加鎖避免兩則訊息寫在同一行。 */
    public synchronized void send(Message msg) {
        out.println(msg.toJson());
    }

    void close() {
        try { socket.close(); } catch (IOException ignored) { }
    }
}
