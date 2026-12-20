package io.github.alexpitcher.railwaylink.core.geo;

import java.util.ArrayList;
import java.util.List;

/**
 * Which countries a route runs through, from territory rectangles and the route's stopping points. Pure and Minecraft-free.
 *
 * <p>It samples the straight line between consecutive stops every {@link #STEP} blocks, so a transit country between two stops is found,
 * but it is an approximation of the real rail geometry (a track that detours around a border is not followed). A point outside every
 * territory is "unknown", never assigned to the nearest country. Passing through a country never makes the route that country's property.
 */
public final class RouteCountries {
    public static final int STEP = 32, MAX_SAMPLES = 512;

    public record Rect(String country, int minX, int minZ, int maxX, int maxZ) {
        public boolean contains(int x, int z) { return x >= minX && x <= maxX && z >= minZ && z <= maxZ; }
    }

    public enum Kind { DOMESTIC, INTERNATIONAL, UNKNOWN }

    /** Countries in the order the route meets them (no consecutive repeats; {@code ""} stands for a stretch outside every territory). */
    public record Result(Kind kind, List<String> countries, boolean partlyUnknown) {}

    private RouteCountries() {}

    public static Result classify(List<int[]> stops, List<Rect> territory) {
        List<String> order = new ArrayList<>();
        int samples = 0;
        for (int i = 0; i < stops.size(); i++) {
            int[] a = stops.get(i);
            if (i == 0) { add(order, countryAt(a[0], a[1], territory)); samples++; }
            if (i + 1 >= stops.size()) break;
            int[] b = stops.get(i + 1);
            double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
            int steps = (int) Math.max(1, Math.ceil(len / STEP));
            for (int k = 1; k <= steps && samples < MAX_SAMPLES; k++, samples++) {
                add(order, countryAt((int) Math.round(a[0] + (b[0] - a[0]) * (double) k / steps), (int) Math.round(a[1] + (b[1] - a[1]) * (double) k / steps), territory));
            }
        }
        List<String> known = order.stream().filter(c -> !c.isEmpty()).distinct().toList();
        boolean unknown = order.contains("");
        Kind kind = known.isEmpty() ? Kind.UNKNOWN : known.size() == 1 ? (unknown ? Kind.UNKNOWN : Kind.DOMESTIC) : Kind.INTERNATIONAL;
        return new Result(kind, order.stream().filter(c -> !c.isEmpty()).toList(), unknown);
    }

    private static void add(List<String> order, String c) { if (order.isEmpty() || !order.get(order.size() - 1).equals(c)) order.add(c); }

    private static String countryAt(int x, int z, List<Rect> territory) {
        for (Rect r : territory) if (r.contains(x, z)) return r.country();
        return "";
    }
}
