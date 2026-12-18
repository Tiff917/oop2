package server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import shared.Message;
import shared.MsgType;

/**
 * 連線管理 + 單執行緒派發。
 * - 每個 ClientHandler 讀取緒、計時器只做 enqueue（Producer）
 * - 唯一的派發執行緒依序 take 並執行對應 handler（Consumer + Command）
 * 因此 rooms / names / Room 內部狀態只被一條執行緒修改，不需要 synchronized。
 */
public class GameServer {
    public static final int DEFAULT_PORT = 5555;
    static final int MAX_PLAYERS = 4;
    static final int MAX_CHAT_LEN = 200;

    /** 佇列中的一筆指令：誰送的（計時器為 null）+ 訊息。 */
    private record Event(ClientHandler from, Message msg) { }

    private final int port;
    private final GameConfig config;
    private final long tickMillis;
    private final BlockingQueue<Event> queue = new LinkedBlockingQueue<>();
    private final Map<MsgType, BiConsumer<ClientHandler, Message>> handlers = new EnumMap<>(MsgType.class);

    // ---- 以下只由派發執行緒存取 ----
    private final Map<String, Room> rooms = new HashMap<>();
    private final Set<String> names = new HashSet<>();
    private final Random random = new Random();
    private int nextPlayerId = 1;

    /** @param tickMillis 一「秒」的實際毫秒數，正式 1000；測試可調小加速倒數。 */
    public GameServer(int port, GameConfig config, long tickMillis) {
        this.port = port;
        this.config = config;
        this.tickMillis = tickMillis;
        // Command：每種訊息對應一個處理函式，新增指令只要加一行，不必改 switch
        handlers.put(MsgType.LOGIN, this::onLogin);
        handlers.put(MsgType.ROOM_CREATE, this::onRoomCreate);
        handlers.put(MsgType.ROOM_JOIN, this::onRoomJoin);
        handlers.put(MsgType.ROOM_LEAVE, this::onRoomLeave);
        handlers.put(MsgType.CHAT, this::onChat);
        handlers.put(MsgType.START, (c, m) -> { Room r = roomOf(c, m); if (r != null) r.start(c, m); });
        handlers.put(MsgType.DIALOG_DONE, (c, m) -> { Room r = roomOf(c, m); if (r != null) r.dialogDone(c, m); });
        handlers.put(MsgType.PUZZLE_READY, (c, m) -> { Room r = roomOf(c, m); if (r != null) r.puzzleReady(c, m); });
        handlers.put(MsgType.SUBMIT, (c, m) -> { Room r = roomOf(c, m); if (r != null) r.submit(c, m); });
        handlers.put(MsgType.PLAYER_LEFT, this::onPlayerLeft);
        handlers.put(MsgType.TICK, (c, m) -> rooms.values().forEach(Room::tick));
    }

