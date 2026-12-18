package io.github.alexpitcher.railwaylink.core.map;

import java.awt.image.BufferedImage;

/**
 * Draws the railway overlay onto a {@link MapData#SIZE}-pixel square whose centre is the table (north up, two blocks per
 * pixel). Pure Java so it is unit-tested and can be rendered to a PNG without Minecraft.
 */
public final class MapPainter {
    private static final int OUTLINE = 0x0b141b;

    private MapPainter() {}

    private static int px(int block, int origin) { return Math.floorDiv(block - origin, 2); }

    public static void paint(BufferedImage img, int cx, int cz, int[] data) {
        int ox = cx - MapData.RADIUS, oz = cz - MapData.RADIUS;
        for (int i = 0; i < data.length; ) {
            switch (data[i]) {
                case MapData.DEPOT -> {
                    int x0 = px(data[i + 1], ox), z0 = px(data[i + 2], oz), x1 = px(data[i + 3], ox), z1 = px(data[i + 4], oz);
                    int rgb = data[i + 5];
                    for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) {
                        boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                        set(img, x, z, edge ? rgb : blend(get(img, x, z), rgb, 0.45));
                    }
                    i += 6;
                }
                case MapData.LINE -> {
                    int rgb = data[i + 1], n = data[i + 2];
                    for (int k = 0; k + 1 < n; k++) {
                        int ax = px(data[i + 3 + 2 * k], ox), az = px(data[i + 4 + 2 * k], oz);
                        int bx = px(data[i + 3 + 2 * k + 2], ox), bz = px(data[i + 4 + 2 * k + 2], oz);
                        line(img, ax, az, bx, bz, OUTLINE, 1);
                    }
                    for (int k = 0; k + 1 < n; k++) {
                        int ax = px(data[i + 3 + 2 * k], ox), az = px(data[i + 4 + 2 * k], oz);
                        int bx = px(data[i + 3 + 2 * k + 2], ox), bz = px(data[i + 4 + 2 * k + 2], oz);
                        line(img, ax, az, bx, bz, rgb, 0);
                    }
                    i += 3 + 2 * n;
                }
                case MapData.STATION -> {
                    int x = px(data[i + 1], ox), z = px(data[i + 2], oz);
                    rect(img, x - 2, z - 2, x + 2, z + 2, OUTLINE);
                    rect(img, x - 1, z - 1, x + 1, z + 1, 0xF3F5F7);
                    i += 3;
                }
                default -> throw new IllegalArgumentException("corrupt map data at " + i);
            }
        }
        marker(img, MapData.SIZE / 2, MapData.SIZE / 2);
    }

    /** "You are here": the table itself, a cream-and-red cross that stays on top of everything. */
    private static void marker(BufferedImage img, int x, int z) {
        rect(img, x - 4, z - 1, x + 4, z + 1, OUTLINE);
        rect(img, x - 1, z - 4, x + 1, z + 4, OUTLINE);
        rect(img, x - 3, z, x + 3, z, 0xE8E1CF);
        rect(img, x, z - 3, x, z + 3, 0xE8E1CF);
        rect(img, x, z, x, z, 0xC8372D);
    }

    private static void line(BufferedImage img, int x0, int z0, int x1, int z1, int rgb, int halo) {
        int dx = Math.abs(x1 - x0), dz = -Math.abs(z1 - z0), sx = x0 < x1 ? 1 : -1, sz = z0 < z1 ? 1 : -1, err = dx + dz;
        for (int guard = 0; guard < 2000; guard++) {
            if (halo == 0) set(img, x0, z0, rgb);
            else for (int hz = -1; hz <= 1; hz++) for (int hx = -1; hx <= 1; hx++) set(img, x0 + hx, z0 + hz, rgb);
            if (x0 == x1 && z0 == z1) break;
            int e2 = 2 * err;
            if (e2 >= dz) { err += dz; x0 += sx; }
            if (e2 <= dx) { err += dx; z0 += sz; }
        }
    }

    private static void rect(BufferedImage img, int x0, int z0, int x1, int z1, int rgb) {
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) set(img, x, z, rgb);
    }

    private static int get(BufferedImage img, int x, int z) { return img.getRGB(x, z) & 0xFFFFFF; }

    private static void set(BufferedImage img, int x, int z, int rgb) {
        if (x >= 0 && z >= 0 && x < img.getWidth() && z < img.getHeight()) img.setRGB(x, z, rgb & 0xFFFFFF);
    }

    private static int blend(int base, int over, double a) {
        int r = (int) (((base >> 16) & 255) * (1 - a) + ((over >> 16) & 255) * a);
        int g = (int) (((base >> 8) & 255) * (1 - a) + ((over >> 8) & 255) * a);
        int b = (int) ((base & 255) * (1 - a) + (over & 255) * a);
        return r << 16 | g << 8 | b;
    }
}
