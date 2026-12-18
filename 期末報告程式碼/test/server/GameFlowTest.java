package server;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import shared.Message;
import shared.MsgType;

/**
 * 整合測試（真的開 Socket）：
 * 1. 兩人完整通關：五幕對白 → 森林（討論→開始倒數→先答錯再答對）→ 鏡像 → BAD END
 * 2. 斷線不卡關＋謎題超時進入失敗結局（倒數加速 100 倍）
 */
public class GameFlowTest {

    public static void main(String[] args) throws Exception {
        GameConfig cfg = GameConfig.load(Path.of("config"));
        startServer(new GameServer(5601, cfg, 1000));
        startServer(new GameServer(5602, cfg, 10));   // 1 秒 = 10ms
        Thread.sleep(500);
        fullGame(5601);
        disconnectAndTimeout(5602);
        System.out.println("ALL PASS");
    }

    static void fullGame(int port) throws Exception {
        Client a = new Client(port), b = new Client(port);
        a.login("阿北");
        b.login("阿安");
        a.send(Message.of(MsgType.ROOM_CREATE));
        String code = a.waitFor(MsgType.ROOM_STATE).getString("code");
        b.send(Message.of(MsgType.ROOM_JOIN).put("code", code));
        b.waitFor(MsgType.ROOM_STATE);

        b.send(Message.of(MsgType.START));
        check("NOT_HOST".equals(b.waitFor(MsgType.ERROR).getString("code")), "非房主不能開始");

        a.send(Message.of(MsgType.START));
        JsonObject assign = a.waitFor(MsgType.GAME_START).data().getAsJsonObject("assignments");
        b.waitFor(MsgType.GAME_START);
        check(assign.getAsJsonArray("P1").toString().equals("[\"abei\",\"aguan\"]")
                && assign.getAsJsonArray("P2").toString().equals("[\"aan\",\"ayang\"]"), "2 人角色合併 " + assign);

        bothDialog(a, b, "d_act1");
        bothDialog(a, b, "d_act2");
        bothDialog(a, b, "d_act3_intro");

        // ---- 森林 ----
        Message fa = a.waitFor(MsgType.PUZZLE_OPEN), fb = b.waitFor(MsgType.PUZZLE_OPEN);
        check(fa.getBool("isSolver") && !fb.getBool("isSolver"), "阿北是森林解題者");
        check(fa.getArray("views").size() == 1 && fb.getArray("views").size() == 2, "依角色單播：P1 看 1 個路口、P2 看 2 個");
        String safe = solveForest(fa, fb);
        readyBoth(a, b, "p_forest");
        String wrong = safe.equals("E") ? "W" : "E";

        b.send(Message.of(MsgType.SUBMIT).put("puzzleId", "p_forest").put("answer", wrong));
        Message r1 = a.waitFor(MsgType.PUZZLE_RESULT);
        check(!r1.getBool("ok") && "阿安".equals(r1.getString("by")), "答錯廣播給全隊");
        int after = a.waitFor(MsgType.TIMER).getInt("remainSec");
        check(after <= 160, "答錯扣 20 秒（剩 " + after + "）");

        b.send(Message.of(MsgType.SUBMIT).put("puzzleId", "p_forest").put("answer", safe));  // 非解題者也能作答
        check(a.waitFor(MsgType.PUZZLE_RESULT).getBool("ok"), "森林答對：" + safe);
        b.waitFor(MsgType.PUZZLE_RESULT);
        b.waitFor(MsgType.PUZZLE_RESULT);

        bothDialog(a, b, "d_act3_solved");
        bothDialog(a, b, "d_act4_intro");

        // ---- 鏡像 ----
        Message ma = a.waitFor(MsgType.PUZZLE_OPEN), mb = b.waitFor(MsgType.PUZZLE_OPEN);
        check(mb.getBool("isSolver"), "阿安是鏡像解題者");
        String code3 = solveMirror(ma, mb);
        readyBoth(a, b, "p_mirror");
        a.send(Message.of(MsgType.SUBMIT).put("puzzleId", "p_mirror").put("answer", code3));
        check(b.waitFor(MsgType.PUZZLE_RESULT).getBool("ok"), "鏡像答對：" + code3);

        bothDialog(a, b, "d_act4_solved");
        bothDialog(a, b, "d_act5");
        Message end = a.waitFor(MsgType.GAME_END);
        check("CLEARED".equals(end.getString("result")) && "bad_end".equals(end.getString("endingId")), "通關進入 BAD END");
        b.waitFor(MsgType.GAME_END);

        a.send(Message.of(MsgType.SUBMIT).put("puzzleId", "p_mirror").put("answer", code3));
        check("NOT_ACTIVE".equals(a.waitFor(MsgType.ERROR).getString("code")), "結束後不能再作答");
        a.close();
        b.close();
    }

