package server;

import java.io.*;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import shared.Message;
import shared.MsgType;

/**
 * 核心功能總驗收（真的開 Socket）：
 * (a) 連線/登入/建房/加房/滿房/房主斷線轉移/2~4 人角色分配/斷線不卡關
 * (b) 聊天室廣播多人同步
 * (c) ACT_CHANGE 換幕、全員 DIALOG_DONE 才往下
 * (d) 森林：東西北、固定排除草人符咒、恰好 1 條生路、60 秒、答錯扣 10 秒
 * (e) 鏡像：三碼公式、含右後座黑影說明、45 秒、答錯扣 5 秒
 * (f) 結局：通關 BAD END（墜谷圖）、森林／鏡像超時失敗結局
 * (g) 謎題前不計時討論：不倒數、不能作答、全員按開始才計時、斷線者不卡關
 * (h) 斷線接手：倒數中有人斷線，他的角色與線索轉給隊友，仍能解出唯一答案
 * 秒數與扣時從 puzzles.json 讀，改設定檔不必改測試。
 */
public class FullFeatureTest {
    static final int SLOW = 5611, FAST = 5612;   // SLOW：計時器幾乎不跳（驗證精確扣秒）；FAST：1 秒 = 10ms（驗證超時）
    static int forestLimit, forestPenalty, mirrorLimit, mirrorPenalty;

    public static void main(String[] args) throws Exception {
        GameConfig cfg = GameConfig.load(Path.of("config"));
        forestLimit = cfg.puzzle("p_forest").get("timeLimitSec").getAsInt();
        forestPenalty = cfg.puzzle("p_forest").get("wrongPenaltySec").getAsInt();
        mirrorLimit = cfg.puzzle("p_mirror").get("timeLimitSec").getAsInt();
        mirrorPenalty = cfg.puzzle("p_mirror").get("wrongPenaltySec").getAsInt();
        start(new GameServer(SLOW, cfg, 3_600_000));
        start(new GameServer(FAST, cfg, 10));
        Thread.sleep(500);

        fourPlayerFullGame();
        hostTransferAndRoleMerge();
        disconnectAndTimeouts();
        discussionPhase();
        handOverOnDisconnect();
        System.out.println("\nALL PASS");
    }

    // ===================== 4 人完整通關：a b c d e f =====================

