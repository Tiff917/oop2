package server;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import shared.Message;
import shared.MsgType;

/** 自動化冒煙測試：啟動 Server，模擬兩位玩家登入、建房、加房、聊天、離開、斷線。 */
public class ChatSmokeTest {
    static final int PORT = 5599;

    public static void main(String[] args) throws Exception {
        Thread s = new Thread(() -> {
            try { new GameServer(PORT, GameConfig.load(java.nio.file.Path.of("config")), 1000).start(); } catch (IOException e) { throw new UncheckedIOException(e); }
        });
        s.setDaemon(true);
        s.start();
        Thread.sleep(500);

        TestClient a = new TestClient(), b = new TestClient();

        a.send(Message.of(MsgType.LOGIN).put("name", "阿北"));
        check(a.waitFor(MsgType.LOGIN_OK) != null, "A 登入");

        b.send(Message.of(MsgType.LOGIN).put("name", "阿北"));
        check("NAME_TAKEN".equals(b.waitFor(MsgType.ERROR).getString("code")), "重複暱稱被拒");
        b.send(Message.of(MsgType.LOGIN).put("name", "阿安"));
        check(b.waitFor(MsgType.LOGIN_OK) != null, "B 登入");

        a.send(Message.of(MsgType.ROOM_CREATE));
        String code = a.waitFor(MsgType.ROOM_STATE).getString("code");
        check(code != null && code.length() == 4, "A 建房 " + code);

        b.send(Message.of(MsgType.ROOM_JOIN).put("code", code));
        check(b.waitFor(MsgType.ROOM_STATE).getArray("players").size() == 2, "B 加房，房內 2 人");
        check(a.waitFor(MsgType.ROOM_STATE).getArray("players").size() == 2, "A 收到 2 人狀態");

        a.send(Message.of(MsgType.CHAT).put("text", "摩型啊在車上"));
        check("摩型啊在車上".equals(b.waitFor(MsgType.CHAT).getString("text")), "B 收到 A 的聊天");
        check("阿北".equals(a.waitFor(MsgType.CHAT).getString("from")), "A 也收到自己的聊天");

        a.out.println("garbage");
        check("BAD_MESSAGE".equals(a.waitFor(MsgType.ERROR).getString("code")), "壞訊息回 ERROR");

        b.send(Message.of(MsgType.ROOM_LEAVE));
        check(a.waitFor(MsgType.ROOM_STATE).getArray("players").size() == 1, "B 離開，A 看到剩 1 人");

        b.send(Message.of(MsgType.ROOM_JOIN).put("code", code));
        check(a.waitFor(MsgType.ROOM_STATE).getArray("players").size() == 2, "B 重新加入");
        b.waitFor(MsgType.ROOM_STATE);   // 消化 B 自己加入時收到的狀態

        a.socket.close();   // 模擬 A 斷線（房主）
        Message st = b.waitFor(MsgType.ROOM_STATE);
        check(st.getArray("players").size() == 1 && "P2".equals(st.getString("hostId")), "A 斷線，B 自動成為房主");

        System.out.println("ALL PASS");
    }

    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS " + name);
    }

    static class TestClient {
        final Socket socket = new Socket("localhost", PORT);
        final PrintWriter out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
        final BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        TestClient() throws IOException { socket.setSoTimeout(3000); }

        void send(Message m) { out.println(m.toJson()); }

        /** 讀到指定類型為止（略過 SYSTEM 等其他訊息）；逾時丟例外。 */
        Message waitFor(MsgType type) throws IOException {
            while (true) {
                String line = in.readLine();
                if (line == null) throw new EOFException("連線已關閉");
                Message m = Message.fromJson(line);
                if (m.type() == type) return m;
            }
        }
    }
}
