package client;

import java.awt.BorderLayout;
import java.nio.file.Path;
import javax.swing.*;

/**
 * Client 進入點。用法：java client.ClientApp [host] [port] [暱稱] [格位 1~4]
 * 省略暱稱時會跳出輸入框。給格位時視窗佔螢幕 1/4（1 左上、2 右上、3 左下、4 右下），
 * 方便一台電腦同時顯示四個玩家；不給則最大化。工作目錄需為專案根目錄（讀 config/ 與 assets/）。
 */
public class ClientApp {
    /** F11（Mac 可用 Ctrl+Cmd+F 或視窗綠色按鈕）切換全螢幕。 */
    private static void bindFullScreen(JFrame f) {
        JRootPane root = f.getRootPane();
        Action toggle = new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                java.awt.GraphicsDevice gd = f.getGraphicsConfiguration().getDevice();
                gd.setFullScreenWindow(gd.getFullScreenWindow() == f ? null : f);
            }
        };
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("F11"), "fullscreen");
        root.getActionMap().put("fullscreen", toggle);
    }

    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 5555;
        String nameArg = args.length > 2 ? args[2] : null;
        int tile = args.length > 3 ? Integer.parseInt(args[3]) : 0;

        SwingUtilities.invokeLater(() -> {
            try {
                Scenario sc = Scenario.load(Path.of("config"), Path.of("assets"));
                String name = nameArg != null ? nameArg : JOptionPane.showInputDialog(null, "輸入暱稱", "消失的五分鐘", JOptionPane.QUESTION_MESSAGE);
                if (name == null || name.isBlank()) System.exit(0);

                ScenePanel scene = new ScenePanel(sc);
                // Controller 需要面板、面板需要 Controller 的動作 → 先建空殼再接上
                GameClientController[] ref = new GameClientController[1];
                ChatPanel chat = new ChatPanel(text -> ref[0].say(text));
                if (tile > 0) chat.setPreferredSize(new java.awt.Dimension(220, 0));   // 四分割時聊天室窄一點
                ControlPanel control = new ControlPanel(new ControlPanel.Actions() {
                    public void createRoom()            { ref[0].createRoom(); }
                    public void joinRoom(String code)   { ref[0].joinRoom(code); }
                    public void startGame()             { ref[0].startGame(); }
                    public void leaveRoom()             { ref[0].leaveRoom(); }
                    public void submit(String answer)   { ref[0].submit(answer); }
                    public void switchView(int index)   { ref[0].switchView(index); }
                    public void readyTimer()            { ref[0].readyTimer(); }
                });
                ref[0] = new GameClientController(sc, scene, chat, control);

                JFrame f = new JFrame("消失的五分鐘 - " + name);
                f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
                f.add(scene, BorderLayout.CENTER);
                f.add(chat, BorderLayout.EAST);
                f.add(control, BorderLayout.SOUTH);
                f.pack();
                if (tile >= 1 && tile <= 4) {
                    java.awt.Rectangle b = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
                    int w = b.width / 2, h = b.height / 2;
                    f.setBounds(b.x + (tile - 1) % 2 * w, b.y + (tile - 1) / 2 * h, w, h);
                } else {
                    f.setMinimumSize(f.getSize());
                    f.setExtendedState(JFrame.MAXIMIZED_BOTH);     // 啟動即最大化，場景等比放大
                    f.setLocationByPlatform(true);
                }
                f.setVisible(true);
                bindFullScreen(f);

                ref[0].connect(host, port, name.strip());
            } catch (Exception e) {
                JOptionPane.showMessageDialog(null, "啟動失敗：" + e.getMessage());
                e.printStackTrace();
                System.exit(1);
            }
        });
    }
}
