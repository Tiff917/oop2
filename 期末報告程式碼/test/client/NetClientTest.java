package client;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import shared.Message;
import shared.MsgType;

/** Client 網路層冒煙測試：NetClient 收訊 → EDT → MessageDispatcher 通知訂閱者。需先在 5555 啟動 GameServer。 */
public class NetClientTest {
    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 5555;
        BlockingQueue<Message> got = new LinkedBlockingQueue<>();
        MessageDispatcher d = new MessageDispatcher();
        d.subscribe(MsgType.LOGIN_OK, got::add);
        d.subscribe(MsgType.ROOM_STATE, got::add);
        d.subscribe(MsgType.CHAT, m -> { throw new RuntimeException("故意出錯的訂閱者"); });   // 不應影響下一個
        d.subscribe(MsgType.CHAT, got::add);

        NetClient c = new NetClient("localhost", port, d);
        c.send(Message.of(MsgType.LOGIN).put("name", "測試" + System.nanoTime() % 1000));
        check(take(got).type() == MsgType.LOGIN_OK, "登入");
        c.send(Message.of(MsgType.ROOM_CREATE));
        check(take(got).type() == MsgType.ROOM_STATE, "建房收到 ROOM_STATE");
        c.send(Message.of(MsgType.CHAT).put("text", "摩型啊"));
        check("摩型啊".equals(take(got).getString("text")), "單一訂閱者出錯不影響其他訂閱者");
        c.close();
        System.out.println("ALL PASS");
        System.exit(0);
    }

    static Message take(BlockingQueue<Message> q) throws InterruptedException {
        Message m = q.poll(3, TimeUnit.SECONDS);
        if (m == null) throw new AssertionError("FAIL: 逾時");
        return m;
    }

    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS " + name);
    }
}
