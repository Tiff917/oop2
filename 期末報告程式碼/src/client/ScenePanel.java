package client;

import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JPanel;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * 960x540 場景畫布：底圖 → 謎題疊加（依 Server 給的隨機數量）→ 氛圍（霧／黑霧／白霜）→ 倒數 → 字幕。
 * 只負責「畫」與「點擊推進字幕」，不碰網路；狀態由 GameClientController 設定。
 */
public class ScenePanel extends JPanel {
    public static final int W = 960, H = 540;
    private static final Font SUB_FONT = new Font(Font.DIALOG, Font.PLAIN, 22);
    private static final Font NAME_FONT = new Font(Font.DIALOG, Font.BOLD, 22);

    private final Scenario sc;

    // ---- 幕次 ----
    private String bgKey = "title";
    private String overlay;
    private boolean fogThick;

    // ---- 字幕 ----
    private String dialogId;
    private List<JsonObject> lines;
    private int lineIdx;
    private boolean waitingOthers;
    private Consumer<String> onDialogDone = id -> { };

    // ---- 謎題 ----
    private String puzzleId;
    private final List<JsonObject> views = new ArrayList<>();
    private int viewIdx;
    private int remainSec, limitSec;
    private boolean discussing;           // 不計時討論階段：不倒數、不加黑霧/白霜

    // ---- 結局 ----
    private String endImage, endOverlay, endText, endNote;
    private boolean endFail;

