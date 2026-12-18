package server;

import java.util.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import shared.Message;
import shared.MsgType;

/**
 * 一間房的成員與遊戲進度。所有方法只由 GameServer 的派發執行緒呼叫，因此不需同步。
 * 流程：每幕 intro 對白 →（謎題：不計時討論 → 全員按開始 → 倒數作答）→ outro 對白 → 下一幕。
 * 「等全員」的地方（對白播完、開始倒數）都只算在線玩家，斷線者不會卡住大家。
 */
final class Room {
    enum Phase { LOBBY, PLAYING, ENDED }
    private enum Step { INTRO, DISCUSS, PUZZLE, OUTRO }

    /** 謎題 generator 名稱 → 實作（只有 2 種，用一個 Map 即可，不另做 Factory）。 */
    static final Map<String, PuzzleGenerator> GENERATORS = Map.of(
            "FOREST_PATH", new ForestPathGenerator(),
            "MIRROR_CODE", new MirrorCodeGenerator());

    final String code;
    private final GameConfig config;
    private final Random random;
    private final List<ClientHandler> members = new ArrayList<>();      // 第 0 位為房主
    private final Map<ClientHandler, List<String>> roles = new HashMap<>();

    private Phase phase = Phase.LOBBY;
    private JsonObject act;
    private Step step;
    private String waitingDialog;                                       // 正在等大家播完的對白
    private final Set<ClientHandler> dialogDone = new HashSet<>();
    private final Set<ClientHandler> timerReady = new HashSet<>();    // 討論階段已按「開始倒數」的人
    private JsonObject puzzle;
    private PuzzleGenerator.Generated current;
    private int remainSec;

    Room(String code, GameConfig config, Random random) {
        this.code = code;
        this.config = config;
        this.random = random;
    }

    Phase phase()      { return phase; }
    int size()         { return members.size(); }
    boolean isEmpty()  { return members.isEmpty(); }

    // ================= 成員 =================

    void add(ClientHandler c) {
        members.add(c);
        c.roomCode = code;
        system(c.name + " 加入了房間");
        broadcastState();
    }

    void remove(ClientHandler c) {
        members.remove(c);
        List<String> orphanRoles = roles.remove(c);
        dialogDone.remove(c);
        timerReady.remove(c);
        c.roomCode = null;
        if (members.isEmpty()) return;
        system(c.name + " 離開了房間");
        if (phase == Phase.PLAYING && orphanRoles != null) handOver(c.name, orphanRoles);
        broadcastState();
        if (waitingDialog != null) checkDialogDone();   // 斷線者不再擋住大家
        if (step == Step.DISCUSS) checkTimerReady();
    }

    // ================= 指令 =================

    void start(ClientHandler c, Message m) {
        if (phase != Phase.LOBBY) { c.send(GameServer.error("STARTED", "遊戲已開始", m.type())); return; }
        if (c != members.get(0)) { c.send(GameServer.error("NOT_HOST", "只有房主可以開始", m.type())); return; }
        if (members.size() < 2) { c.send(GameServer.error("NOT_ENOUGH", "至少需要 2 人", m.type())); return; }

        List<List<String>> split = config.roleSplit(members.size());
        JsonObject assignments = new JsonObject();
        for (int i = 0; i < members.size(); i++) {
            roles.put(members.get(i), split.get(i));
            assignments.add(members.get(i).playerId, toArray(split.get(i)));
        }
        phase = Phase.PLAYING;
        broadcast(Message.of(MsgType.GAME_START).put("scenarioId", config.scenarioId()).put("assignments", assignments));
        broadcastState();
        enterAct(config.firstAct());
    }

    void dialogDone(ClientHandler c, Message m) {
        if (waitingDialog == null || !waitingDialog.equals(m.getString("dialogId"))) return;  // 過期訊息直接忽略
        dialogDone.add(c);
        checkDialogDone();
    }

