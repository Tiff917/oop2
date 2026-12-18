package server;

import java.nio.file.Path;
import java.util.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** 固定題目：答案＝W／639，且「從畫面數值重算」也得到同一答案；改壞 fixed 會在啟動時報錯。 */
public class FixedAnswerTest {

    public static void main(String[] args) throws Exception {
        GameConfig cfg = GameConfig.load(Path.of("config"));
        check("W".equals(cfg.fixedAnswer("p_forest")), "森林固定答案 = W（西方路口）");
        check("539".equals(cfg.fixedAnswer("p_mirror")), "鏡像固定答案 = 539");

        JsonArray puzzles = JsonParser.parseString(java.nio.file.Files.readString(Path.of("config/puzzles.json"))).getAsJsonArray();
        JsonObject forest = puzzles.get(0).getAsJsonObject(), mirror = puzzles.get(1).getAsJsonObject();

        // 森林：用畫面（各角色 view）重算
        PuzzleGenerator.Generated f = new ForestPathGenerator().fixed(forest.getAsJsonObject("params"), forest.getAsJsonObject("fixed"));
        List<String> banned = new ArrayList<>();
        for (JsonElement e : f.publicData().getAsJsonArray("banned")) banned.add(e.getAsString());
        List<String> safe = new ArrayList<>();
        Map<String, String> who = new HashMap<>();
        f.roleViews().forEach((role, v) -> {
            who.put(v.get("road").getAsString(), role);
            if (ForestPathGenerator.isSafe(v.get("candles").getAsInt(), v.get("papers").getAsInt(), v.get("item").getAsString(), banned))
                safe.add(v.get("road").getAsString());
        });
        check(safe.equals(List.of("W")), "森林畫面重算只有 W 是生路");
        check("aan".equals(who.get("W")) && "aguan".equals(who.get("E")) && "ayang".equals(who.get("N")), "路口對應角色：東=阿館、西=阿安、北=阿洋");
        f.roleViews().forEach((r, v) -> System.out.println("   " + r + " → " + v));

        // 鏡像：用畫面重算
        PuzzleGenerator.Generated m = new MirrorCodeGenerator().fixed(mirror.getAsJsonObject("params"), mirror.getAsJsonObject("fixed"));
        JsonObject left = m.roleViews().get("aguan"), rear = m.roleViews().get("abei"), right = m.roleViews().get("ayang");
        JsonObject h = rear.getAsJsonObject("handprints");
        int x = left.get("ghosts").getAsInt(), c = h.get("passenger").getAsInt(), d = h.get("rearLeft").getAsInt(), e = h.get("blocked").getAsInt();
        String code = "" + (left.get("wavers").getAsInt() + x) + (c + d) + (x + rear.get("extraShadow").getAsInt() + c + d + e + right.getAsJsonArray("anomalies").size() + right.get("groundStain").getAsInt());
        check("539".equals(code) && m.check(" 539 "), "鏡像畫面重算 = 539");
        m.roleViews().forEach((r, v) -> System.out.println("   " + r + " → " + v));

        // 改壞 fixed → 報錯
        JsonObject bad = forest.getAsJsonObject("fixed").deepCopy();
        bad.getAsJsonObject("roads").getAsJsonObject("N").addProperty("papers", 7);   // 4/7 也變生路 → 兩條
        check(throwsOn(() -> new ForestPathGenerator().fixed(forest.getAsJsonObject("params"), bad)), "森林固定題不是恰好 1 條生路 → 報錯");
        JsonObject bad2 = mirror.getAsJsonObject("fixed").deepCopy();
        bad2.addProperty("E", 3);   // 第三碼 11
        check(throwsOn(() -> new MirrorCodeGenerator().fixed(mirror.getAsJsonObject("params"), bad2)), "鏡像固定題某碼 > 9 → 報錯");
        System.out.println("\nFixedAnswerTest ALL PASS");
    }

    static boolean throwsOn(Runnable r) {
        try { r.run(); return false; } catch (IllegalStateException e) { return true; }
    }

    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS " + name);
    }
}
