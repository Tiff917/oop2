package server;

import java.nio.file.Path;
import java.util.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** 兩個謎題生成器各跑 5000 局，用「獨立重算」驗證答案正確且唯一。 */
public class GeneratorTest {
    static final int ROUNDS = 5000;

    public static void main(String[] args) throws Exception {
        GameConfig cfg = GameConfig.load(Path.of("config"));
        testForest(cfg.puzzle("p_forest").getAsJsonObject("params"));
        testMirror(cfg.puzzle("p_mirror").getAsJsonObject("params"));
        System.out.println("ALL PASS");
    }

    static void testForest(JsonObject params) {
        ForestPathGenerator g = new ForestPathGenerator();
        Map<String, Integer> answerCount = new TreeMap<>();
        for (int seed = 0; seed < ROUNDS; seed++) {
            PuzzleGenerator.Generated r = g.generate(params, new Random(seed));
            List<String> banned = new ArrayList<>();
            for (JsonElement e : r.publicData().getAsJsonArray("banned")) banned.add(e.getAsString());

            List<String> safeRoads = new ArrayList<>();
            for (JsonObject v : r.roleViews().values()) {
                if (ForestPathGenerator.isSafe(v.get("candles").getAsInt(), v.get("papers").getAsInt(),
                        v.get("item").getAsString(), banned)) {
                    safeRoads.add(v.get("road").getAsString());
                }
            }
            check(r.roleViews().size() == 3, "森林：三個路口各有一位玩家", seed);
            check(safeRoads.size() == 1, "森林：恰好 1 條生路", seed);
            check(safeRoads.get(0).equals(r.answer()), "森林：答案 = 唯一生路", seed);
            check(r.check(r.answer().toLowerCase() + " "), "森林：答案忽略大小寫與空白", seed);
            check(!r.check("S"), "森林：錯誤方向判錯", seed);
            answerCount.merge(r.answer(), 1, Integer::sum);
        }
        check(answerCount.size() == 3, "森林：東西北都會成為生路 " + answerCount, -1);
        System.out.println("PASS 森林 " + ROUNDS + " 局，生路分布 " + answerCount);
    }

    static void testMirror(JsonObject params) {
        MirrorCodeGenerator g = new MirrorCodeGenerator();
        Set<String> distinct = new HashSet<>();
        for (int seed = 0; seed < ROUNDS; seed++) {
            PuzzleGenerator.Generated r = g.generate(params, new Random(seed));
            JsonObject left = find(r, "LEFT"), rear = find(r, "REAR"), right = find(r, "RIGHT");
            JsonObject hand = rear.getAsJsonObject("handprints");
            int x = left.get("ghosts").getAsInt();
            int c = hand.get("passenger").getAsInt(), d = hand.get("rearLeft").getAsInt(), e = hand.get("blocked").getAsInt();
            JsonArray anomalies = right.getAsJsonArray("anomalies");
            int d1 = left.get("wavers").getAsInt() + x;
            int d2 = c + d;
            int d3 = x + rear.get("extraShadow").getAsInt() + c + d + e + anomalies.size() + right.get("groundStain").getAsInt();
            check(d1 <= 9 && d2 <= 9 && d3 <= 9, "鏡像：每碼 0~9", seed);
            check(r.answer().equals("" + d1 + d2 + d3), "鏡像：答案 = 由畫面數量重算的密碼", seed);
            check(r.check(d1 + " " + d2 + " " + d3), "鏡像：含空白也可判對", seed);
            for (JsonElement a : anomalies)
                check(List.of("血腳印", "散落冥紙").contains(a.getAsString()), "鏡像：異常物只用 2 種素材（已移除鬼頭）", seed);
            distinct.add(r.answer());
        }
        check(distinct.size() >= 10, "鏡像：密碼有足夠變化", -1);
        System.out.println("PASS 鏡像 " + ROUNDS + " 局，出現 " + distinct.size() + " 種不同密碼");
    }

    static JsonObject find(PuzzleGenerator.Generated r, String mirror) {
        for (JsonObject v : r.roleViews().values()) if (v.get("mirror").getAsString().equals(mirror)) return v;
        throw new AssertionError("找不到鏡子 " + mirror);
    }

    static void check(boolean ok, String name, int seed) {
        if (!ok) throw new AssertionError("FAIL: " + name + (seed >= 0 ? "（seed=" + seed + "）" : ""));
    }
}