    static void fourPlayerFullGame() throws Exception {
        section("4 人完整通關");
        String[] names = {"阿北", "阿安", "阿洋", "阿館"};
        List<Client> p = new ArrayList<>();
        for (String n : names) p.add(Client.login(SLOW, n));

        p.get(0).send(Message.of(MsgType.ROOM_CREATE));
        String code = p.get(0).waitFor(MsgType.ROOM_STATE).getString("code");
        for (int i = 1; i < 4; i++) {
            p.get(i).send(Message.of(MsgType.ROOM_JOIN).put("code", code));
            p.get(i).waitFor(MsgType.ROOM_STATE);
        }
        check(p.get(0).lastState(MsgType.ROOM_STATE, 4).getArray("players").size() == 4, "(a) 4 人加入同一房");

        Client fifth = Client.login(SLOW, "路人");
        fifth.send(Message.of(MsgType.ROOM_JOIN).put("code", code));
        check("ROOM_FULL".equals(fifth.waitFor(MsgType.ERROR).getString("code")), "(a) 第 5 人被拒（ROOM_FULL）");
        fifth.close();

        p.get(2).send(Message.of(MsgType.CHAT).put("text", "我這邊北方路口有紅色麻繩"));
        for (Client c : p) check("阿洋".equals(c.waitFor(MsgType.CHAT).getString("from")), "(b) 聊天訊息同步到全部 4 人");

        p.get(0).send(Message.of(MsgType.START));
        JsonObject assign = p.get(0).waitFor(MsgType.GAME_START).data().getAsJsonObject("assignments");
        check(assign.toString().equals("{\"P1\":[\"abei\"],\"P2\":[\"aan\"],\"P3\":[\"ayang\"],\"P4\":[\"aguan\"]}"),
                "(a) 4 人角色：阿北/阿安/阿洋/阿館 " + assign);

        // ---- (c) 換幕與對白同步 ----
        List<String> acts = new ArrayList<>();
        acts.add(expectAct(p, "act1", "img/bg/01_road.jpg"));
        for (Client c : p) c.waitFor(MsgType.DIALOG);
        for (int i = 0; i < 3; i++) p.get(i).send(Message.of(MsgType.DIALOG_DONE).put("dialogId", "d_act1"));
        check(p.get(0).poll(MsgType.DIALOG, 500) == null, "(c) 還有 1 人沒播完 → 不換幕");
        p.get(3).send(Message.of(MsgType.DIALOG_DONE).put("dialogId", "d_act1"));
        acts.add(expectAct(p, "act2", "img/bg/02_fog.jpg"));
        dialog(p, "d_act2");

        acts.add(expectAct(p, "act3", "img/bg/03_forest.jpg"));
        dialog(p, "d_act3_intro");

        // ---- (d) 森林 ----
        Map<String, Message> open = openAll(p);
        Message solverMsg = open.get("阿北");
        check(solverMsg.getBool("isSolver") && solverMsg.getArray("views").isEmpty(), "(d) 阿北是彙整者，自己沒有路口");
        check(solverMsg.getInt("timeLimitSec") == forestLimit, "(d) 森林限時 " + forestLimit + " 秒");
        check(solverMsg.data().getAsJsonObject("public").getAsJsonArray("banned").toString().equals("[\"破舊草人\",\"黃色符咒\"]"),
                "(d) 排除物件固定為草人、符咒");
        check(solverMsg.getArray("rules").get(1).getAsString().contains("破舊草人"), "(d) 題目文字含排除物件");
        Map<String, String> roadOf = Map.of("阿館", "E", "阿安", "W", "阿洋", "N");
        for (var e : roadOf.entrySet()) {
            JsonArray v = open.get(e.getKey()).getArray("views");
            check(v.size() == 1 && e.getValue().equals(v.get(0).getAsJsonObject().get("road").getAsString()),
                    "(d) 阿館=東、阿安=西、阿洋=北，各看一個路口");
        }
        String safe = solveForest(open.values());
        String wrong = safe.equals("E") ? "W" : "E";
        readyAll(p, "p_forest", forestLimit);
        p.get(3).send(Message.of(MsgType.SUBMIT).put("puzzleId", "p_forest").put("answer", wrong));
        check(!p.get(1).waitFor(MsgType.PUZZLE_RESULT).getBool("ok"), "(d) 答錯廣播全隊");
        check(p.get(1).waitFor(MsgType.TIMER).getInt("remainSec") == forestLimit - forestPenalty,
                "(d) 答錯扣 " + forestPenalty + " 秒（" + forestLimit + " → " + (forestLimit - forestPenalty) + "）");
        p.get(2).send(Message.of(MsgType.SUBMIT).put("puzzleId", "p_forest").put("answer", safe));   // 阿洋（非彙整者）作答
        for (Client c : p) { c.waitFor(MsgType.PUZZLE_RESULT); }
        check(true, "(d) 非彙整者也能答對，全員收到結果");
        dialog(p, "d_act3_solved");

        // ---- (e) 鏡像 ----
        acts.add(expectAct(p, "act4", "img/bg/04_car.jpg"));
        dialog(p, "d_act4_intro");
        open = openAll(p);
        Message aan = open.get("阿安");
        check(aan.getBool("isSolver") && aan.getArray("views").isEmpty(), "(e) 阿安是解題者");
        check(aan.getInt("timeLimitSec") == mirrorLimit, "(e) 鏡像限時 " + mirrorLimit + " 秒");
        check(aan.getArray("rules").get(2).getAsString().contains("右後座黑影"), "(e) 第三碼題目註明含右後座黑影");
        Map<String, String> mirrorOf = Map.of("阿館", "LEFT", "阿北", "REAR", "阿洋", "RIGHT");
        for (var e : mirrorOf.entrySet())
            check(e.getValue().equals(open.get(e.getKey()).getArray("views").get(0).getAsJsonObject().get("mirror").getAsString()),
                    "(e) 阿館=左後照鏡、阿北=車內後視鏡、阿洋=右後照鏡");
        String code3 = solveMirror(open.values());
        String bad = code3.equals("000") ? "111" : "000";
        readyAll(p, "p_mirror", mirrorLimit);
        p.get(0).send(Message.of(MsgType.SUBMIT).put("puzzleId", "p_mirror").put("answer", bad));
        check(p.get(1).waitFor(MsgType.TIMER).getInt("remainSec") == mirrorLimit - mirrorPenalty,
                "(e) 答錯扣 " + mirrorPenalty + " 秒（" + mirrorLimit + " → " + (mirrorLimit - mirrorPenalty) + "）");
        p.get(1).send(Message.of(MsgType.SUBMIT).put("puzzleId", "p_mirror").put("answer", code3));
        Message ok = p.get(3).waitFor(MsgType.PUZZLE_RESULT);
        while (!ok.getBool("ok")) ok = p.get(3).waitFor(MsgType.PUZZLE_RESULT);
        check(true, "(e) 三位數密碼正確：" + code3);
        dialog(p, "d_act4_solved");

        // ---- (f) 結局 ----
        acts.add(expectAct(p, "act5", "img/bg/05_panic.jpg"));
        dialog(p, "d_act5");
        for (Client c : p) {
            Message end = c.waitFor(MsgType.GAME_END);
            check("CLEARED".equals(end.getString("result")) && "img/bg/06_crash.jpg".equals(end.getString("image"))
                    && end.getString("text").contains("墜入山谷"), "(f) 通關 → 車內驚恐 → 衝出柵欄墜谷 BAD END");
        }
        check(acts.equals(List.of("act1", "act2", "act3", "act4", "act5")), "(c) 五幕依序：" + acts);
        for (Client c : p) c.close();
    }

