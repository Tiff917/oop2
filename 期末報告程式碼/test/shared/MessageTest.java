package shared;

import com.google.gson.JsonArray;

/** 最小測試：java 直接跑 main，全部 PASS 即可。 */
public class MessageTest {
    public static void main(String[] args) {
        // 1. 來回轉換
        JsonArray ans = new JsonArray();
        ans.add("N"); ans.add("E"); ans.add("E"); ans.add("S");
        Message m = Message.of(MsgType.SUBMIT).put("puzzleId", "p_forest").put("answer", ans);
        Message back = Message.fromJson(m.toJson());
        check(back.type() == MsgType.SUBMIT, "type");
        check("p_forest".equals(back.getString("puzzleId")), "string");
        check(back.getArray("answer").size() == 4, "array");

        // 2. 含換行的中文仍是單行
        String json = Message.of(MsgType.CHAT).put("text", "摩型啊\n在車裡").toJson();
        check(!json.contains("\n"), "single line");
        check("摩型啊\n在車裡".equals(Message.fromJson(json).getString("text")), "newline kept");

        // 3. 壞訊息要丟 IllegalArgumentException
        for (String bad : new String[]{"not json", "{\"type\":\"NOPE\"}", "{}"}) {
            try { Message.fromJson(bad); check(false, "should fail: " + bad); }
            catch (IllegalArgumentException expected) { }
        }
        System.out.println("ALL PASS");
    }

    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS " + name);
    }
}
