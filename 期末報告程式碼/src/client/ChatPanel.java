package client;

import java.awt.*;
import java.util.function.Consumer;
import javax.swing.*;

/** 右側聊天室：訊息紀錄 + 輸入框（Enter 送出）。系統訊息也顯示在這裡。 */
public class ChatPanel extends JPanel {
    private final JTextArea log = new JTextArea();
    private final JTextField input = new JTextField();

    public ChatPanel(Consumer<String> onSay) {
        super(new BorderLayout(0, 4));
        setPreferredSize(new Dimension(300, 0));
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        log.setEditable(false);
        log.setLineWrap(true);
        log.setFont(new Font(Font.DIALOG, Font.PLAIN, 14));
        add(new JLabel("聊天室"), BorderLayout.NORTH);
        add(new JScrollPane(log), BorderLayout.CENTER);
        add(input, BorderLayout.SOUTH);
        input.addActionListener(e -> {
            String text = input.getText().strip();
            if (!text.isEmpty()) onSay.accept(text);
            input.setText("");
        });
    }

    public void append(String line) {
        log.append(line + "\n");
        log.setCaretPosition(log.getDocument().getLength());
    }
}
