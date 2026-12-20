package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.core.map.NetworkGeometry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.mtr.core.data.Depot;
import org.mtr.core.data.Position;
import org.mtr.core.data.Route;
import org.mtr.core.data.RoutePlatformData;
import org.mtr.core.data.Station;
import org.mtr.core.simulation.Simulator;

/**
 * A cached, slightly stale snapshot of each dimension's network shape for the administration tables' maps. Tables ask for it
 * from the server thread every couple of seconds; the refresh itself runs on MTR's simulator thread and is never waited
 * for, so a busy or stalled MTR can delay the map but cannot stall the server.
 */
public final class MapFeed {
    private static final Map<String, NetworkGeometry> CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Long> REQUESTED = new ConcurrentHashMap<>();
    private static final long MIN_TICKS_BETWEEN_REFRESHES = 40;

    private MapFeed() {}

    /** The last snapshot for {@code mtrDimension} (empty until the first refresh lands), asking for a new one when it is stale. */
    public static NetworkGeometry get(String mtrDimension, long gameTime) {
        Long last = REQUESTED.get(mtrDimension);
        if (last == null || gameTime - last >= MIN_TICKS_BETWEEN_REFRESHES || gameTime < last) {
            REQUESTED.put(mtrDimension, gameTime);
            MtrNetwork.runOnSimulator(mtrDimension, sim -> CACHE.put(mtrDimension, read(sim)));
        }
        return CACHE.getOrDefault(mtrDimension, NetworkGeometry.EMPTY);
    }

    public static void clear() { CACHE.clear(); REQUESTED.clear(); }

    static NetworkGeometry read(Simulator sim) {
        List<NetworkGeometry.Area> depots = new ArrayList<>();
        for (Depot d : sim.depots) depots.add(new NetworkGeometry.Area(d.getId(), (int) d.getMinX(), (int) d.getMinZ(), (int) d.getMaxX(), (int) d.getMaxZ()));
        List<NetworkGeometry.Area> stations = new ArrayList<>();
        for (Station s : sim.stations) stations.add(new NetworkGeometry.Area(s.getId(), (int) s.getMinX(), (int) s.getMinZ(), (int) s.getMaxX(), (int) s.getMaxZ()));
        List<NetworkGeometry.Line> lines = new ArrayList<>();
        for (Route r : sim.routes) {
            List<Integer> xz = new ArrayList<>();
            long lastStation = Long.MIN_VALUE;
            for (RoutePlatformData rpd : r.getRoutePlatforms()) {
                var platform = rpd.getPlatform();
                if (platform == null || platform.area == null || platform.area.getId() == lastStation) continue;
                lastStation = platform.area.getId();
                Position c = platform.area.getCenter();
                xz.add((int) c.getX());
                xz.add((int) c.getZ());
            }
            if (xz.size() >= 4) lines.add(new NetworkGeometry.Line(r.getId(), r.getColor() & 0xFFFFFF, xz.stream().mapToInt(Integer::intValue).toArray()));
        }
        return new NetworkGeometry(List.copyOf(depots), List.copyOf(stations), List.copyOf(lines));
    }
}
