package server;

import java.util.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * 車前驅鬼：三面鏡隨機變數 → 三位數密碼。
 * 第一碼 = 揮手人數 + X；第二碼 = C + D；第三碼 = X + 多出的黑影 + C + D + E + F + 路面血跡。任一碼 > 9 就重抽。
 */
final class MirrorCodeGenerator implements PuzzleGenerator {

    @Override
    public Generated generate(JsonObject params, Random r) {
        int wavers = params.get("wavers").getAsInt();
        int extra = params.get("extraShadow").getAsInt() + stain(params);   // 背景圖固定異常一併計入上限
        int x, c, d, e, f;
        do {
            x = PuzzleGenerator.randIn(params, "X", r);
            c = PuzzleGenerator.randIn(params, "C", r);
            d = PuzzleGenerator.randIn(params, "D", r);
            e = PuzzleGenerator.randIn(params, "E", r);
            f = PuzzleGenerator.randIn(params, "F", r);
        } while (wavers + x > 9 || c + d > 9 || x + extra + c + d + e + f > 9);

        JsonArray pool = params.getAsJsonArray("anomalyPool");
        List<String> anomalies = new ArrayList<>();
        for (int i = 0; i < f; i++) anomalies.add(pool.get(r.nextInt(pool.size())).getAsString());
        return build(params, x, c, d, e, anomalies);
    }

    @Override
    public Generated fixed(JsonObject params, JsonObject fx) {
        List<String> anomalies = new ArrayList<>();
        for (JsonElement a : fx.getAsJsonArray("F")) anomalies.add(a.getAsString());
        return build(params, fx.get("X").getAsInt(), fx.get("C").getAsInt(), fx.get("D").getAsInt(), fx.get("E").getAsInt(), anomalies);
    }

    private static int stain(JsonObject params) {
        return params.has("groundStain") ? params.get("groundStain").getAsInt() : 0;
    }

    /** 由數值組出三面鏡畫面，並「從同一組數值」算出密碼；任一碼 > 9 就報錯。 */
    private static Generated build(JsonObject params, int x, int c, int d, int e, List<String> anomalies) {
        int wavers = params.get("wavers").getAsInt();
        int extra = params.get("extraShadow").getAsInt();
        int stain = stain(params);                               // 右鏡背景圖本來就有的路面紅色血跡（固定 1）
        int d1 = wavers + x, d2 = c + d, d3 = x + extra + c + d + e + anomalies.size() + stain;
        if (d1 > 9 || d2 > 9 || d3 > 9) throw new IllegalStateException("鏡像密碼每碼須 0~9，目前 " + d1 + "/" + d2 + "/" + d3);

        JsonObject left = new JsonObject();
        left.addProperty("mirror", "LEFT");
        left.addProperty("wavers", wavers);
        left.addProperty("ghosts", x);

        JsonObject hand = new JsonObject();
        hand.addProperty("passenger", c);   // 副駕窗（未遮擋）
        hand.addProperty("rearLeft", d);    // 左後座窗（未遮擋）
        hand.addProperty("blocked", e);     // 駕駛座＋右後座窗（被黑影遮擋）
        JsonObject rear = new JsonObject();
        rear.addProperty("mirror", "REAR");
        rear.addProperty("extraShadow", extra);
        rear.add("handprints", hand);

        JsonObject right = new JsonObject();
        right.addProperty("mirror", "RIGHT");
        JsonArray an = new JsonArray();
        anomalies.forEach(an::add);
        right.add("anomalies", an);
        right.addProperty("groundStain", stain);

        JsonObject roleOf = params.getAsJsonObject("views");    // LEFT/REAR/RIGHT → 角色
        Map<String, JsonObject> views = new LinkedHashMap<>();
        views.put(roleOf.get("LEFT").getAsString(), left);
        views.put(roleOf.get("REAR").getAsString(), rear);
        views.put(roleOf.get("RIGHT").getAsString(), right);

        JsonObject pub = new JsonObject();
        pub.addProperty("digits", 3);
        return new Generated(pub, views, "" + d1 + d2 + d3);
    }
}
