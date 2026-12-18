package client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import shared.Message;
import shared.MsgType;

/**
 * 連接網路與畫面：訂閱 Server 訊息 → 更新本地狀態與各面板；把使用者動作轉成訊息送出。
 * 所有方法都在 Swing EDT 執行。
 */
public class GameClientController implements ControlPanel.Actions {
    private final Scenario sc;
    private final ScenePanel scene;
    private final ChatPanel chat;
    private final ControlPanel control;
    private final MessageDispatcher dispatcher = new MessageDispatcher();
    private NetClient net;

    // 本地狀態
    private String myId;
    private final List<String> myRoles = new ArrayList<>();
    private String puzzleId;
    private String roomCode;
    private javax.swing.Timer returnTimer;
    static final int RETURN_SEC = 10;

    public GameClientController(Scenario sc, ScenePanel scene, ChatPanel chat, ControlPanel control) {
        this.sc = sc;
        this.scene = scene;
        this.chat = chat;
        this.control = control;
        scene.setOnDialogDone(id -> send(Message.of(MsgType.DIALOG_DONE).put("dialogId", id)));

        dispatcher.subscribe(MsgType.LOGIN_OK, m -> { myId = m.getString("playerId"); chat.append("【系統】登入成功：" + m.getString("name")); });
        dispatcher.subscribe(MsgType.ROOM_STATE, this::onRoomState);
        dispatcher.subscribe(MsgType.GAME_START, this::onGameStart);
        dispatcher.subscribe(MsgType.ACT_CHANGE, m -> scene.setAct(m.getString("image"), m.getString("overlay")));
        dispatcher.subscribe(MsgType.DIALOG, m -> { control.showEmpty(); scene.playDialog(m.getString("dialogId")); });
        dispatcher.subscribe(MsgType.PUZZLE_OPEN, this::onPuzzleOpen);
        dispatcher.subscribe(MsgType.PUZZLE_START, m -> { scene.startTimer(m.getInt("timeLimitSec")); control.startAnswering(); });
        dispatcher.subscribe(MsgType.TIMER, m -> scene.setRemain(m.getInt("remainSec")));
        dispatcher.subscribe(MsgType.PUZZLE_RESULT, this::onPuzzleResult);
        dispatcher.subscribe(MsgType.CHAT, m -> chat.append(m.getString("from") + "：" + m.getString("text")));
        dispatcher.subscribe(MsgType.SYSTEM, m -> chat.append("【系統】" + m.getString("text")));
        dispatcher.subscribe(MsgType.ERROR, this::onError);
        dispatcher.subscribe(MsgType.GAME_END, m -> {
            control.showLobby();   // 結束後可按「離開房間」再建新房
            boolean fail = "FAIL".equals(m.getString("result"));
            scene.showEnding(m.getString("image"), m.getString("overlay"), m.getString("text"), fail);
            if (fail) startReturnCountdown();
        });
    }

    public void connect(String host, int port, String name) throws IOException {
        net = new NetClient(host, port, dispatcher);
        send(Message.of(MsgType.LOGIN).put("name", name));
    }

    // ================= Server → 畫面 =================

    /** 暱稱重複或不合法時重新詢問，否則玩家會卡在未登入狀態。 */
    private void onError(Message m) {
        chat.append("⚠ " + m.getString("msg"));
        if (!"LOGIN".equals(m.getString("reqType"))) return;
        String name = javax.swing.JOptionPane.showInputDialog(chat, m.getString("msg") + "，請換一個暱稱");
        if (name != null && !name.isBlank()) send(Message.of(MsgType.LOGIN).put("name", name.strip()));
    }

    /** GAME OVER 後倒數 10 秒，自動離開房間並回到標題畫面。 */
    private void startReturnCountdown() {
        int[] left = {RETURN_SEC};
        scene.setEndNote(left[0] + " 秒後返回主畫面");
        if (returnTimer != null) returnTimer.stop();
        returnTimer = new javax.swing.Timer(1000, e -> {
            if (--left[0] > 0) { scene.setEndNote(left[0] + " 秒後返回主畫面"); return; }
            returnTimer.stop();
            leaveRoom();
            scene.resetToTitle();
            chat.append("【系統】已返回主畫面，可重新建立或加入房間");
        });
        returnTimer.start();
    }

