package io.github.alexpitcher.railwaylink.core.map;

import java.util.List;

/** Immutable, Minecraft-free snapshot of the public shape of an MTR network: where depots and stations are and which stations each route joins. */
public record NetworkGeometry(List<Area> depots, List<Area> stations, List<Line> lines) {
    public static final NetworkGeometry EMPTY = new NetworkGeometry(List.of(), List.of(), List.of());

    /** Inclusive block bounds. */
    public record Area(long id, int minX, int minZ, int maxX, int maxZ) {}

    /** A route as the ordered centres of the stations it serves ({@code xz} is x0,z0,x1,z1,...), with the MTR id of the route it draws. */
    public record Line(long routeId, int rgb, int[] xz) {
        /** A line whose route is not known (0 is not an MTR id the dashboard will match to anything). */
        public Line(int rgb, int[] xz) { this(0L, rgb, xz); }
    }
}