    // ===================== 房主轉移與 2~3 人角色合併 =====================

    static void hostTransferAndRoleMerge() throws Exception {
        section("房主轉移與角色合併");
        Client a = Client.login(SLOW, "甲"), b = Client.login(SLOW, "乙"), c = Client.login(SLOW, "丙");
        String code = room(a, b, c);
        a.close();                                                       // 房主斷線
        Message st = b.lastState(MsgType.ROOM_STATE, 2);
        check(st.getString("hostId").equals(b.id), "(a) 房主斷線 → 下一位自動成為房主");

        Client d = Client.login(SLOW, "丁");
        d.send(Message.of(MsgType.ROOM_JOIN).put("code", code));
        d.waitFor(MsgType.ROOM_STATE);
        b.send(Message.of(MsgType.START));
        JsonObject as = b.waitFor(MsgType.GAME_START).data().getAsJsonObject("assignments");
        check(as.getAsJsonArray(b.id).toString().equals("[\"abei\",\"aguan\"]")
                && as.getAsJsonArray(c.id).toString().equals("[\"aan\"]")
                && as.getAsJsonArray(d.id).toString().equals("[\"ayang\"]"), "(a) 3 人：阿北兼阿館，其餘各一");

        Client e = Client.login(SLOW, "戊"), f = Client.login(SLOW, "己");
        room(e, f);
        e.send(Message.of(MsgType.START));
        as = e.waitFor(MsgType.GAME_START).data().getAsJsonObject("assignments");
        check(as.getAsJsonArray(e.id).toString().equals("[\"abei\",\"aguan\"]")
                && as.getAsJsonArray(f.id).toString().equals("[\"aan\",\"ayang\"]"), "(a) 2 人：阿北兼阿館、阿安兼阿洋");

        Client g = Client.login(SLOW, "庚");
        room(g);
        g.send(Message.of(MsgType.START));
        check("NOT_ENOUGH".equals(g.waitFor(MsgType.ERROR).getString("code")), "(a) 1 人不能開始");
        for (Client x : List.of(b, c, d, e, f, g)) x.close();
    }

