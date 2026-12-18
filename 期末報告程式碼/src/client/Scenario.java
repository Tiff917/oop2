package client;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Client 端讀 scenario.json：對白、圖片路徑、疊加座標；圖片載入後快取。 */
public final class Scenario {
    private final JsonObject root;
    private final Path assetsDir;
    private final Map<String, BufferedImage> cache = new HashMap<>();
    private final Map<String, List<JsonObject>> dialogs = new HashMap<>();

    private Scenario(JsonObject root, Path assetsDir) {
        this.root = root;
        this.assetsDir = assetsDir;
        for (JsonElement d : root.getAsJsonArray("dialogs")) {
            List<JsonObject> lines = new ArrayList<>();
            for (JsonElement l : d.getAsJsonObject().getAsJsonArray("lines")) lines.add(l.getAsJsonObject());
            dialogs.put(d.getAsJsonObject().get("id").getAsString(), lines);
        }
    }

    public static Scenario load(Path configDir, Path assetsDir) throws IOException {
        String json = Files.readString(configDir.resolve("scenario.json"), StandardCharsets.UTF_8);
        return new Scenario(JsonParser.parseString(json).getAsJsonObject(), assetsDir);
    }

    public List<JsonObject> dialog(String id) { return dialogs.getOrDefault(id, List.of()); }

    public String roleName(String roleId) {
        for (JsonElement r : root.getAsJsonArray("roles"))
            if (r.getAsJsonObject().get("id").getAsString().equals(roleId)) return r.getAsJsonObject().get("name").getAsString();
        return roleId;
    }

    /** 背景圖（key 為 scenario.images 的鍵，或直接給路徑）；找不到回傳 null。 */
    public BufferedImage image(String keyOrPath) {
        if (keyOrPath == null) return null;
        JsonObject images = root.getAsJsonObject("images");
        return load(images.has(keyOrPath) ? images.get(keyOrPath).getAsString() : keyOrPath);
    }

    public BufferedImage sprite(String name) {
        JsonObject sprites = root.getAsJsonObject("sprites");
        return sprites.has(name) ? load(sprites.get(name).getAsString()) : null;
    }

    /** 讀 layout 中的 [x,y,w,h]，例如 rect("forest","candles")。 */
    public Rectangle rect(String... path) {
        JsonElement e = root.getAsJsonObject("layout");
        for (String p : path) e = e.getAsJsonObject().get(p);
        JsonArray a = e.getAsJsonArray();
        return new Rectangle(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt(), a.get(3).getAsInt());
    }

    private BufferedImage load(String relPath) {
        if (cache.containsKey(relPath)) return cache.get(relPath);   // 找不到的圖也快取 null，避免重複報錯
        BufferedImage img = null;
        try {
            img = ImageIO.read(assetsDir.resolve(relPath).toFile());
        } catch (IOException e) {
            System.err.println("找不到圖片：" + assetsDir.resolve(relPath));
        }
        cache.put(relPath, img);
        return img;
    }
}