    /** 用法：java server.GameServer [port] [configDir] */
    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : DEFAULT_PORT;
        Path dir = Path.of(args.length > 1 ? args[1] : "config");
        new GameServer(port, GameConfig.load(dir), 1000).start();
    }

    /** 啟動派發緒與計時器後進入 accept 迴圈（會阻塞）。 */
    public void start() throws IOException {
        Thread dispatcher = new Thread(this::dispatchLoop, "dispatcher");
        dispatcher.setDaemon(true);
        dispatcher.start();
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ticker");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleAtFixedRate(() -> enqueue(null, Message.of(MsgType.TICK)), tickMillis, tickMillis, TimeUnit.MILLISECONDS);

        try (ServerSocket ss = new ServerSocket(port)) {
            System.out.println("GameServer listening on " + port);
            while (true) {
                Socket s = ss.accept();
                Thread t = new Thread(new ClientHandler(s, this), "client-" + s.getPort());
                t.setDaemon(true);
                t.start();
            }
        }
    }

    /** 任何執行緒都可呼叫；LinkedBlockingQueue 本身執行緒安全。 */
    void enqueue(ClientHandler from, Message msg) {
        queue.add(new Event(from, msg));
    }

    private void dispatchLoop() {
        while (true) {
            Event e;
            try { e = queue.take(); } catch (InterruptedException ex) { return; }
            BiConsumer<ClientHandler, Message> h = handlers.get(e.msg().type());
            try {
                if (h != null) h.accept(e.from(), e.msg());
                else if (e.from() != null) e.from().send(error("UNSUPPORTED", "尚未支援", e.msg().type()));
            } catch (RuntimeException ex) {   // 單一指令出錯不能讓派發緒死掉
                ex.printStackTrace();
                if (e.from() != null) e.from().send(error("SERVER", "伺服器錯誤", e.msg().type()));
            }
        }
    }

    // ================= 指令處理 =================

    private void onLogin(ClientHandler c, Message m) {
        String name = m.getString("name");
        if (c.playerId != null) { c.send(error("ALREADY_LOGIN", "已登入", m.type())); return; }
        if (name == null || name.isBlank() || name.length() > 12) { c.send(error("BAD_NAME", "暱稱需 1~12 字", m.type())); return; }
        name = name.strip();
        if (!names.add(name)) { c.send(error("NAME_TAKEN", "暱稱已被使用", m.type())); return; }
        c.playerId = "P" + nextPlayerId++;
        c.name = name;
        c.send(Message.of(MsgType.LOGIN_OK).put("playerId", c.playerId).put("name", name));
    }

    private void onRoomCreate(ClientHandler c, Message m) {
        if (!checkLobby(c, m)) return;
        String code;
        do { code = String.format("%04d", random.nextInt(10000)); } while (rooms.containsKey(code));
        Room room = new Room(code, config, random);
        rooms.put(code, room);
        room.add(c);
    }

    private void onRoomJoin(ClientHandler c, Message m) {
        if (!checkLobby(c, m)) return;
        Room room = rooms.get(m.getString("code"));
        if (room == null) { c.send(error("NO_ROOM", "房間不存在", m.type())); return; }
        if (room.phase() != Room.Phase.LOBBY) { c.send(error("STARTED", "遊戲已開始", m.type())); return; }
        if (room.size() >= MAX_PLAYERS) { c.send(error("ROOM_FULL", "房間已滿", m.type())); return; }
        room.add(c);
    }

    private void onRoomLeave(ClientHandler c, Message m) {
        if (c.roomCode == null) { c.send(error("NOT_IN_ROOM", "不在房間內", m.type())); return; }
        leaveRoom(c);
        c.send(Message.of(MsgType.SYSTEM).put("text", "你已離開房間"));
    }

    private void onChat(ClientHandler c, Message m) {
        Room room = roomOf(c, m);
        if (room == null) return;
        String text = m.getString("text");
        if (text == null || text.isBlank()) return;
        if (text.length() > MAX_CHAT_LEN) text = text.substring(0, MAX_CHAT_LEN);
        room.broadcast(Message.of(MsgType.CHAT)
                .put("from", c.name).put("text", text).put("ts", System.currentTimeMillis()));
    }

    private void onPlayerLeft(ClientHandler c, Message m) {
        if (c.roomCode != null) leaveRoom(c);
        if (c.name != null) names.remove(c.name);
        c.close();
    }

    // ================= 共用 =================

    private Room roomOf(ClientHandler c, Message m) {
        Room room = c.roomCode == null ? null : rooms.get(c.roomCode);
        if (room == null) c.send(error("NOT_IN_ROOM", "不在房間內", m.type()));
        return room;
    }

    private boolean checkLobby(ClientHandler c, Message m) {
        if (c.playerId == null) { c.send(error("NOT_LOGIN", "請先登入", m.type())); return false; }
        if (c.roomCode != null) { c.send(error("IN_ROOM", "已在房間內", m.type())); return false; }
        return true;
    }

    private void leaveRoom(ClientHandler c) {
        Room room = rooms.get(c.roomCode);
        room.remove(c);
        if (room.isEmpty()) rooms.remove(room.code);
    }

    static Message error(String code, String msg, MsgType reqType) {
        return Message.of(MsgType.ERROR).put("code", code).put("msg", msg)
                .put("reqType", reqType == null ? "" : reqType.name());
    }
}
