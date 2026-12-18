package server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** 讀入 scenario.json + puzzles.json 的唯讀設定；載入時檢查 id 參照，設定打錯字會在啟動時就報錯。 */
final class GameConfig {
    private final JsonObject scenario;
    private final Map<String, JsonObject> acts = new LinkedHashMap<>();
    private final Map<String, JsonObject> puzzles = new HashMap<>();

    private GameConfig(JsonObject scenario, JsonArray puzzleArray) {
        this.scenario = scenario;
        for (JsonElement e : scenario.getAsJsonArray("acts")) acts.put(id(e), e.getAsJsonObject());
        for (JsonElement e : puzzleArray) puzzles.put(id(e), e.getAsJsonObject());
        for (JsonObject a : acts.values()) {
            String pid = str(a, "puzzleId"), next = str(a, "next");
            if (pid != null && !puzzles.containsKey(pid)) throw new IllegalStateException("找不到謎題 " + pid);
            if (!"END".equals(next) && !acts.containsKey(next)) throw new IllegalStateException("找不到幕 " + next);
        }
        for (JsonObject p : puzzles.values()) {                // 固定題目啟動時先驗算一次，不合規則直接報錯
            if (!p.has("fixed")) continue;
            Room.GENERATORS.get(str(p, "generator")).fixed(p.getAsJsonObject("params"), p.getAsJsonObject("fixed"));
        }
    }

    static GameConfig load(Path dir) throws IOException {
        JsonObject s = JsonParser.parseString(Files.readString(dir.resolve("scenario.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray p = JsonParser.parseString(Files.readString(dir.resolve("puzzles.json"), StandardCharsets.UTF_8)).getAsJsonArray();
        return new GameConfig(s, p);
    }

    /** 固定題目的答案（沒有 fixed 回傳 null）。答案卷與測試用。 */
    String fixedAnswer(String puzzleId) {
        JsonObject p = puzzles.get(puzzleId);
        if (!p.has("fixed")) return null;
        return Room.GENERATORS.get(str(p, "generator")).fixed(p.getAsJsonObject("params"), p.getAsJsonObject("fixed")).answer();
    }

    String scenarioId()            { return scenario.get("id").getAsString(); }
    JsonObject firstAct()          { return acts.values().iterator().next(); }
    JsonObject act(String id)      { return acts.get(id); }
    JsonObject puzzle(String id)   { return puzzles.get(id); }
    String image(String key)       { return key == null ? null : scenario.getAsJsonObject("images").get(key).getAsString(); }

    JsonObject ending(String when) {
        for (JsonElement e : scenario.getAsJsonArray("endings"))
            if (when.equals(str(e.getAsJsonObject(), "when"))) return e.getAsJsonObject();
        throw new IllegalStateException("找不到結局 " + when);
    }

    /** n 位玩家時每人分到的角色（依加入順序）；4 人一人一角，2~3 人依 roleMerge。 */
    List<List<String>> roleSplit(int n) {
        List<List<String>> result = new ArrayList<>();
        JsonObject merge = scenario.getAsJsonObject("roleMerge");
        if (merge.has(String.valueOf(n))) {
            for (JsonElement group : merge.getAsJsonArray(String.valueOf(n))) {
                List<String> roles = new ArrayList<>();
                for (JsonElement r : group.getAsJsonArray()) roles.add(r.getAsString());
                result.add(roles);
            }
        } else {
            for (JsonElement r : scenario.getAsJsonArray("roles")) result.add(List.of(id(r)));
        }
        return result;
    }

    static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : null;
    }

    private static String id(JsonElement e) { return e.getAsJsonObject().get("id").getAsString(); }
}
