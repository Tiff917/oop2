package server;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 依設定檔估算遊玩時長。用法：java server.PlaytimeEstimate [每句秒數=4] [解謎用掉時限的比例=0.7] [每題討論秒數=120]
 * 對白時間 = 句數 × 每句秒數 × 1.2（等最慢的人）；解謎時間 = 不計時討論 + 時限 × 比例。
 */
public class PlaytimeEstimate {
    public static void main(String[] args) throws Exception {
        double secPerLine = args.length > 0 ? Double.parseDouble(args[0]) : 4;
        double puzzleRatio = args.length > 1 ? Double.parseDouble(args[1]) : 0.7;
        double discussSec = args.length > 2 ? Double.parseDouble(args[2]) : 120;
        JsonObject s = read("config/scenario.json").getAsJsonObject();
        JsonArray puzzles = read("config/puzzles.json").getAsJsonArray();
        final double LOBBY = 60, WAIT = 1.2;

        double total = LOBBY;
        System.out.printf("%-6s %-16s %6s %8s%n", "幕", "內容", "句數", "秒");
        System.out.printf("%-6s %-16s %6s %8.0f%n", "-", "登入／建房／等人", "-", LOBBY);
        for (JsonElement a : s.getAsJsonArray("acts")) {
            JsonObject act = a.getAsJsonObject();
            for (String key : new String[]{"introDialog", "puzzleId", "outroDialog"}) {
                if (!act.has(key) || act.get(key).isJsonNull()) continue;
                String id = act.get(key).getAsString();
                double sec;
                String lines = "-";
                if (key.equals("puzzleId")) {
                    total += discussSec;
                    System.out.printf("%-6s %-16s %6s %8.0f%n", act.get("id").getAsString(), id + " 討論", "-", discussSec);
                    sec = limit(puzzles, id) * puzzleRatio;
                    id = id + " 倒數";
                } else {
                    int n = lineCount(s, id);
                    lines = String.valueOf(n);
                    sec = n * secPerLine * WAIT;
                }
                total += sec;
                System.out.printf("%-6s %-16s %6s %8.0f%n", act.get("id").getAsString(), id, lines, sec);
            }
        }
        System.out.printf("%n預估總時長：約 %.1f 分鐘（每句 %.0f 秒、每題討論 %.0f 秒、倒數用掉時限 %.0f%%）%n",
                total / 60, secPerLine, discussSec, puzzleRatio * 100);
        System.out.printf("最長（解謎都撐到時限）：約 %.1f 分鐘%n", (total + sumLimits(puzzles) * (1 - puzzleRatio)) / 60);
    }

    static JsonElement read(String p) throws Exception {
        return JsonParser.parseString(Files.readString(Path.of(p), StandardCharsets.UTF_8));
    }

    static int lineCount(JsonObject s, String dialogId) {
        for (JsonElement d : s.getAsJsonArray("dialogs"))
            if (d.getAsJsonObject().get("id").getAsString().equals(dialogId)) return d.getAsJsonObject().getAsJsonArray("lines").size();
        return 0;
    }

    static int limit(JsonArray puzzles, String id) {
        for (JsonElement p : puzzles)
            if (p.getAsJsonObject().get("id").getAsString().equals(id)) return p.getAsJsonObject().get("timeLimitSec").getAsInt();
        return 0;
    }

    static int sumLimits(JsonArray puzzles) {
        int t = 0;
        for (JsonElement p : puzzles) t += p.getAsJsonObject().get("timeLimitSec").getAsInt();
        return t;
    }
}