    // ===================== 斷線不卡關、兩種超時結局 =====================

    static void disconnectAndTimeouts() throws Exception {
        section("斷線與超時（1 秒 = 10ms）");
        Client a = Client.login(FAST, "子"), b = Client.login(FAST, "丑");
        room(a, b);
        a.send(Message.of(MsgType.START));
        a.waitFor(MsgType.DIALOG);
        a.send(Message.of(MsgType.DIALOG_DONE).put("dialogId", "d_act1"));
        b.close();
        check("d_act2".equals(a.waitFor(MsgType.DIALOG).getString("dialogId")), "(a) 隊友斷線不卡關");
        a.send(Message.of(MsgType.DIALOG_DONE).put("dialogId", "d_act2"));
        a.waitFor(MsgType.DIALOG);
        a.send(Message.of(MsgType.DIALOG_DONE).put("dialogId", "d_act3_intro"));
        a.waitFor(MsgType.PUZZLE_OPEN);
        a.send(Message.of(MsgType.PUZZLE_READY).put("puzzleId", "p_forest"));
        Message end = a.waitFor(MsgType.GAME_END);
        check("FAIL".equals(end.getString("result")) && "lost_forest".equals(end.getString("endingId")), "(d)(f) 森林倒數超時 → 鬼打牆結局");
        a.close();

        Client c = Client.login(FAST, "寅"), d = Client.login(FAST, "卯");
        List<Client> p = List.of(c, d);
        room(c, d);
        c.send(Message.of(MsgType.START));
        dialog(p, "d_act1");
        dialog(p, "d_act2");
        dialog(p, "d_act3_intro");
        Map<String, Message> open = openAll(p);
        readyAll(p, "p_forest", forestLimit);
        c.send(Message.of(MsgType.SUBMIT).put("puzzleId", "p_forest").put("answer", solveForest(open.values())));
        dialog(p, "d_act3_solved");
        dialog(p, "d_act4_intro");
        openAll(p);
        readyAll(p, "p_mirror", mirrorLimit);
        end = c.waitFor(MsgType.GAME_END);
        check("FAIL".equals(end.getString("result")) && "lost_frost".equals(end.getString("endingId")), "(e)(f) 鏡像倒數超時 → 白霜封車結局");
        c.close();
        d.close();
    }

    // ===================== (g) 不計時討論階段 =====================

    static void discussionPhase() throws Exception {
        section("謎題前不計時討論（1 秒 = 10ms）");
        Client a = Client.login(FAST, "辰"), b = Client.login(FAST, "巳");
        List<Client> p = List.of(a, b);
        room(a, b);
        a.send(Message.of(MsgType.START));
        dialog(p, "d_act1");
        dialog(p, "d_act2");
        dialog(p, "d_act3_intro");
        openAll(p);

        check(a.poll(MsgType.TIMER, 2 * forestLimit * 10) == null, "(g) 討論階段超過倒數時間也不計時、不失敗");
        a.send(Message.of(MsgType.SUBMIT).put("puzzleId", "p_forest").put("answer", "E"));
        check("NOT_STARTED".equals(a.waitFor(MsgType.ERROR).getString("code")), "(g) 討論階段不能作答");

        a.send(Message.of(MsgType.PUZZLE_READY).put("puzzleId", "p_forest"));
        check(b.waitFor(MsgType.SYSTEM).getString("text").contains("1/2"), "(g) 準備進度廣播（1/2）");
        check(a.poll(MsgType.PUZZLE_START, 300) == null, "(g) 還有人沒按 → 不開始倒數");

        b.close();                                                // 沒按的人斷線
        Message st = a.waitFor(MsgType.PUZZLE_START);
        check(st.getInt("timeLimitSec") == forestLimit, "(g) 沒按的人斷線 → 自動開始倒數，不卡關");
        check("lost_forest".equals(a.waitFor(MsgType.GAME_END).getString("endingId")), "(g) 開始後照常倒數到超時");
        a.close();
    }

