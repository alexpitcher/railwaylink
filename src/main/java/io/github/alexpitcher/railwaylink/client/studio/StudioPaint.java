package io.github.alexpitcher.railwaylink.client.studio;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleBinaryOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

/**
 * The Studio's own drawing kit: smooth pills, soft glows and line icons generated as anti-aliased textures, and its two
 * typefaces. Everything is drawn in screen pixels, so it looks the same at every GUI scale.
 */
final class StudioPaint implements AutoCloseable {
    enum Icon { PREVIOUS, NEXT, MINUS, PLUS, ORBIT, RESET, CLOSE, SEARCH, SUN, MOON, PLAY, STOP, INSIDE, OUTSIDE, EFFECTS }

    private static final ResourceLocation DISPLAY = new ResourceLocation("railwaylink", "studio_display");
    private static final ResourceLocation TEXT = new ResourceLocation("railwaylink", "studio_text");

    private final Map<String, ResourceLocation> textures = new HashMap<>();

    static Component display(String text) {
        return Component.literal(text).withStyle(Style.EMPTY.withFont(DISPLAY));
    }

    static Component body(String text) {
        return Component.literal(text).withStyle(Style.EMPTY.withFont(TEXT));
    }

    static void text(GuiGraphics g, Font font, Component text, float x, float y, float scale, int argb) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, text, 0, 0, argb, false);
        g.pose().popPose();
    }

    /** A rectangle with fully or partly rounded ends and smooth edges. */
    void pill(GuiGraphics g, int x, int y, int w, int h, int radius, int argb) {
        if (w <= 0 || h <= 0) return;
        int r = Math.min(radius, Math.min(w, h) / 2);
        String key = "pill_" + w + "x" + h + "r" + r;
        blit(g, texture(key, w, h, (px, py) -> {
            double dx = Math.max(Math.max(r - px, px - (w - r)), 0), dy = Math.max(Math.max(r - py, py - (h - r)), 0);
            return r - Math.sqrt(dx * dx + dy * dy) + 0.5;
        }), x, y, w, h, argb);
    }

    /** A soft elliptical glow, strongest in the middle. */
    void glow(GuiGraphics g, int cx, int cy, int rx, int ry, int argb) {
        ResourceLocation glow = texture("glow", 128, 128, (px, py) -> {
            double d = Math.hypot(px - 64, py - 64) / 64;
            return d >= 1 ? 0 : (1 - d) * (1 - d);
        });
        tint(g, argb);
        g.blit(glow, cx - rx, cy - ry, rx * 2, ry * 2, 0, 0, 128, 128, 128, 128);
        g.setColor(1, 1, 1, 1);
    }

    void icon(GuiGraphics g, Icon icon, int cx, int cy, int size, int argb) {
        double[][] strokes = switch (icon) {
            case PREVIOUS -> new double[][] {{.60, .24, .36, .50}, {.36, .50, .60, .76}};
            case NEXT -> new double[][] {{.40, .24, .64, .50}, {.64, .50, .40, .76}};
            case MINUS -> new double[][] {{.24, .50, .76, .50}};
            case PLUS -> new double[][] {{.24, .50, .76, .50}, {.50, .24, .50, .76}};
            case CLOSE -> new double[][] {{.28, .28, .72, .72}, {.72, .28, .28, .72}};
            case ORBIT -> arc(.50, .50, .30, -20, 290, .80, .19);
            case SEARCH -> {
                double[][] lens = arc(.43, .43, .23, 0, 360, 0, 0);
                lens[lens.length - 2] = lens[lens.length - 1] = new double[] {.60, .60, .80, .80};
                yield lens;
            }
            case RESET -> new double[][] {{.20, .38, .20, .20}, {.20, .20, .38, .20}, {.62, .20, .80, .20}, {.80, .20, .80, .38},
                    {.80, .62, .80, .80}, {.80, .80, .62, .80}, {.38, .80, .20, .80}, {.20, .80, .20, .62}};
            case SUN -> {
                double[][] rays = new double[32][];
                double[][] disc = arc(.50, .50, .16, 0, 360, 0, 0);
                for (int i = 0; i < 24; i++) rays[i] = disc[i];
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * i / 4;
                    rays[24 + i] = new double[] {.5 + .28 * Math.cos(a), .5 + .28 * Math.sin(a), .5 + .38 * Math.cos(a), .5 + .38 * Math.sin(a)};
                }
                yield rays;
            }
            case MOON -> {
                // A crescent: the outer rim of one circle and the inner edge where a second one bites into it.
                List<double[]> rim = new ArrayList<>();
                for (int a = 50; a < 320; a += 10) rim.add(segment(.50, .50, .30, a, a + 10));
                for (int a = 110; a < 250; a += 10) rim.add(segment(.75, .50, .268, a, a + 10));
                yield rim.toArray(double[][]::new);
            }
            case PLAY -> new double[][] {{.36, .26, .72, .50}, {.72, .50, .36, .74}, {.36, .74, .36, .26}};
            case STOP -> new double[][] {{.32, .32, .68, .32}, {.68, .32, .68, .68}, {.68, .68, .32, .68}, {.32, .68, .32, .32}};
            // A seat, seen from the side: sit inside the train.
            case INSIDE -> new double[][] {{.30, .20, .36, .58}, {.36, .58, .68, .58}, {.68, .58, .72, .80}, {.40, .58, .36, .80}, {.34, .44, .60, .44}};
            // Two four-pointed sparkles.
            case EFFECTS -> new double[][] {{.42, .22, .48, .44}, {.48, .44, .70, .50}, {.70, .50, .48, .56}, {.48, .56, .42, .78},
                    {.42, .78, .36, .56}, {.36, .56, .18, .50}, {.18, .50, .36, .44}, {.36, .44, .42, .22},
                    {.72, .18, .72, .34}, {.64, .26, .80, .26}};
            // A carriage from outside: body, windows and wheels.
            case OUTSIDE -> new double[][] {{.18, .30, .82, .30}, {.82, .30, .82, .66}, {.82, .66, .18, .66}, {.18, .66, .18, .30},
                    {.32, .44, .44, .44}, {.56, .44, .68, .44}, {.30, .76, .34, .76}, {.66, .76, .70, .76}};
        };
        double half = Math.max(1.0, size * 0.045);
        ResourceLocation texture = texture("icon_" + icon + size, size, size, (px, py) -> {
            double best = Double.MAX_VALUE;
            for (double[] s : strokes) best = Math.min(best, distance(px, py, s[0] * size, s[1] * size, s[2] * size, s[3] * size));
            return half - best + 0.5;
        });
        blit(g, texture, cx - size / 2, cy - size / 2, size, size, argb);
    }

    @Override
    public void close() {
        textures.values().forEach(Minecraft.getInstance().getTextureManager()::release);
        textures.clear();
    }

    private static double[] segment(double cx, double cy, double r, double from, double to) {
        double a = Math.toRadians(from), b = Math.toRadians(to);
        return new double[] {cx + r * Math.cos(a), cy + r * Math.sin(a), cx + r * Math.cos(b), cy + r * Math.sin(b)};
    }

    private static double[][] arc(double cx, double cy, double r, double from, double to, double headX, double headY) {
        int steps = 24;
        double[][] out = new double[steps + 2][];
        for (int i = 0; i < steps; i++) {
            double a = Math.toRadians(from + (to - from) * i / steps), b = Math.toRadians(from + (to - from) * (i + 1) / steps);
            out[i] = new double[] {cx + r * Math.cos(a), cy + r * Math.sin(a), cx + r * Math.cos(b), cy + r * Math.sin(b)};
        }
        double ex = out[steps - 1][2], ey = out[steps - 1][3];
        out[steps] = new double[] {ex, ey, ex + .02, ey - .17};
        out[steps + 1] = new double[] {ex, ey, ex + .17, ey + .02};
        return out;
    }

    private static double distance(double px, double py, double ax, double ay, double bx, double by) {
        double vx = bx - ax, vy = by - ay, length = vx * vx + vy * vy;
        double t = length == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * vx + (py - ay) * vy) / length));
        return Math.hypot(px - ax - t * vx, py - ay - t * vy);
    }

    private ResourceLocation texture(String key, int w, int h, DoubleBinaryOperator coverage) {
        return textures.computeIfAbsent(key, k -> {
            NativeImage image = new NativeImage(w, h, false);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int alpha = (int) Math.round(Math.max(0, Math.min(1, coverage.applyAsDouble(x + 0.5, y + 0.5))) * 255);
                    image.setPixelRGBA(x, y, (alpha << 24) | 0xFFFFFF);
                }
            }
            DynamicTexture texture = new DynamicTexture(image);
            return Minecraft.getInstance().getTextureManager().register("railwaylink_studio", texture);
        });
    }

    private static void blit(GuiGraphics g, ResourceLocation texture, int x, int y, int w, int h, int argb) {
        tint(g, argb);
        g.blit(texture, x, y, 0, 0, w, h, w, h);
        g.setColor(1, 1, 1, 1);
    }

    private static void tint(GuiGraphics g, int argb) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.setColor((argb >> 16 & 255) / 255F, (argb >> 8 & 255) / 255F, (argb & 255) / 255F, (argb >>> 24) / 255F);
    }
}