    /** 討論階段：玩家按「開始倒數」。全員按下才開始計時。 */
    void puzzleReady(ClientHandler c, Message m) {
        if (step != Step.DISCUSS || !GameConfig.str(puzzle, "id").equals(m.getString("puzzleId"))) return;  // 過期訊息忽略
        if (!timerReady.add(c)) return;
        system(c.name + " 準備好了（" + timerReady.size() + "/" + members.size() + "）");
        checkTimerReady();
    }

    void submit(ClientHandler c, Message m) {
        if (step == Step.DISCUSS) {
            c.send(GameServer.error("NOT_STARTED", "討論階段：全員按「開始倒數」後才能作答", m.type()));
            return;
        }
        if (step != Step.PUZZLE || !GameConfig.str(puzzle, "id").equals(m.getString("puzzleId"))) {
            c.send(GameServer.error("NOT_ACTIVE", "此謎題目前無法作答", m.type()));
            return;
        }
        String answer = m.getString("answer");
        boolean ok = current.check(answer);
        JsonObject hints = puzzle.getAsJsonObject("hints");
        broadcast(Message.of(MsgType.PUZZLE_RESULT)
                .put("puzzleId", GameConfig.str(puzzle, "id")).put("ok", ok)
                .put("by", c.name).put("answer", answer == null ? "" : answer)
                .put("text", GameConfig.str(hints, ok ? "correct" : "wrong")));
        if (ok) {
            current = null;
            step = Step.OUTRO;
            playDialog(GameConfig.str(act, "outroDialog"));
        } else {
            remainSec = Math.max(0, remainSec - puzzle.get("wrongPenaltySec").getAsInt());
            broadcastTimer();
            if (remainSec == 0) endGame("FAIL:" + GameConfig.str(puzzle, "id"));
        }
    }

    /** GameServer 每秒呼叫一次。 */
    void tick() {
        if (step != Step.PUZZLE) return;
        remainSec--;
        broadcastTimer();
        if (remainSec <= 0) endGame("FAIL:" + GameConfig.str(puzzle, "id"));
    }

    // ================= 流程 =================

    private void enterAct(JsonObject a) {
        act = a;
        step = Step.INTRO;
        broadcast(Message.of(MsgType.ACT_CHANGE).put("actId", GameConfig.str(a, "id"))
                .put("image", config.image(GameConfig.str(a, "image")))
                .put("overlay", GameConfig.str(a, "overlay")));
        playDialog(GameConfig.str(a, "introDialog"));
    }

    private void playDialog(String dialogId) {
        if (dialogId == null) { advance(); return; }
        waitingDialog = dialogId;
        dialogDone.clear();
        broadcast(Message.of(MsgType.DIALOG).put("dialogId", dialogId));
    }

    private void checkDialogDone() {
        if (!dialogDone.containsAll(members)) return;
        waitingDialog = null;
        advance();
    }

    /** 斷線備案：斷線者的角色交給目前角色最少的隊友；謎題進行中就補發他看得到的線索。 */
    private void handOver(String leaver, List<String> orphanRoles) {
        ClientHandler to = members.get(0);
        for (ClientHandler p : members) if (roles.get(p).size() < roles.get(to).size()) to = p;
        List<String> merged = new ArrayList<>(roles.get(to));
        merged.addAll(orphanRoles);
        roles.put(to, merged);
        system(leaver + " 斷線，他的角色與線索由 " + to.name + " 接手");
        if (step == Step.DISCUSS || step == Step.PUZZLE) sendPuzzleOpen(to);
    }

    private void checkTimerReady() {
        if (!timerReady.containsAll(members)) return;
        step = Step.PUZZLE;
        broadcast(Message.of(MsgType.PUZZLE_START).put("puzzleId", GameConfig.str(puzzle, "id")).put("timeLimitSec", remainSec));
    }

    private void advance() {
        String puzzleId = GameConfig.str(act, "puzzleId");
        if (step == Step.INTRO && puzzleId != null) { startPuzzle(puzzleId); return; }
        String next = GameConfig.str(act, "next");
        if ("END".equals(next)) endGame("WIN");
        else enterAct(config.act(next));
    }

