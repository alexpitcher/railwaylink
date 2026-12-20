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
    static boolean touches(int[] a, int[] b, RouteCountries.Rect r) {
        double t0 = 0, t1 = 1, dx = b[0] - a[0], dz = b[1] - a[1];
        double[] p = {-dx, dx, -dz, dz}, q = {a[0] - r.minX(), r.maxX() - a[0], a[1] - r.minZ(), r.maxZ() - a[1]};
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
