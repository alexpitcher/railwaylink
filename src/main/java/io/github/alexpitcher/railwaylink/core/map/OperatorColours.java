package io.github.alexpitcher.railwaylink.core.map;

/** A stable colour per operator id, so the same operator is the same colour on every map and across restarts. */
public final class OperatorColours {
    public static final int UNASSIGNED = 0x888888;

    private OperatorColours() {}

    public static int rgb(String operatorId) {
        int h = operatorId.hashCode() * 0x9E3779B1;
        float hue = ((h >>> 8) & 0xFFFF) / 65536f;
        return java.awt.Color.HSBtoRGB(hue, 0.62f, 0.95f) & 0xFFFFFF;
    }
}
