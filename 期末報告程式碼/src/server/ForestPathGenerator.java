package server;

import java.util.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * 森林尋車：隨機 1 條生路，其餘死路至少違反一條條件（兩條死路被指定違反的條件不同）。
 * 條件：1. 紙錢 > 蠟燭　2. 樹幹物品不在禁止清單　3. 蠟燭 + 紙錢 為奇數
 */
final class ForestPathGenerator implements PuzzleGenerator {

    /** 三條件是否全部成立。 */
    static boolean isSafe(int candles, int papers, String item, Collection<String> banned) {
        return papers > candles && !banned.contains(item) && (candles + papers) % 2 == 1;
    }

    @Override
    public Generated generate(JsonObject params, Random r) {
        List<String> banned = strings(params.getAsJsonArray("banned"));     // 固定：草人、符咒（對齊石碑）
        List<String> allowed = strings(params.getAsJsonArray("allowed"));   // 紅色麻繩
        List<String> all = new ArrayList<>(banned);
        all.addAll(allowed);

        List<String> dirs = new ArrayList<>(params.getAsJsonObject("roads").keySet());
        String safe = dirs.get(r.nextInt(dirs.size()));
        List<Integer> toBreak = new ArrayList<>(List.of(1, 2, 3));   // 每條死路違反不同條件
        Collections.shuffle(toBreak, r);

        Map<String, int[]> counts = new LinkedHashMap<>();
        Map<String, String> items = new LinkedHashMap<>();
        int deadIndex = 0;
        for (String dir : dirs) {
            int broken = dir.equals(safe) ? 0 : toBreak.get(deadIndex++ % 3);
            List<String> pool = broken == 0 ? allowed : broken == 2 ? banned : all;   // 死路物品也隨機，增加變化
            int c, p;
            do {
                c = PuzzleGenerator.randIn(params, "candles", r);
                p = PuzzleGenerator.randIn(params, "papers", r);
            } while (!matches(c, p, broken));
            counts.put(dir, new int[]{c, p});
            items.put(dir, pool.get(r.nextInt(pool.size())));
        }
        return build(params, banned, counts, items);
    }

    @Override
    public Generated fixed(JsonObject params, JsonObject fixed) {
        List<String> banned = strings(params.getAsJsonArray("banned"));
        JsonObject roads = fixed.getAsJsonObject("roads");
        Map<String, int[]> counts = new LinkedHashMap<>();
        Map<String, String> items = new LinkedHashMap<>();
        for (String dir : params.getAsJsonObject("roads").keySet()) {
            JsonObject r = roads.getAsJsonObject(dir);
            if (r == null) throw new IllegalStateException("森林固定題缺少路口 " + dir);
            counts.put(dir, new int[]{r.get("candles").getAsInt(), r.get("papers").getAsInt()});
            items.put(dir, r.get("item").getAsString());
        }
        return build(params, banned, counts, items);
    }

    /** 由各路口數值組出畫面資料，並「從數值算出」唯一生路當答案；不是恰好 1 條就報錯。 */
    private static Generated build(JsonObject params, List<String> banned, Map<String, int[]> counts, Map<String, String> items) {
        JsonObject roads = params.getAsJsonObject("roads");          // 方向 → 角色
        JsonObject roadNames = params.getAsJsonObject("roadNames");
        Map<String, JsonObject> views = new LinkedHashMap<>();
        JsonArray options = new JsonArray();
        List<String> safe = new ArrayList<>();
        for (String dir : counts.keySet()) {
            int c = counts.get(dir)[0], p = counts.get(dir)[1];
            String item = items.get(dir);
            if (isSafe(c, p, item, banned)) safe.add(dir);

            JsonObject v = new JsonObject();
            v.addProperty("road", dir);
            v.addProperty("roadName", roadNames.get(dir).getAsString());
            v.addProperty("candles", c);
            v.addProperty("papers", p);
            v.addProperty("item", item);
            views.put(roads.get(dir).getAsString(), v);

            JsonObject opt = new JsonObject();
            opt.addProperty("value", dir);
            opt.addProperty("label", roadNames.get(dir).getAsString());
            options.add(opt);
        }
        if (safe.size() != 1) throw new IllegalStateException("森林題必須恰好 1 條生路，目前是 " + safe);

        JsonObject pub = new JsonObject();
        JsonArray bannedJson = new JsonArray();
        banned.forEach(bannedJson::add);
        pub.add("banned", bannedJson);
        pub.add("options", options);
        return new Generated(pub, views, safe.get(0));
    }

    private static List<String> strings(JsonArray a) {
        List<String> list = new ArrayList<>();
        for (JsonElement e : a) list.add(e.getAsString());
        return list;
    }

    /** broken = 0：數量條件（1、3）都成立；broken = k：只讓第 k 條不成立（第 2 條由物品決定）。 */
    private static boolean matches(int c, int p, int broken) {
        boolean r1 = p > c, r3 = (c + p) % 2 == 1;
        return switch (broken) {
            case 1 -> !r1 && r3;
            case 3 -> r1 && !r3;
            default -> r1 && r3;   // 0 或 2
        };
    }
}