    // ===================== (h) 斷線接手 =====================

    static void handOverOnDisconnect() throws Exception {
        section("斷線接手角色");
        Client a = Client.login(SLOW, "午"), b = Client.login(SLOW, "未"), c = Client.login(SLOW, "申");
        List<Client> p = List.of(a, b, c);
        room(a, b, c);
        a.send(Message.of(MsgType.START));
        dialog(p, "d_act1");
        dialog(p, "d_act2");
        dialog(p, "d_act3_intro");
        Map<String, Message> open = openAll(p);
        readyAll(p, "p_forest", forestLimit);

        c.close();                                         // 阿洋（北方路口）倒數中斷線
        Message again = b.waitFor(MsgType.PUZZLE_OPEN);    // 角色最少的阿安接手
        check(again.getBool("started") && again.getArray("views").size() == 2, "(h) 斷線者的路口線索補發給隊友，倒數照常");
        check(b.waitFor(MsgType.ROOM_STATE).getArray("players").get(1).getAsJsonObject()
                .getAsJsonArray("roles").toString().equals("[\"aan\",\"ayang\"]"), "(h) 房間狀態顯示阿安兼阿洋");
        String safe = solveForest(List.of(open.get("午"), again));
        b.send(Message.of(MsgType.SUBMIT).put("puzzleId", "p_forest").put("answer", safe));
        check(a.waitFor(MsgType.PUZZLE_RESULT).getBool("ok"), "(h) 剩下的人仍能解出唯一生路");
        a.close();
        b.close();
    }

    // ===================== 工具 =====================

    /** 全員按「開始倒數」，確認收到 PUZZLE_START 且秒數正確。 */
    static void readyAll(List<Client> p, String puzzleId, int limit) throws IOException {
        for (Client c : p) c.send(Message.of(MsgType.PUZZLE_READY).put("puzzleId", puzzleId));
        for (Client c : p) check(c.waitFor(MsgType.PUZZLE_START).getInt("timeLimitSec") == limit, "(g) 全員按下才開始倒數（" + puzzleId + "）");
    }

    static String expectAct(List<Client> p, String actId, String image) throws IOException {
        for (Client c : p) {
            Message m = c.waitFor(MsgType.ACT_CHANGE);
            check(actId.equals(m.getString("actId")) && image.equals(m.getString("image")), "(c) ACT_CHANGE " + actId + " 載入 " + image);
        }
        return actId;
    }

    static void dialog(List<Client> p, String id) throws IOException {
        for (Client c : p) check(id.equals(c.waitFor(MsgType.DIALOG).getString("dialogId")), "(c) 對白 " + id);
        for (Client c : p) c.send(Message.of(MsgType.DIALOG_DONE).put("dialogId", id));
    }

    static Map<String, Message> openAll(List<Client> p) throws IOException {
        Map<String, Message> m = new LinkedHashMap<>();
        for (Client c : p) m.put(c.name, c.waitFor(MsgType.PUZZLE_OPEN));
        return m;
    }

    static String room(Client host, Client... others) throws IOException {
        host.send(Message.of(MsgType.ROOM_CREATE));
        String code = host.waitFor(MsgType.ROOM_STATE).getString("code");
        for (Client o : others) {
            o.send(Message.of(MsgType.ROOM_JOIN).put("code", code));
            o.waitFor(MsgType.ROOM_STATE);
        }
        return code;
    }