    private void onRoomState(Message m) {
        roomCode = m.getString("code");
        StringBuilder names = new StringBuilder();
        for (JsonElement p : m.getArray("players")) {
            JsonObject o = p.getAsJsonObject();
            names.append(o.get("name").getAsString());
            if (o.get("id").getAsString().equals(m.getString("hostId"))) names.append("(房主)");
            names.append(' ');
        }
        boolean isHost = m.getString("hostId").equals(myId);
        boolean lobby = "LOBBY".equals(m.getString("phase"));
        control.showRoom("房號 " + m.getString("code") + "｜" + names.toString().strip(),
                isHost && lobby && m.getArray("players").size() >= 2);
    }

    private void onGameStart(Message m) {
        myRoles.clear();
        JsonArray roles = m.data().getAsJsonObject("assignments").getAsJsonArray(myId);
        StringBuilder sb = new StringBuilder();
        for (JsonElement r : roles) {
            myRoles.add(r.getAsString());
            sb.append(sc.roleName(r.getAsString())).append(' ');
        }
        chat.append("【系統】遊戲開始！你扮演：" + sb.toString().strip());
        control.showEmpty();
    }

    private void onPuzzleOpen(Message m) {
        puzzleId = m.getString("puzzleId");
        scene.openPuzzle(puzzleId, m.getArray("views"), m.getInt("timeLimitSec"));
        List<String> labels = new ArrayList<>();
        for (JsonObject v : scene.views())
            labels.add(v.has("roadName") ? v.get("roadName").getAsString() : mirrorName(v.get("mirror").getAsString()));
        control.showPuzzle(m.data(), labels);
        if (m.getBool("started")) {            // 斷線接手時補發：倒數已在進行
            scene.startTimer(m.getInt("timeLimitSec"));
            control.startAnswering();
        }
    }

    private void onPuzzleResult(Message m) {
        boolean ok = m.getBool("ok");
        String line = m.getString("by") + " 回答「" + m.getString("answer") + "」：" + (ok ? "正確" : "錯誤") + "　" + m.getString("text");
        chat.append("【解謎】" + line);
        control.showResult(line);
        if (ok) { puzzleId = null; scene.closePuzzle(); }
    }

    // ================= 使用者動作 → Server =================

    public void say(String text)          { send(Message.of(MsgType.CHAT).put("text", text)); }
    @Override public void createRoom()    { send(Message.of(MsgType.ROOM_CREATE)); }
    @Override public void joinRoom(String code) { send(Message.of(MsgType.ROOM_JOIN).put("code", code)); }
    @Override public void startGame()     { send(Message.of(MsgType.START)); }
    @Override public void leaveRoom() {
        if (roomCode == null) return;            // 已離開（例如手動按過離開房間）
        roomCode = null;
        send(Message.of(MsgType.ROOM_LEAVE));
        control.showRoom("尚未加入房間", false);
        scene.resetToTitle();
    }
    @Override public void switchView(int i) { scene.setViewIndex(i); }
    @Override public void readyTimer()    { if (puzzleId != null) send(Message.of(MsgType.PUZZLE_READY).put("puzzleId", puzzleId)); }
    @Override public void submit(String answer) {
        if (puzzleId != null) send(Message.of(MsgType.SUBMIT).put("puzzleId", puzzleId).put("answer", answer));
    }

    private void send(Message m) {
        if (net != null) net.send(m);
    }

    // ================= 小工具 =================

    private static String mirrorName(String code) {
        return switch (code) {
            case "LEFT" -> "左後照鏡";
            case "REAR" -> "車內後視鏡";
            default -> "右後照鏡";
        };
    }
}
