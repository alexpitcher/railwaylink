package io.github.alexpitcher.railwaylink.core.bind;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Which station a board or workstation is "in": the station whose area is closest to the block's column, measured to the area's edge
 * (zero when the block lies inside it). A station further than {@code reach} blocks from the block is not a candidate.
 */
public final class StationPick {
    /** A station's area in block columns, inclusive. */
    public record Area(long id, String name, int minX, int minZ, int maxX, int maxZ) {}

    private StationPick() {}

    public static Optional<Area> nearest(List<Area> areas, int x, int z, int reach) {
        return areas.stream()
                .filter(a -> distance(a, x, z) <= reach)
                .min(Comparator.comparingDouble((Area a) -> distance(a, x, z)).thenComparingLong(Area::id));
    }

    /** Distance from the column to the area's nearest edge; 0 inside. */
    static double distance(Area a, int x, int z) {
        int dx = x < a.minX() ? a.minX() - x : x > a.maxX() ? x - a.maxX() : 0;
        int dz = z < a.minZ() ? a.minZ() - z : z > a.maxZ() ? z - a.maxZ() : 0;
        return Math.sqrt((double) dx * dx + (double) dz * dz);
    }
}
