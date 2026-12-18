package client;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;

/**
 * 不連 Server，直接把各種畫面狀態輸出成 PNG 到 out/preview/，方便微調 scenario.json 的 layout 座標。
 * 用法：java -cp out:lib/gson-2.11.0.jar client.ScenePreview
 */
public class ScenePreview {
    public static void main(String[] args) throws Exception {
        Scenario sc = Scenario.load(Path.of("config"), Path.of("assets"));
        new File("out/preview").mkdirs();

        ScenePanel p = new ScenePanel(sc);
        p.setAct("road", null);
        p.playDialog("d_act1");
        save(p, "1_act1_subtitle");

        p.setAct("fog", "FOG");
        p.playDialog("d_act2");
        save(p, "2_act2_fog");

        p.setAct("forest", "BLACK_MIST");
        p.openPuzzle("p_forest", views("[{\"road\":\"E\",\"roadName\":\"東方路口\",\"candles\":3,\"papers\":4,\"item\":\"破舊草人\"}]"), 60);
        p.setRemain(25);
        save(p, "3_forest_east");

        p.openPuzzle("p_forest", views("[]"), 60);
        save(p, "3_forest_solver");

        p.setAct("car", "FROST");
        p.openPuzzle("p_mirror", views("[{\"mirror\":\"LEFT\",\"wavers\":4,\"ghosts\":3},"
                + "{\"mirror\":\"REAR\",\"extraShadow\":1,\"handprints\":{\"passenger\":2,\"rearLeft\":1,\"blocked\":3}},"
                + "{\"mirror\":\"RIGHT\",\"anomalies\":[\"血腳印\",\"散落冥紙\"]}]"), 45);
        p.setRemain(30);
        save(p, "4_mirror_left");
        p.setViewIndex(1);
        save(p, "4_mirror_rear");
        p.setViewIndex(2);
        p.setRemain(8);
        save(p, "4_mirror_right_late");

        p.showEnding("img/bg/06_crash.jpg", null, "車子衝出柵欄，墜入山谷——BAD END：消失的五分鐘", false);
        save(p, "5_bad_end");
        System.out.println("預覽圖已輸出到 out/preview/");
    }

    static JsonArray views(String json) { return JsonParser.parseString(json).getAsJsonArray(); }

    static void save(ScenePanel p, String name) throws Exception {
        p.setSize(ScenePanel.W, ScenePanel.H);
        BufferedImage img = new BufferedImage(ScenePanel.W, ScenePanel.H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        p.paint(g);
        g.dispose();
        ImageIO.write(img, "png", new File("out/preview/" + name + ".png"));
    }
}
