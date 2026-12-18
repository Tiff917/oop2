package shared;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 網路訊息信封：{"type":"CHAT","data":{...}}，序列化後為「單行」JSON（以 \n 分隔訊息）。
 * 寫法：Message.of(MsgType.CHAT).put("text", "hi").toJson()
 */
public final class Message {
    private final MsgType type;
    private final JsonObject data;

    private Message(MsgType type, JsonObject data) {
        this.type = type;
        this.data = data;
    }

    public static Message of(MsgType type) {
        return new Message(type, new JsonObject());
    }

    // ---- 建構用（回傳 this 方便串接）----
    public Message put(String key, String value)      { data.addProperty(key, value); return this; }
    public Message put(String key, Number value)      { data.addProperty(key, value); return this; }
    public Message put(String key, boolean value)     { data.addProperty(key, value); return this; }
    public Message put(String key, JsonElement value) { data.add(key, value); return this; }

    // ---- 讀取用 ----
    public MsgType type()      { return type; }
    public JsonObject data()   { return data; }
    public boolean has(String key) { return data.has(key) && !data.get(key).isJsonNull(); }
    public String getString(String key) { return has(key) ? data.get(key).getAsString() : null; }
    public int getInt(String key)       { return data.get(key).getAsInt(); }
    public boolean getBool(String key)  { return has(key) && data.get(key).getAsBoolean(); }
    public JsonArray getArray(String key) { return has(key) ? data.getAsJsonArray(key) : new JsonArray(); }

    /** 轉成單行 JSON（不含結尾換行；字串內的換行會被跳脫成 \n）。 */
    public String toJson() {
        JsonObject root = new JsonObject();
        root.addProperty("type", type.name());
        root.add("data", data);
        return root.toString();
    }

    /** 解析一行 JSON。格式錯誤或未知 type 會丟 IllegalArgumentException，由呼叫端回 ERROR。 */
    public static Message fromJson(String line) {
        try {
            JsonObject root = JsonParser.parseString(line).getAsJsonObject();
            MsgType type = MsgType.valueOf(root.get("type").getAsString());
            JsonObject data = root.has("data") && root.get("data").isJsonObject()
                    ? root.getAsJsonObject("data") : new JsonObject();
            return new Message(type, data);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Bad message: " + line, e);
        }
    }

    @Override
    public String toString() { return toJson(); }
}