    public ScenePanel(Scenario sc) {
        this.sc = sc;
        setPreferredSize(new Dimension(W, H));
        setBackground(Color.BLACK);
        addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { nextLine(); }
        });
    }

    // ================= 狀態設定（Controller 呼叫） =================

    public void setOnDialogDone(Consumer<String> cb) { onDialogDone = cb; }

    public void setAct(String imageKey, String overlay) {
        this.bgKey = imageKey;
        this.overlay = overlay;
        this.fogThick = false;
        closePuzzle();
    }

    public void playDialog(String id) {
        dialogId = id;
        lines = sc.dialog(id);
        lineIdx = 0;
        waitingOthers = false;
        applyEffect();
        if (lines.isEmpty()) finishDialog();
        repaint();
    }

    public void openPuzzle(String id, JsonArray viewArray, int limit) {
        puzzleId = id;
        views.clear();
        for (JsonElement e : viewArray) views.add(e.getAsJsonObject());
        viewIdx = 0;
        limitSec = remainSec = limit;
        discussing = true;
        lines = null;
        repaint();
    }

    public void startTimer(int limit) {
        discussing = false;
        limitSec = remainSec = limit;
        repaint();
    }

    public void closePuzzle() {
        puzzleId = null;
        views.clear();
        repaint();
    }

    public void setRemain(int sec)   { remainSec = sec; repaint(); }
    public void setViewIndex(int i)  { viewIdx = i; repaint(); }
    public List<JsonObject> views()  { return views; }

    public void showEnding(String image, String overlay, String text, boolean fail) {
        endImage = image; endOverlay = overlay; endText = text; endFail = fail; endNote = null;
        lines = null;
        puzzleId = null;
        repaint();
    }

    /** 結局畫面下方的小字，例如「10 秒後返回主畫面」。 */
    public void setEndNote(String note) { endNote = note; repaint(); }

    /** 回到標題畫面（失敗結局倒數結束後）。 */
    public void resetToTitle() {
        endText = null; endNote = null;
        lines = null;
        setAct("title", null);
    }

    // ================= 字幕推進 =================

    private void nextLine() {
        if (lines == null || waitingOthers) return;
        lineIdx++;
        if (lineIdx >= lines.size()) finishDialog();
        else applyEffect();
        repaint();
    }

    private void finishDialog() {
        lineIdx = Math.max(0, lines.size() - 1);
        waitingOthers = true;
        onDialogDone.accept(dialogId);
    }

    private void applyEffect() {
        if (lines.isEmpty()) return;
        JsonObject l = lines.get(lineIdx);
        if (l.has("effect") && "FOG_THICK".equals(l.get("effect").getAsString())) fogThick = true;
    }

    // ================= 繪製 =================

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0.create();
        // 全螢幕：以 960x540 為邏輯座標，等比縮放置中（上下或左右留黑邊）
        double k = Math.min(getWidth() / (double) W, getHeight() / (double) H);
        if (k > 0) {
            g.translate((getWidth() - W * k) / 2, (getHeight() - H * k) / 2);
            g.scale(k, k);
            g.clipRect(0, 0, W, H);
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        if (endText != null) { paintEnding(g); g.dispose(); return; }

        JsonObject view = puzzleId == null || views.isEmpty() ? null : views.get(Math.min(viewIdx, views.size() - 1));
        drawBg(g, background(view));
        String label = puzzleId != null ? paintPuzzle(g, view) : null;
        paintAtmosphere(g);
        if (label != null) caption(g, label);
        if (puzzleId != null) paintTimer(g);
        if (lines != null && !lines.isEmpty()) paintSubtitle(g);
        g.dispose();
    }

    private String background(JsonObject view) {
        if (view == null || !view.has("mirror")) return bgKey;
        return switch (view.get("mirror").getAsString()) {
            case "LEFT" -> "mirror_left";
            case "REAR" -> "mirror_rear";
            default -> "mirror_right";
        };
    }

    /** 畫謎題疊加物，回傳左上角標籤文字（最後才畫，避免被黑霧/白霜蓋住）。 */
    private String paintPuzzle(Graphics2D g, JsonObject view) {
        if ("p_forest".equals(puzzleId)) {
            drawSprite(g, sc.sprite("stele"), sc.rect("forest", "stele"));
            if (view == null) return "你是彙整者：在聊天室收集三個路口的情報";
            drawSprite(g, sc.sprite(view.get("item").getAsString()), sc.rect("forest", "treeItem"));
            drawRow(g, sc.sprite("candle"), sc.rect("forest", "candles"), view.get("candles").getAsInt());
            drawRow(g, sc.sprite("joss_paper"), sc.rect("forest", "papers"), view.get("papers").getAsInt());
            return view.get("roadName").getAsString();
        }
        if (view == null) return "你是解題者：在聊天室收集三面鏡子的情報";
        switch (view.get("mirror").getAsString()) {
            case "LEFT" -> {
                drawRow(g, sc.sprite("ghost"), sc.rect("mirror_left", "ghosts"), view.get("ghosts").getAsInt());
                return "左後照鏡";
            }
            case "REAR" -> {
                JsonObject hand = view.getAsJsonObject("handprints");
                drawRow(g, sc.sprite("handprint"), sc.rect("mirror_rear", "windows", "passenger"), hand.get("passenger").getAsInt());
                drawRow(g, sc.sprite("handprint"), sc.rect("mirror_rear", "windows", "rearLeft"), hand.get("rearLeft").getAsInt());
                drawRow(g, sc.sprite("handprint"), sc.rect("mirror_rear", "windows", "blocked"), hand.get("blocked").getAsInt());
                Composite old = g.getComposite();             // 黑影半透明蓋在「被遮擋車窗」的手印上：看得出被擋住，但仍數得到
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.72f));
                drawSprite(g, sc.sprite("shadow_rear"), sc.rect("mirror_rear", "shadowRear"));
                g.setComposite(old);
                return "車內後視鏡";
            }
            default -> {
                Rectangle r = sc.rect("mirror_right", "anomalies");
                JsonArray a = view.getAsJsonArray("anomalies");
                int cell = r.width / Math.max(2, a.size());   // 至少分 2 格：只有 1 個時維持原大小與位置，不蓋住路面血跡
                for (int i = 0; i < a.size(); i++)
                    drawSprite(g, sc.sprite(a.get(i).getAsString()), new Rectangle(r.x + i * cell, r.y, cell, r.height));
                return "右後照鏡";
            }
        }
    }

    /** 霧（第二幕）、黑霧（森林倒數）、白霜（鏡像倒數），強度隨剩餘時間增加。 */
    private void paintAtmosphere(Graphics2D g) {
        float p = puzzleId == null || discussing || limitSec == 0 ? 0f : 1f - (float) remainSec / limitSec;
        if ("FOG".equals(overlay)) {
            g.setColor(new Color(220, 220, 225, fogThick ? 170 : 90));
            g.fillRect(0, 0, W, H);
        } else if ("BLACK_MIST".equals(overlay) && puzzleId != null && !discussing) {
            int t = (int) (p * 150) + (remainSec <= 10 ? 40 : 0);   // 最後 10 秒加速內縮
            g.setColor(new Color(0, 0, 0, 215));
            g.fillRect(0, 0, W, t / 2);
            g.fillRect(0, H - t / 2, W, t / 2);
            g.fillRect(0, 0, t, H);
            g.fillRect(W - t, 0, t, H);
        } else if ("FROST".equals(overlay) && puzzleId != null && !discussing) {
            g.setColor(new Color(235, 245, 255, (int) (15 + 60 * p)));
            g.fillRect(0, 0, W, H);
            float radius = 120 + 430 * p;                     // 白霜從四角往內長，中央保持可讀
            for (int[] c : new int[][]{{0, 0}, {W, 0}, {0, H}, {W, H}}) {
                g.setPaint(new RadialGradientPaint(c[0], c[1], radius, new float[]{0f, 0.6f, 1f},
                        new Color[]{new Color(245, 250, 255, 240), new Color(225, 240, 255, 160), new Color(225, 240, 255, 0)}));
                g.fillRect(0, 0, W, H);
            }
        }
    }

    private void paintTimer(Graphics2D g) {
        Rectangle r = sc.rect("timer");
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRoundRect(r.x, r.y, r.width, r.height, 10, 10);
        g.setColor(remainSec <= 10 ? Color.RED : new Color(255, 70, 70));
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 34));
        String s = discussing ? "討論中" : String.format("%02d:%02d", remainSec / 60, remainSec % 60);
        if (discussing) { g.setFont(new Font(Font.DIALOG, Font.BOLD, 24)); g.setColor(new Color(255, 214, 90)); }
        FontMetrics fm = g.getFontMetrics();
        g.drawString(s, r.x + (r.width - fm.stringWidth(s)) / 2, r.y + (r.height + fm.getAscent()) / 2 - 4);
    }

    private void paintSubtitle(Graphics2D g) {
        JsonObject l = lines.get(Math.min(lineIdx, lines.size() - 1));
        g.setColor(new Color(0, 0, 0, 185));
        g.fillRect(0, H - 120, W, 120);
        g.setFont(NAME_FONT);
        g.setColor(new Color(255, 214, 90));
        g.drawString(l.get("speaker").getAsString(), 30, H - 88);
        g.setFont(SUB_FONT);
        g.setColor(Color.WHITE);
        drawWrapped(g, l.get("text").getAsString(), 30, H - 58, W - 60, 28);
        g.setFont(new Font(Font.DIALOG, Font.PLAIN, 15));
        g.setColor(Color.LIGHT_GRAY);
        String hint = waitingOthers ? "等待其他玩家…" : "點擊畫面繼續 ▶  (" + (lineIdx + 1) + "/" + lines.size() + ")";
        g.drawString(hint, W - 30 - g.getFontMetrics().stringWidth(hint), H - 12);
    }

    private void paintEnding(Graphics2D g) {
        drawBg(g, endImage);
        g.setColor(new Color(0, 0, 0, 120));
        g.fillRect(0, 0, W, H);
        g.setFont(new Font(Font.DIALOG, Font.BOLD, 30));
        g.setColor(endFail ? new Color(230, 60, 60) : Color.WHITE);
        drawWrapped(g, endText, 80, H / 2 - 20, W - 160, 44);
        if (endNote != null) {
            g.setFont(new Font(Font.DIALOG, Font.PLAIN, 20));
            g.setColor(Color.LIGHT_GRAY);
            g.drawString(endNote, (W - g.getFontMetrics().stringWidth(endNote)) / 2, H - 40);
        }
    }

    // ================= 小工具 =================

    private void drawBg(Graphics2D g, String key) {
        BufferedImage img = sc.image(key);
        if (img != null) { g.drawImage(img, 0, 0, W, H, null); return; }
        g.setColor(Color.DARK_GRAY);
        g.fillRect(0, 0, W, H);
        g.setColor(Color.WHITE);
        g.drawString("缺少圖片：" + key, 20, 30);
    }

    /** 等比縮放置中畫進 r。 */
    private static void drawSprite(Graphics2D g, BufferedImage img, Rectangle r) {
        if (img == null) { g.setColor(Color.MAGENTA); g.drawRect(r.x, r.y, r.width, r.height); return; }
        double s = Math.min((double) r.width / img.getWidth(), (double) r.height / img.getHeight());
        int w = (int) (img.getWidth() * s), h = (int) (img.getHeight() * s);
        g.drawImage(img, r.x + (r.width - w) / 2, r.y + (r.height - h) / 2, w, h, null);
    }

    /** 在 r 內排 n 個，彼此不重疊；太擠時改排 2～3 列或縮小，挑最大的排法，確保玩家數得清楚。 */
    private static void drawRow(Graphics2D g, BufferedImage img, Rectangle r, int n) {
        if (n <= 0) return;
        if (img == null) { g.setColor(Color.MAGENTA); g.drawString("x" + n, r.x, r.y + 15); return; }
        int gap = 6, bestRows = 1, bestW = 0, bestH = 0;
        for (int rows = 1; rows <= Math.min(3, n); rows++) {
            int perRow = (n + rows - 1) / rows;
            int h = (r.height - gap * (rows - 1)) / rows, w = img.getWidth() * h / img.getHeight();
            int maxW = (r.width - gap * (perRow - 1)) / perRow;
            if (w > maxW) { w = maxW; h = img.getHeight() * w / img.getWidth(); }
            if (w > bestW) { bestW = w; bestH = h; bestRows = rows; }
        }
        int perRow = (n + bestRows - 1) / bestRows;
        for (int i = 0; i < n; i++) {
            int row = i / perRow, inRow = Math.min(perRow, n - row * perRow), col = i % perRow;
            int startX = r.x + (r.width - (bestW * inRow + gap * (inRow - 1))) / 2;
            int y = r.y + r.height - (bestRows - row) * bestH - (bestRows - row - 1) * gap;
            g.drawImage(img, startX + col * (bestW + gap), y, bestW, bestH, null);
        }
    }

    private static void caption(Graphics2D g, String text) {
        g.setFont(new Font(Font.DIALOG, Font.BOLD, 20));
        int w = g.getFontMetrics().stringWidth(text) + 24;
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRoundRect(15, 15, w, 36, 10, 10);
        g.setColor(Color.WHITE);
        g.drawString(text, 27, 40);
    }

    private static void drawWrapped(Graphics2D g, String text, int x, int y, int maxW, int lineH) {
        FontMetrics fm = g.getFontMetrics();
        StringBuilder line = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c == '\n' || fm.stringWidth(line.toString() + c) > maxW) {
                g.drawString(line.toString(), x, y);
                y += lineH;
                line.setLength(0);
                if (c == '\n') continue;
            }
            line.append(c);
        }
        g.drawString(line.toString(), x, y);
    }
}
