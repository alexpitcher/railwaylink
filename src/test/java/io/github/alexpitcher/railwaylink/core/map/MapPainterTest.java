package io.github.alexpitcher.railwaylink.core.map;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.map.NetworkGeometry.Area;
import io.github.alexpitcher.railwaylink.core.map.NetworkGeometry.Line;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class MapPainterTest {
    private static BufferedImage terrain() {
        var img = new BufferedImage(MapData.SIZE, MapData.SIZE, BufferedImage.TYPE_INT_RGB);
        for (int z = 0; z < MapData.SIZE; z++) for (int x = 0; x < MapData.SIZE; x++) {
            double n = Math.sin(x * 0.11) + Math.cos(z * 0.09) + Math.sin((x + z) * 0.05);
            img.setRGB(x, z, n < -0.9 ? 0x3f76e4 : n < -0.6 ? 0xf7e9a3 : n < 0.9 ? 0x7fb238 : 0x597d30);
        }
        return img;
    }

    private static final NetworkGeometry SAMPLE = new NetworkGeometry(
            List.of(new Area(1, -90, -20, -40, 20), new Area(2, 30, -50, 70, -30)),
            List.of(new Area(10, -100, 0, -90, 10), new Area(11, 0, 4, 10, 12), new Area(12, 60, -45, 66, -40)),
            List.of(new Line(0x2255CC, new int[] {-95, 5, 5, 8, 63, -42}), new Line(0xE5484D, new int[] {-95, 5, -60, 60, 5, 8})));

    @Test void paintsDepotsLinesStationsAndTheTableMarker() {
        var img = terrain();
        int[] data = MapData.encode(0, 0, SAMPLE, id -> id == 1 ? 0xE0A030 : OperatorColours.UNASSIGNED);
        MapPainter.paint(img, 0, 0, data);
        int c = MapData.SIZE / 2;
        assertEquals(0xC8372D, img.getRGB(c, c) & 0xFFFFFF, "the table marker's centre is red");
        // depot 1 spans x -90..-40, z -20..20 -> pixels (-90+128)/2=19 .. (-40+128)/2=44, z (108/2)=54 .. 74: its left edge is the operator colour
        assertEquals(0xE0A030, img.getRGB(19, 64) & 0xFFFFFF, "depot edge uses the owner's colour");
        assertNotEquals(0xE0A030, img.getRGB(30, 64) & 0xFFFFFF, "depot interior is only tinted");
    }

    @Test void drawingOutsideTheImageNeverThrows() {
        var img = terrain();
        var far = new NetworkGeometry(List.of(), List.of(), List.of(new Line(0xFFFFFF, new int[] {-120, -120, 120, 120})));
        assertDoesNotThrow(() -> MapPainter.paint(img, 0, 0, MapData.encode(0, 0, far, id -> 0)));
    }

    /** Not an assertion: writes a sample so the map can be looked at (build/map-preview/sample_map.png). */
    @Test void rendersASampleMap() throws Exception {
        var img = terrain();
        MapPainter.paint(img, 0, 0, MapData.encode(0, 0, SAMPLE, id -> id == 1 ? OperatorColours.rgb("alpha") : OperatorColours.UNASSIGNED));
        var scaled = new BufferedImage(512, 512, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 512; y++) for (int x = 0; x < 512; x++) scaled.setRGB(x, y, img.getRGB(x / 4, y / 4));
        File out = new File("build/map-preview/sample_map.png");
        out.getParentFile().mkdirs();
        assertTrue(ImageIO.write(scaled, "png", out));
    }
}
