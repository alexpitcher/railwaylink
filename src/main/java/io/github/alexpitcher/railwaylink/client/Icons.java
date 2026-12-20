package io.github.alexpitcher.railwaylink.client;

import net.minecraft.client.gui.GuiGraphics;

/** Small pixel-drawn icons shared by the screens, so no control relies on typed stand-ins such as v, >, [x] or x. */
final class Icons {
    private Icons() {}

    /** Chevron 5x9: dir -1 points left, +1 right. */
    static void chevron(GuiGraphics g, int x, int y, int dir, int rgb) {
        for (int i = 0; i < 5; i++) { int cx = dir > 0 ? x + i : x + 4 - i; g.fill(cx, y + i, cx + 1, y + i + 1, rgb); g.fill(cx, y + 8 - i, cx + 1, y + 9 - i, rgb); }
    }

    /** Radio 8x8: ring, with a filled centre when selected. */
    static void radio(GuiGraphics g, int x, int y, boolean on) {
        g.fill(x + 2, y, x + 6, y + 8, 0xFFFFFFFF); g.fill(x, y + 2, x + 8, y + 6, 0xFFFFFFFF); g.fill(x + 1, y + 1, x + 7, y + 7, 0xFFFFFFFF);
        g.fill(x + 2, y + 1, x + 6, y + 7, 0xFF202830); g.fill(x + 1, y + 2, x + 7, y + 6, 0xFF202830);
        if (on) g.fill(x + 3, y + 3, x + 5, y + 5, 0xFF55FF55);
    }
}
