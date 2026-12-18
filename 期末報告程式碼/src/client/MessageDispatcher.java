package client;

import java.util.*;
import java.util.function.Consumer;
import shared.Message;
import shared.MsgType;

/**
 * Observer：依 MsgType 通知訂閱者。NetClient 不必認識任何面板，新增面板只要多訂閱一次。
 * 只在 Swing EDT 上呼叫（NetClient 已用 invokeLater 切換），所以不需同步。
 */
public final class MessageDispatcher {
    private final Map<MsgType, List<Consumer<Message>>> listeners = new EnumMap<>(MsgType.class);

    public void subscribe(MsgType type, Consumer<Message> listener) {
        listeners.computeIfAbsent(type, k -> new ArrayList<>()).add(listener);
    }

    public void unsubscribe(MsgType type, Consumer<Message> listener) {
        List<Consumer<Message>> list = listeners.get(type);
        if (list != null) list.remove(listener);
    }

    public void dispatch(Message msg) {
        for (Consumer<Message> l : List.copyOf(listeners.getOrDefault(msg.type(), List.of()))) {
            try {
                l.accept(msg);
            } catch (RuntimeException e) {   // 單一訂閱者出錯不影響其他人
                e.printStackTrace();
            }
        }
    }
}