    static String solveForest(Collection<Message> opens) {
        List<String> banned = new ArrayList<>();
        for (JsonElement e : opens.iterator().next().data().getAsJsonObject("public").getAsJsonArray("banned")) banned.add(e.getAsString());
        List<String> safe = new ArrayList<>();
        for (Message m : opens)
            for (JsonElement e : m.getArray("views")) {
                JsonObject v = e.getAsJsonObject();
                if (ForestPathGenerator.isSafe(v.get("candles").getAsInt(), v.get("papers").getAsInt(), v.get("item").getAsString(), banned))
                    safe.add(v.get("road").getAsString());
            }
        check(safe.size() == 1, "(d) 合併所有人看到的路口，恰好 1 條生路");
        return safe.get(0);
    }

    static String solveMirror(Collection<Message> opens) {
        Map<String, JsonObject> m = new HashMap<>();
        for (Message o : opens)
            for (JsonElement e : o.getArray("views")) m.put(e.getAsJsonObject().get("mirror").getAsString(), e.getAsJsonObject());
        JsonObject left = m.get("LEFT"), rear = m.get("REAR"), hand = rear.getAsJsonObject("handprints");
        int x = left.get("ghosts").getAsInt(), c = hand.get("passenger").getAsInt(), d = hand.get("rearLeft").getAsInt();
        int e = hand.get("blocked").getAsInt(), f = m.get("RIGHT").getAsJsonArray("anomalies").size() + m.get("RIGHT").get("groundStain").getAsInt();
        check(left.get("wavers").getAsInt() == 3 && rear.get("extraShadow").getAsInt() == 1, "(e) 揮手 3 人、多出黑影 1 個");
        return "" + (3 + x) + (c + d) + (x + 1 + c + d + e + f);
    }

    static void start(GameServer s) {
        Thread t = new Thread(() -> { try { s.start(); } catch (IOException e) { throw new UncheckedIOException(e); } });
        t.setDaemon(true);
        t.start();
    }

    static void section(String name) { System.out.println("\n== " + name); }

    static final Set<String> printed = new HashSet<>();
    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        if (printed.add(name)) System.out.println("PASS " + name);
    }

    static class Client {
        final Socket socket;
        final PrintWriter out;
        final BufferedReader in;
        final Deque<Message> backlog = new ArrayDeque<>();
        String id, name;

        Client(int port) throws IOException {
            socket = new Socket("localhost", port);
            socket.setSoTimeout(5000);
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        }

        static Client login(int port, String name) throws IOException {
            Client c = new Client(port);
            c.name = name;
            c.send(Message.of(MsgType.LOGIN).put("name", name));
            c.id = c.waitFor(MsgType.LOGIN_OK).getString("playerId");
            return c;
        }

        void send(Message m) { out.println(m.toJson()); }
        void close() throws IOException { socket.close(); }

        /** 讀到指定類型為止（略過 TIMER、SYSTEM 等）。 */
        Message waitFor(MsgType type) throws IOException {
            while (true) {
                String line = in.readLine();
                if (line == null) throw new EOFException(name + " 連線已關閉，等不到 " + type);
                Message m = Message.fromJson(line);
                if (m.type() == type) return m;
            }
        }

        /** 讀到人數 = n 的 ROOM_STATE 為止。 */
        Message lastState(MsgType type, int n) throws IOException {
            while (true) {
                Message m = waitFor(type);
                if (m.getArray("players").size() == n) return m;
            }
        }

        /** 在 ms 內等指定類型，沒等到回 null（用來驗證「不該發生」）。 */
        Message poll(MsgType type, int ms) throws IOException {
            socket.setSoTimeout(ms);
            try {
                return waitFor(type);
            } catch (SocketTimeoutException e) {
                return null;
            } finally {
                socket.setSoTimeout(5000);
            }
        }
    }
}
