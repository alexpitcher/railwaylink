package io.github.alexpitcher.railwaylink.core.map;

import java.util.function.LongToIntFunction;
import java.util.stream.IntStream;

/**
 * The part of the network a table needs to draw its map, as a flat int array (cheap to sync in a block entity tag and to
 * compare). Only public geometry and colours: no names, owners, schedules or anything an admin would not show on a wall map.
 * Layout, repeated: {@code DEPOT minX minZ maxX maxZ rgb} | {@code STATION x z} | {@code LINE rgb n x0 z0 ... }.
 */
public final class MapData {
    /** Blocks shown each side of the table. The map is 2*RADIUS blocks across, drawn at {@link #SIZE} pixels. */
    public static final int RADIUS = 128;
    public static final int SIZE = 128;
    public static final int DEPOT = 1, STATION = 2, LINE = 3;
    private static final int MAX_LINE_POINTS = 48;
    private static final int MAX_INTS = 6000;

    private MapData() {}

    public static int[] encode(int cx, int cz, NetworkGeometry g, LongToIntFunction depotColour) {
        int minX = cx - RADIUS, maxX = cx + RADIUS, minZ = cz - RADIUS, maxZ = cz + RADIUS;
        var out = IntStream.builder();
        int[] count = {0};
        for (var d : g.depots()) {
            if (d.maxX() < minX || d.minX() > maxX || d.maxZ() < minZ || d.minZ() > maxZ) continue;
            if (count[0] + 6 > MAX_INTS) break;
            out.add(DEPOT).add(Math.max(minX - 1, d.minX())).add(Math.max(minZ - 1, d.minZ()))
                    .add(Math.min(maxX + 1, d.maxX())).add(Math.min(maxZ + 1, d.maxZ()))
                    .add(depotColour.applyAsInt(d.id()) & 0xFFFFFF);
            count[0] += 6;
        }
        for (var l : g.lines()) {
            int n = Math.min(l.xz().length / 2, MAX_LINE_POINTS);
            if (n < 2 || count[0] + 3 + 2 * n > MAX_INTS) continue;
            int lx0 = Integer.MAX_VALUE, lz0 = Integer.MAX_VALUE, lx1 = Integer.MIN_VALUE, lz1 = Integer.MIN_VALUE;
            for (int i = 0; i < n; i++) {
                lx0 = Math.min(lx0, l.xz()[2 * i]); lx1 = Math.max(lx1, l.xz()[2 * i]);
                lz0 = Math.min(lz0, l.xz()[2 * i + 1]); lz1 = Math.max(lz1, l.xz()[2 * i + 1]);
            }
            if (lx1 < minX || lx0 > maxX || lz1 < minZ || lz0 > maxZ) continue;
            out.add(LINE).add(l.rgb() & 0xFFFFFF).add(n);
            for (int i = 0; i < 2 * n; i++) out.add(l.xz()[i]);
            count[0] += 3 + 2 * n;
        }
        for (var s : g.stations()) {
            int x = (s.minX() + s.maxX()) / 2, z = (s.minZ() + s.maxZ()) / 2;
            if (x < minX || x > maxX || z < minZ || z > maxZ || count[0] + 3 > MAX_INTS) continue;
            out.add(STATION).add(x).add(z);
            count[0] += 3;
        }
        return out.build().toArray();
    }

    /** What an encoded map contains (for tests and diagnostics). */
    public record Summary(int depots, int stations, int lines, java.util.List<Integer> depotColours, java.util.List<Integer> lineColours) {}

    public static Summary summarize(int[] data) {
        int depots = 0, stations = 0, lines = 0;
        var dc = new java.util.ArrayList<Integer>();
        var lc = new java.util.ArrayList<Integer>();
        for (int i = 0; i < data.length; ) {
            switch (data[i]) {
                case DEPOT -> { depots++; dc.add(data[i + 5]); i += 6; }
                case STATION -> { stations++; i += 3; }
                case LINE -> { lines++; lc.add(data[i + 1]); i += 3 + 2 * data[i + 2]; }
                default -> throw new IllegalArgumentException("corrupt map data at " + i);
            }
        }
        return new Summary(depots, stations, lines, dc, lc);
    }
}
