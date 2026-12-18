package server;

import java.util.Map;
import java.util.Random;
import com.google.gson.JsonObject;

/**
 * Strategy：每種謎題的「隨機生成＋答案計算」規則。
 * 不用它的痛點：森林與鏡像的生成規則完全不同，塞進 Room 會變成大段 if/else，也無法用固定亂數種子單獨測試。
 */
interface PuzzleGenerator {

    Generated generate(JsonObject params, Random random);

    /**
     * 固定題目（demo 用）：畫面數值寫在 puzzles.json 的 "fixed"，答案由同一組數值算出，
     * 不合規則（例如森林不是恰好 1 條生路、鏡像某碼 > 9）就丟例外，伺服器啟動時即報錯。
     */
    Generated fixed(JsonObject params, JsonObject fixed);

    /**
     * 一局謎題的生成結果。
     * @param publicData 全員可見（例：被禁止的物件、可選方向）
     * @param roleViews  角色 id → 只有該角色看得到的資料
     * @param answer     正確答案（只留在 Server）
     */
    record Generated(JsonObject publicData, Map<String, JsonObject> roleViews, String answer) {
        /** 判定：忽略大小寫與空白。 */
        boolean check(String input) {
            return input != null && answer.equalsIgnoreCase(input.replaceAll("\\s", ""));
        }
    }

    static int randIn(JsonObject params, String key, Random r) {
        int lo = params.getAsJsonArray(key).get(0).getAsInt();
        int hi = params.getAsJsonArray(key).get(1).getAsInt();
        return lo + r.nextInt(hi - lo + 1);
    }
}
