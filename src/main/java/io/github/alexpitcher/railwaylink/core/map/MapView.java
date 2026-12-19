package io.github.alexpitcher.railwaylink.core.map;

/**
 * The camera of the administration map: converts between world blocks (X east, Z south) and screen pixels, pans and zooms about the
 * cursor. Pure arithmetic, no Minecraft types. Adapted from BorderLink's MapView (same author) so both mods behave identically.
 */
public final class MapView {
    public static final double MIN_SCALE = 1.0 / 256.0;
    public static final double MAX_SCALE = 32.0;
    private static final double LIMIT = 30_000_000;

    private double centreX, centreZ, scale = 1.0;
    private int vx, vy, vw = 100, vh = 100;

    public void setViewport(int x, int y, int w, int h) { vx = x; vy = y; vw = Math.max(1, w); vh = Math.max(1, h); }
    public int viewX() { return vx; }
    public int viewY() { return vy; }
    public int viewWidth() { return vw; }
    public int viewHeight() { return vh; }
    public double scale() { return scale; }
    public double centreX() { return centreX; }
    public double centreZ() { return centreZ; }
    public boolean inViewport(double sx, double sy) { return sx >= vx && sx < vx + vw && sy >= vy && sy < vy + vh; }
    public void centreOn(double x, double z) { centreX = clamp(x); centreZ = clamp(z); }
    public void setScale(double s) { scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, s)); }
    public double toScreenX(double wx) { return vx + vw / 2.0 + (wx - centreX) * scale; }
    public double toScreenY(double wz) { return vy + vh / 2.0 + (wz - centreZ) * scale; }
    public double toWorldX(double sx) { return centreX + (sx - vx - vw / 2.0) / scale; }
    public double toWorldZ(double sy) { return centreZ + (sy - vy - vh / 2.0) / scale; }

    /** Zoom by {@code factor} keeping the world point under the cursor fixed. */
    public void zoomAt(double sx, double sy, double factor) {
        double wx = toWorldX(sx), wz = toWorldZ(sy);
        setScale(scale * factor);
        centreX = clamp(wx - (sx - vx - vw / 2.0) / scale);
        centreZ = clamp(wz - (sy - vy - vh / 2.0) / scale);
    }

    public void panPixels(double dx, double dy) { centreX = clamp(centreX - dx / scale); centreZ = clamp(centreZ - dy / scale); }

    /** Frame the block rectangle with a margin in pixels. */
    public void fit(double minX, double minZ, double maxX, double maxZ, int marginPx) {
        double w = Math.max(1, maxX - minX), d = Math.max(1, maxZ - minZ);
        setScale(Math.min(Math.max(1, vw - 2.0 * marginPx) / w, Math.max(1, vh - 2.0 * marginPx) / d));
        centreOn((minX + maxX) / 2, (minZ + maxZ) / 2);
    }

    /** Grid spacing in blocks: the smallest 1/2/5 x 10^n at least {@code minPixels} apart on screen. */
    public long gridStep(int minPixels) {
        double wanted = minPixels / scale;
        long step = 1;
        while (step < wanted) {
            if (step * 2 >= wanted) return step * 2;
            if (step * 5 >= wanted) return step * 5;
            step *= 10;
        }
        return step;
    }

    private static double clamp(double v) { return Math.max(-LIMIT, Math.min(LIMIT, v)); }
}