    private void startPuzzle(String puzzleId) {
        puzzle = config.puzzle(puzzleId);
        step = Step.DISCUSS;                // 先不計時討論，tick() 只在 PUZZLE 時倒數
        timerReady.clear();
        PuzzleGenerator gen = GENERATORS.get(GameConfig.str(puzzle, "generator"));
        current = puzzle.has("fixed")                       // 有 fixed 就用固定題目（demo），否則每局隨機
                ? gen.fixed(puzzle.getAsJsonObject("params"), puzzle.getAsJsonObject("fixed"))
                : gen.generate(puzzle.getAsJsonObject("params"), random);
        remainSec = puzzle.get("timeLimitSec").getAsInt();
        for (ClientHandler p : members) sendPuzzleOpen(p);
    }

    /** 依角色單播：每人只看得到自己（含接手的）角色那份；started = 已在倒數（斷線補發時用）。 */
    private void sendPuzzleOpen(ClientHandler p) {
        String solver = GameConfig.str(puzzle, "solverRole");
        JsonArray views = new JsonArray();
        for (String r : roles.get(p)) {
            JsonObject v = current.roleViews().get(r);
            if (v != null) views.add(v);
        }
        p.send(Message.of(MsgType.PUZZLE_OPEN)
                .put("puzzleId", GameConfig.str(puzzle, "id"))
                .put("warning", GameConfig.str(puzzle, "warning"))
                .put("rules", formatRules(puzzle.getAsJsonArray("rules"), current.publicData()))
                .put("public", current.publicData())
                .put("views", views)
                .put("solverRole", solver)
                .put("isSolver", roles.get(p).contains(solver))
                .put("started", step == Step.PUZZLE)
                .put("timeLimitSec", remainSec));
    }

    private void endGame(String when) {
        phase = Phase.ENDED;
        step = null;
        waitingDialog = null;
        current = null;
        JsonObject ending = config.ending(when);
        broadcast(Message.of(MsgType.GAME_END)
                .put("result", when.startsWith("FAIL") ? "FAIL" : "CLEARED")
                .put("endingId", GameConfig.str(ending, "id"))
                .put("image", config.image(GameConfig.str(ending, "image")))
                .put("overlay", GameConfig.str(ending, "overlay"))
                .put("text", GameConfig.str(ending, "text")));
        broadcastState();
    }

    // ================= 廣播 =================

    void broadcast(Message msg) {
        for (ClientHandler p : members) p.send(msg);
    }

    private void system(String text) {
        broadcast(Message.of(MsgType.SYSTEM).put("text", text));
    }

    private void broadcastTimer() {
        broadcast(Message.of(MsgType.TIMER).put("remainSec", remainSec));
    }

    private void broadcastState() {
        JsonArray players = new JsonArray();
        for (ClientHandler p : members) {
            JsonObject o = new JsonObject();
            o.addProperty("id", p.playerId);
            o.addProperty("name", p.name);
            o.add("roles", toArray(roles.getOrDefault(p, List.of())));
            players.add(o);
        }
        broadcast(Message.of(MsgType.ROOM_STATE).put("code", code)
                .put("hostId", members.get(0).playerId)
                .put("phase", phase.name()).put("players", players));
    }

    /** 把規則文字中的 {banned0}、{banned1} 換成本局實際物件。 */
    private static JsonArray formatRules(JsonArray rules, JsonObject pub) {
        JsonArray out = new JsonArray();
        for (JsonElement e : rules) {
            String s = e.getAsString();
            if (pub.has("banned")) {
                JsonArray b = pub.getAsJsonArray("banned");
                for (int i = 0; i < b.size(); i++) s = s.replace("{banned" + i + "}", b.get(i).getAsString());
            }
            out.add(s);
        }
        return out;
    }

    private static JsonArray toArray(List<String> list) {
        JsonArray a = new JsonArray();
        list.forEach(a::add);
        return a;
    }
}