    static void disconnectAndTimeout(int port) throws Exception {
        Client a = new Client(port), b = new Client(port);
        a.login("阿館");
        b.login("阿洋");
        a.send(Message.of(MsgType.ROOM_CREATE));
        String code = a.waitFor(MsgType.ROOM_STATE).getString("code");
        b.send(Message.of(MsgType.ROOM_JOIN).put("code", code));
        b.waitFor(MsgType.ROOM_STATE);
        a.send(Message.of(MsgType.START));

        a.waitFor(MsgType.DIALOG);
        a.send(Message.of(MsgType.DIALOG_DONE).put("dialogId", "d_act1"));
        b.close();                                            // B 沒播完就斷線
        check("d_act2".equals(a.waitFor(MsgType.DIALOG).getString("dialogId")), "隊友斷線不卡關，自動進下一幕");
        a.send(Message.of(MsgType.DIALOG_DONE).put("dialogId", "d_act2"));
        a.waitFor(MsgType.DIALOG);
        a.send(Message.of(MsgType.DIALOG_DONE).put("dialogId", "d_act3_intro"));
        a.waitFor(MsgType.PUZZLE_OPEN);
        a.send(Message.of(MsgType.PUZZLE_READY).put("puzzleId", "p_forest"));

        Message end = a.waitFor(MsgType.GAME_END);           // 不作答，等倒數結束
        check("FAIL".equals(end.getString("result")) && "lost_forest".equals(end.getString("endingId")), "森林超時進入失敗結局");
        a.close();
    }

    // ---- 用玩家看得到的資料解題（模擬聊天室對齊）----

    static String solveForest(Message... opens) {
        List<String> banned = new ArrayList<>();
        for (JsonElement e : opens[0].data().getAsJsonObject("public").getAsJsonArray("banned")) banned.add(e.getAsString());
        for (Message m : opens)
            for (JsonElement e : m.getArray("views")) {
                JsonObject v = e.getAsJsonObject();
                if (ForestPathGenerator.isSafe(v.get("candles").getAsInt(), v.get("papers").getAsInt(),
                        v.get("item").getAsString(), banned)) return v.get("road").getAsString();
            }
        throw new AssertionError("找不到生路");
    }

    static String solveMirror(Message... opens) {
        Map<String, JsonObject> m = new HashMap<>();
        for (Message o : opens)
            for (JsonElement e : o.getArray("views")) m.put(e.getAsJsonObject().get("mirror").getAsString(), e.getAsJsonObject());
        JsonObject hand = m.get("REAR").getAsJsonObject("handprints");
        int x = m.get("LEFT").get("ghosts").getAsInt();
        int c = hand.get("passenger").getAsInt(), d = hand.get("rearLeft").getAsInt(), e = hand.get("blocked").getAsInt();
        int f = m.get("RIGHT").getAsJsonArray("anomalies").size() + (m.get("RIGHT").has("groundStain") ? m.get("RIGHT").get("groundStain").getAsInt() : 0);
        return "" + (m.get("LEFT").get("wavers").getAsInt() + x) + (c + d) + (x + m.get("REAR").get("extraShadow").getAsInt() + c + d + e + f);
    }

    // ---- 工具 ----

    static void readyBoth(Client a, Client b, String puzzleId) throws IOException {
        for (Client c : new Client[]{a, b}) c.send(Message.of(MsgType.PUZZLE_READY).put("puzzleId", puzzleId));
        for (Client c : new Client[]{a, b}) c.waitFor(MsgType.PUZZLE_START);
    }

    static void bothDialog(Client a, Client b, String dialogId) throws IOException {
        for (Client c : new Client[]{a, b}) {
            String got = c.waitFor(MsgType.DIALOG).getString("dialogId");
            check(dialogId.equals(got), "播放對白 " + dialogId);
            c.send(Message.of(MsgType.DIALOG_DONE).put("dialogId", got));
        }
    }

    static void startServer(GameServer s) {
        Thread t = new Thread(() -> {
            try { s.start(); } catch (IOException e) { throw new UncheckedIOException(e); }
        });
        t.setDaemon(true);
        t.start();
    }

    static final Set<String> printed = new HashSet<>();
    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        if (printed.add(name)) System.out.println("PASS " + name);
    }

    static class Client {
        final Socket socket;
        final PrintWriter out;
        final BufferedReader in;

        Client(int port) throws IOException {
            socket = new Socket("localhost", port);
            socket.setSoTimeout(5000);
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        }

        void send(Message m) { out.println(m.toJson()); }
        void close() throws IOException { socket.close(); }

        void login(String name) throws IOException {
            send(Message.of(MsgType.LOGIN).put("name", name));
            waitFor(MsgType.LOGIN_OK);
        }

        /** 讀到指定類型為止（略過 TIMER、SYSTEM 等其他訊息）。 */
        Message waitFor(MsgType type) throws IOException {
            while (true) {
                String line = in.readLine();
                if (line == null) throw new EOFException("連線已關閉，等不到 " + type);
                Message m = Message.fromJson(line);
                if (m.type() == type) return m;
            }
        }
    }
}
