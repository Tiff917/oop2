package client;

import java.awt.*;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * 下方操作區（CardLayout）：大廳（建房／加房／開始）、謎題（題目＋作答）、遊戲中（空白）。
 * 只回報使用者動作，實際送訊息交給 Controller。
 */
public class ControlPanel extends JPanel {
    public interface Actions {
        void createRoom();
        void joinRoom(String code);
        void startGame();
        void leaveRoom();
        void submit(String answer);
        void readyTimer();
        void switchView(int index);
    }

    private final CardLayout cards = new CardLayout();
    private final Actions actions;

    // 大廳
    private final JLabel roomInfo = new JLabel("尚未加入房間");
    private final JButton startBtn = new JButton("開始遊戲");

    // 謎題
    private final JLabel warning = new JLabel();
    private final JTextArea rules = new JTextArea(3, 60);
    private final JPanel answerRow = new JPanel(new FlowLayout(FlowLayout.LEFT));
    private final JLabel result = new JLabel(" ");
    private final JButton readyBtn = new JButton("準備好了，開始倒數");
    private final java.util.List<JComponent> answerInputs = new java.util.ArrayList<>();

    public ControlPanel(Actions actions) {
        this.actions = actions;
        setLayout(cards);
        setPreferredSize(new Dimension(ScenePanel.W, 170));
        add(buildLobby(), "lobby");
        add(buildPuzzle(), "puzzle");
        add(new JPanel(), "empty");
        cards.show(this, "lobby");
    }

    private JPanel buildLobby() {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 20));
        JTextField code = new JTextField(6);
        JButton create = new JButton("建立房間"), join = new JButton("加入房間"), leave = new JButton("離開房間");
        leave.addActionListener(e -> actions.leaveRoom());
        create.addActionListener(e -> actions.createRoom());
        join.addActionListener(e -> actions.joinRoom(code.getText().strip()));
        startBtn.addActionListener(e -> actions.startGame());
        startBtn.setEnabled(false);
        p.add(create);
        p.add(new JLabel("房號："));
        p.add(code);
        p.add(join);
        p.add(startBtn);
        p.add(leave);
        p.add(roomInfo);
        return p;
    }

    private JPanel buildPuzzle() {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        warning.setForeground(new Color(200, 30, 30));
        warning.setFont(new Font(Font.DIALOG, Font.BOLD, 14));
        rules.setEditable(false);
        rules.setLineWrap(true);
        rules.setFont(new Font(Font.DIALOG, Font.PLAIN, 13));
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(answerRow, BorderLayout.CENTER);
        bottom.add(result, BorderLayout.SOUTH);
        readyBtn.addActionListener(e -> { readyBtn.setEnabled(false); readyBtn.setText("等待其他人…"); actions.readyTimer(); });
        p.add(warning, BorderLayout.NORTH);
        p.add(new JScrollPane(rules), BorderLayout.CENTER);
        p.add(bottom, BorderLayout.SOUTH);
        return p;
    }

    // ================= Controller 呼叫 =================

    public void showRoom(String text, boolean canStart) {
        roomInfo.setText(text);
        startBtn.setEnabled(canStart);
    }

    public void showEmpty() { cards.show(this, "empty"); }
    public void showLobby() { cards.show(this, "lobby"); }

    /** 依 PUZZLE_OPEN 建作答 UI：森林＝方向按鈕；鏡像＝三位數輸入框。全員都可送出。 */
    public void showPuzzle(JsonObject data, List<String> viewLabels) {
        warning.setText(data.get("warning").getAsString());
        StringBuilder sb = new StringBuilder();
        int i = 1;
        for (JsonElement r : data.getAsJsonArray("rules")) sb.append(i++).append(". ").append(r.getAsString()).append('\n');
        rules.setText(sb.toString().strip());
        rules.setCaretPosition(0);
        result.setText("討論階段（不計時）：先在聊天室回報你看到的線索，全員按「開始倒數」後才能作答"
                + (data.get("isSolver").getAsBoolean() ? "。你是主要作答者" : ""));

        answerRow.removeAll();
        answerInputs.clear();
        readyBtn.setEnabled(true);
        readyBtn.setText("準備好了，開始倒數");
        answerRow.add(readyBtn);
        if (viewLabels.size() > 1) {   // 2~3 人時一人兼多個角色，可切換檢視
            JComboBox<String> box = new JComboBox<>(viewLabels.toArray(new String[0]));
            box.addActionListener(e -> actions.switchView(box.getSelectedIndex()));
            answerRow.add(new JLabel("檢視："));
            answerRow.add(box);
        }
        JsonObject pub = data.getAsJsonObject("public");
        if (pub.has("options")) {
            answerRow.add(new JLabel("往哪走："));
            for (JsonElement o : pub.getAsJsonArray("options")) {
                JButton b = new JButton(o.getAsJsonObject().get("label").getAsString());
                String value = o.getAsJsonObject().get("value").getAsString();
                b.addActionListener(e -> actions.submit(value));
                answerRow.add(b);
                answerInputs.add(b);
            }
        } else {
            JTextField code = new JTextField(4);
            code.setFont(new Font(Font.MONOSPACED, Font.BOLD, 20));
            JButton send = new JButton("解除鎖定");
            Runnable submit = () -> {
                String v = code.getText().strip();
                if (v.matches("\\d{3}")) actions.submit(v);
                else result.setText("請輸入三位數字");
            };
            send.addActionListener(e -> submit.run());
            code.addActionListener(e -> submit.run());
            answerRow.add(new JLabel("請輸入三位數："));
            answerRow.add(code);
            answerRow.add(send);
            answerInputs.add(code);
            answerInputs.add(send);
        }
        answerInputs.forEach(c -> c.setEnabled(false));   // 討論階段鎖住作答
        answerRow.revalidate();
        answerRow.repaint();
        cards.show(this, "puzzle");
    }

    public void showResult(String text) { result.setText(text); }

    /** PUZZLE_START：倒數開始，解鎖作答。 */
    public void startAnswering() {
        answerRow.remove(readyBtn);
        answerInputs.forEach(c -> c.setEnabled(true));
        result.setText("倒數開始！任何人都可以送出答案");
        answerRow.revalidate();
        answerRow.repaint();
    }
}
