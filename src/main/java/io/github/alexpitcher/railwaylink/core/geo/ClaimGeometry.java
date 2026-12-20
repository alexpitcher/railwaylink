package io.github.alexpitcher.railwaylink.core.geo;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The territorial claim rule, pure. It decides from the asset's whole geometry and BorderLink's whole territory, and it fails closed: geometry that
 * is missing or incomplete, or territory that could not be read, is a refusal, never "unclaimed". Only a territory that was read completely and
 * contains no part of the asset counts as unclaimed space, which anyone may claim. A route is the straight lines between its stops, tested against
 * each territory rectangle exactly (no sampling, so a narrow region cannot be stepped over). The line between stops is still not the real rail, so a
 * detour is not followed: that stays an approximation until the owner decides route ownership semantics.
 */
public final class ClaimGeometry {
    private ClaimGeometry() {}

    /**
     * @param points   every defining point of the asset (corners and centre of an area, every stop of a route in order), or null when unknown
     * @param route    true when the points are consecutive stops, so the lines between them are examined too
     * @param known    whether BorderLink's territory for this dimension was read completely
     * @param mine     countries the claimer administers in BorderLink
     * @return null when the claim may proceed, else why not
     */
    /**
     * The whole of an asset's footprint, not a sample of it: {@code boxes} are the areas it covers (a station or depot is its full rectangle, so a region
     * lying wholly inside it still counts), {@code segments} are the straight pieces of its path (a rail is its real curve cut into short pieces, a route
     * the lines between its stops). Each entry is tested exactly against each territory rectangle.
     * @param boxes    {minX, minZ, maxX, maxZ}, inclusive
     * @param segments {x1, z1, x2, z2}
     */
    public record Geometry(List<int[]> boxes, List<double[]> segments) {
        public boolean isEmpty() { return boxes.isEmpty() && segments.isEmpty(); }
    }

    /** Null when the claim may proceed, else why not. Same fail-closed rule as the point form below, over the asset's whole footprint. */
    public static String refusal(Geometry g, boolean known, List<RouteCountries.Rect> territory, Set<String> mine) {
        if (!known) return "BorderLink's territory could not be read, so nothing can be claimed under it until it can.";
        if (g == null || g.isEmpty()) return "MTR does not know where that is, so it cannot be claimed under BorderLink yet.";
        Set<String> found = new HashSet<>();
        for (int[] b : g.boxes()) for (var r : territory) if (b[0] <= r.maxX() && b[2] >= r.minX() && b[1] <= r.maxZ() && b[3] >= r.minZ()) found.add(r.country());
        for (double[] s : g.segments()) for (var r : territory) if (touches(s[0], s[1], s[2], s[3], r)) found.add(r.country());
        for (String c : found) if (!mine.contains(c)) return "That lies in " + c + ", which you do not administer in BorderLink.";
        return null;
    }

    /** Point form: every defining point of the asset (and, for a route, the lines between consecutive points). Kept for callers that only have points. */
    public static String refusal(List<int[]> points, boolean route, boolean known, List<RouteCountries.Rect> territory, Set<String> mine) {
        if (!known) return "BorderLink's territory could not be read, so nothing can be claimed under it until it can.";
        if (points == null || points.isEmpty()) return "MTR does not know where that is, so it cannot be claimed under BorderLink yet.";
        Set<String> found = new HashSet<>();
        for (int i = 0; i < points.size(); i++) {
            int[] a = points.get(i);
            int[] b = route && i + 1 < points.size() ? points.get(i + 1) : a;
            for (var r : territory) if (touches(a, b, r)) found.add(r.country());
        }
        for (String c : found) if (!mine.contains(c)) return "That lies in " + c + ", which you do not administer in BorderLink.";
        return null;
    }

    /** Whether the segment a-b meets the rectangle (Liang-Barsky clipping; a point is a zero-length segment). */
    static boolean touches(int[] a, int[] b, RouteCountries.Rect r) { return touches(a[0], a[1], b[0], b[1], r); }

    static boolean touches(double ax, double az, double bx, double bz, RouteCountries.Rect r) {
        double t0 = 0, t1 = 1, dx = bx - ax, dz = bz - az;
        double[] p = {-dx, dx, -dz, dz}, q = {ax - r.minX(), r.maxX() - ax, az - r.minZ(), r.maxZ() - az};
        for (int i = 0; i < 4; i++) {
            if (p[i] == 0) { if (q[i] < 0) return false; }
            else {
                double t = q[i] / p[i];
                if (p[i] < 0) { if (t > t1) return false; if (t > t0) t0 = t; }
                else { if (t < t0) return false; if (t < t1) t1 = t; }
            }
        }
        return true;
    }
}
