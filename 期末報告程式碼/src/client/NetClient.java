package client;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import javax.swing.SwingUtilities;
import shared.Message;
import shared.MsgType;

/** TCP 連線：讀取緒收到一行 JSON → 切回 Swing EDT → 交給 MessageDispatcher。 */
public final class NetClient {
    private final Socket socket;
    private final PrintWriter out;

    public NetClient(String host, int port, MessageDispatcher dispatcher) throws IOException {
        socket = new Socket(host, port);
        out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

        Thread reader = new Thread(() -> {
            try {
                String line;
                while ((line = in.readLine()) != null) {
                    Message m = Message.fromJson(line);
                    SwingUtilities.invokeLater(() -> dispatcher.dispatch(m));
                }
            } catch (IOException | IllegalArgumentException ignored) {
                // 斷線或壞訊息，往下通知
            }
            SwingUtilities.invokeLater(() -> dispatcher.dispatch(
                    Message.of(MsgType.SYSTEM).put("text", "與伺服器的連線已中斷")));
        }, "net-reader");
        reader.setDaemon(true);
        reader.start();
    }

    public synchronized void send(Message msg) {
        out.println(msg.toJson());
    }

    public void close() {
        try { socket.close(); } catch (IOException ignored) { }
    }
}
