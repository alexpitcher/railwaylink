package io.github.alexpitcher.railwaylink.client.studio;

/** Where each car of a formation sits along the rail, centred on the origin, and how far back the camera must stand to see it all. */
public final class StudioLayout {
    private StudioLayout() {}

    /** Centre of car {@code index} along the rail, for {@code cars} cars spaced {@code spacing} apart. */
    public static double carZ(int index, int cars, double spacing) {
        return (index - (cars - 1) / 2.0) * spacing;
    }

    /** Camera distance that fits a formation of total length {@code span} (blocks) inside a field of view of {@code fovRadians}. */
    public static double cameraDistance(double span, double fovRadians) {
        double half = Math.max(span, 4) / 2 + 2;
        return half / Math.tan(fovRadians / 2) * 1.15;
    }
}
