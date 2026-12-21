package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.core.geo.ClaimGeometry;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.mtr.core.data.Depot;
import org.mtr.core.data.Route;
import org.mtr.core.data.Siding;
import org.mtr.core.simulation.Simulator;

/**
 * Read-only view of MTR's network. MTR's data belongs to the thread that ticks its simulator (in MTR 4.0.5 observed to
 * be the Minecraft server thread, which is also where commands run, so reads are then direct). From any other thread a
 * read is queued with {@link Simulator#run} and the caller waits briefly for an immutable snapshot. Never block the
 * simulator's own thread waiting for itself.
 */
public final class MtrNetwork {
    private static final Map<String, Simulator> SIMULATORS = new ConcurrentHashMap<>();
    private static final Map<String, Thread> SIM_THREADS = new ConcurrentHashMap<>();
    private static final long TIMEOUT_MS = 3_000;

    private MtrNetwork() {}

    public record DepotInfo(AssetRef ref, String hexId, String name, List<SidingInfo> sidings) {}
    public record RouteInfo(AssetRef ref, String hexId, String name) {}
    public record SidingInfo(long id, int ordinal, long[] departures) {}
    /** A scheduled departure with its next occurrence relative to the MTR clock. */
    public record Upcoming(long sidingId, int sidingOrdinal, int index, long inMillis, String route, String destination) {
        public Upcoming(long sidingId, int sidingOrdinal, int index, long inMillis) { this(sidingId, sidingOrdinal, index, inMillis, "", ""); }
    }

    /** Called from the simulator's own thread. */
    public static void capture(Simulator sim) {
        SIMULATORS.put(sim.dimension, sim);
        SIM_THREADS.put(sim.dimension, Thread.currentThread());
    }

    /** Minecraft dimension id ("minecraft:overworld") as MTR names it ("minecraft/overworld"). */
    public static String dimensionId(String minecraftId) { return minecraftId.replace(':', '/'); }

    public static boolean isAvailable(String dimension) { return SIMULATORS.containsKey(dimension); }

    public static java.util.List<String> dimensions() { return java.util.List.copyOf(SIMULATORS.keySet()); }


    /** The id of the station a platform belongs to, or null (unknown dimension or platform not in a station). */
    public static Long stationOfPlatform(String dimension, long platformId) {
        return query(dimension, sim -> {
            for (var p : sim.platforms) if (p.getId() == platformId && p.area != null) return p.area.getId();
            return null;
        }).orElse(null);
    }

    /** Does MTR already know this depot, route or station? */
    public static boolean exists(AssetRef asset) {
        return query(asset.dimension(), sim -> existsOn(sim, asset)).orElse(true);
    }

    /** As {@link #exists} for code already running on the simulator thread. */
    public static boolean existsOn(Simulator sim, AssetRef asset) {
        return switch (asset.kind()) {
            case DEPOT -> sim.depots.stream().anyMatch(d -> d.getId() == asset.mtrId());
            case ROUTE -> sim.routes.stream().anyMatch(r -> r.getId() == asset.mtrId());
            case STATION -> sim.stations.stream().anyMatch(s -> s.getId() == asset.mtrId());
        };
    }

    /** The simulator MTR is running for a dimension, or null. Read its data only on its own thread. */
    public static Simulator simulator(String dimension) { return SIMULATORS.get(dimension); }

    public static boolean onSimulatorThread(String dimension) { return Thread.currentThread() == SIM_THREADS.get(dimension); }

    /** On the simulator thread: the time of day of this departure now, or -1 if the siding or index no longer exists. */
    public static long departureTimeOn(Simulator sim, long sidingId, int index) {
        for (Depot d : sim.depots) for (Siding s : d.savedRails) if (s.getId() == sidingId) {
            long[] deps = DataAccess.departuresOf(s);
            return index >= 0 && index < deps.length ? deps[index] : -1;
        }
        return -1;
    }

    /** Milliseconds until this departure next occurs, or -1 if the siding or index no longer exists (a control left over from an old timetable). */
    public static long untilDeparture(String dimension, long sidingId, int index) {
        return query(dimension, sim -> {
            long t = departureTimeOn(sim, sidingId, index);
            return t < 0 ? -1L : Math.floorMod(t - sim.getCurrentMillis(), sim.getGameMillisPerDay());
        }).orElse(-1L);
    }

    /** How long ago this departure was scheduled to leave, on MTR's clock, or -1 if it cannot be told (unknown siding or index, or a gap of half a day or more, which would mean it is not a late start). */
    public static long lateBy(String dimension, long sidingId, int index) {
        return query(dimension, sim -> {
            long t = departureTimeOn(sim, sidingId, index);
            if (t < 0) return -1L;
            long perDay = sim.getGameMillisPerDay(), late = Math.floorMod(sim.getCurrentMillis() - t, perDay);
            return late >= perDay / 2 ? -1L : late;
        }).orElse(-1L);
    }

    /** Which occurrence a control requested now is for, or null if MTR cannot be asked (the control then stays unpinned). */
    public static io.github.alexpitcher.railwaylink.core.cancel.Pins.Pin pinFor(String dimension, long sidingId, int index) {
        return query(dimension, sim -> {
            long t = departureTimeOn(sim, sidingId, index);
            if (t < 0) return null;
            long perDay = sim.getGameMillisPerDay(), now = sim.getCurrentMillis();
            return new io.github.alexpitcher.railwaylink.core.cancel.Pins.Pin(now + Math.floorMod(t - now, perDay), t);
        }).orElse(null);
    }

    /** Forgets every simulator reference: a new server must not read the previous one's data. MTR re-registers its simulators as they run. */
    public static void reset() { SIMULATORS.clear(); SIM_THREADS.clear(); }

    /** The id of the depot whose sidings include {@code sidingId}, or null (unknown dimension, or a siding with no depot). */
    public static Long depotOfSiding(String dimension, long sidingId) {
        return query(dimension, sim -> {
            for (Depot d : sim.depots) for (Siding s : d.savedRails) if (s.getId() == sidingId) return d.getId();
            return null;
        }).orElse(null);
    }

    /**
     * Runs {@code task} on MTR's simulator thread for a dimension without waiting for it: immediately if the caller already is
     * that thread, otherwise queued. Quietly does nothing while MTR has no simulator for the dimension.
     */
    public static void runOnSimulator(String dimension, java.util.function.Consumer<Simulator> task) {
        Simulator sim = SIMULATORS.get(dimension);
        if (sim == null) return;
        Runnable job = () -> {
            try { task.accept(sim); } catch (Throwable t) { org.apache.logging.log4j.LogManager.getLogger("RailwayLink").error("MTR task for {} failed", dimension, t); }
        };
        if (Thread.currentThread() == SIM_THREADS.get(dimension)) job.run(); else sim.run(job);
    }

    public static List<DepotInfo> depots(String dimension) { return query(dimension, sim -> {
        List<DepotInfo> out = new ArrayList<>();
        for (Depot d : sim.depots) out.add(depotInfo(sim, d));
        out.sort(Comparator.comparing(DepotInfo::name).thenComparing(DepotInfo::hexId));
        return out;
    }).orElse(List.of()); }

    public record StationInfo(AssetRef ref, String hexId, String name) {}

    public static List<StationInfo> stations(String dimension) { return query(dimension, sim -> {
        List<StationInfo> out = new ArrayList<>();
        for (org.mtr.core.data.Station s : sim.stations) out.add(new StationInfo(new AssetRef(AssetRef.Kind.STATION, dimension, s.getId()), s.getHexId(), s.getName()));
        out.sort(Comparator.comparing(StationInfo::name).thenComparing(StationInfo::hexId));
        return out;
    }).orElse(List.of()); }

    /** One platform of a station: its MTR name and the routes (by name) that stop there. */
    public record PlatformInfo(String name, List<String> routes, List<String> routeHexes) {}

    /** The platforms of a station read from live MTR data, by name, at most {@code limit}. Empty when the station or dimension is unknown. */
    public static List<PlatformInfo> platformsOf(String dimension, long stationId, int limit) {
        return query(dimension, sim -> {
            List<PlatformInfo> out = new ArrayList<>();
            for (var p : sim.platforms) {
                if (p.area == null || p.area.getId() != stationId) continue;
                java.util.TreeSet<String> routes = new java.util.TreeSet<>();
                java.util.TreeSet<String> hexes = new java.util.TreeSet<>();   // the stable identity; names can repeat and change
                for (Route r : sim.routes) for (var rp : r.getRoutePlatforms()) if (rp.platform != null && rp.platform.getId() == p.getId()) { routes.add(r.getName()); hexes.add(r.getHexId()); }
                out.add(new PlatformInfo(p.getName(), List.copyOf(routes), List.copyOf(hexes)));
            }
            out.sort(Comparator.comparing(PlatformInfo::name));
            return out.size() > limit ? out.subList(0, limit) : out;
        }).orElse(List.of());
    }

    /** A running vehicle's own route (MTR says which), whether it stands at a platform with its doors open, and what to call it. */
    public record RunningVehicle(long depotId, long sidingId, long vehicleId, long routeId, boolean atPlatformDoorsOpen, long departureIndex) {}

    public static List<RunningVehicle> runningVehicles(String dimension) {
        return query(dimension, sim -> {
            List<RunningVehicle> out = new ArrayList<>();
            for (Depot d : sim.depots) for (Siding s : d.savedRails) for (var v : DataAccess.vehiclesOf(s)) {
                if (!v.getIsOnRoute()) continue;
                var x = v.vehicleExtraData;
                out.add(new RunningVehicle(d.getId(), s.getId(), v.getId(), x.getThisRouteId(), !v.isMoving() && x.getThisPlatformId() != 0 && x.getDoorMultiplier() != 0, v.getDepartureIndex()));
            }
            return out;
        }).orElse(List.of());
    }

    /** One call of one route at one station, as MTR has it right now: which platform (its name) the route uses there. {@code nth} numbers repeat calls at the same station. */
    public record RouteCall(long routeId, String routeName, long stationId, String stationName, int nth, String platform) {}

    public static List<RouteCall> routeCalls(String dimension) {
        return query(dimension, sim -> {
            List<RouteCall> out = new ArrayList<>();
            for (Route r : sim.routes) {
                java.util.Map<Long, Integer> seen = new java.util.HashMap<>();
                for (var rp : r.getRoutePlatforms()) {
                    if (rp.platform == null || rp.platform.area == null) continue;
                    long st = rp.platform.area.getId();
                    int nth = seen.merge(st, 1, Integer::sum) - 1;
                    out.add(new RouteCall(r.getId(), r.getName(), st, rp.platform.area.getName(), nth, rp.platform.getName()));
                }
            }
            return out;
        }).orElse(List.of());
    }

    /** One depot with the routes it runs and its sidings: what decides which route a departure of it can be. */
    public record DepotRoutes(long depotId, List<Long> routeIds, List<Long> sidingIds) {}

    public static List<DepotRoutes> depotRoutes(String dimension) {
        return query(dimension, sim -> {
            List<DepotRoutes> out = new ArrayList<>();
            for (Depot d : sim.depots) {
                List<Long> routes = new ArrayList<>(), sidings = new ArrayList<>();
                for (long r : d.getRouteIds()) routes.add(r);
                for (Siding s : d.savedRails) sidings.add(s.getId());
                out.add(new DepotRoutes(d.getId(), List.copyOf(routes), List.copyOf(sidings)));
            }
            return out;
        }).orElse(List.of());
    }

    /** Every station's area in a dimension, for picking the station a block stands in. */
    public static List<io.github.alexpitcher.railwaylink.core.bind.StationPick.Area> stationAreas(String dimension) {
        return query(dimension, sim -> {
            List<io.github.alexpitcher.railwaylink.core.bind.StationPick.Area> out = new ArrayList<>();
            for (var st : sim.stations) out.add(new io.github.alexpitcher.railwaylink.core.bind.StationPick.Area(st.getId(), st.getName(), (int) st.getMinX(), (int) st.getMinZ(), (int) st.getMaxX(), (int) st.getMaxZ()));
            return out;
        }).orElse(List.of());
    }

    /** Ids of the stations whose area, grown by {@code margin} blocks, contains the block column (x, z): a crossing "inside or next to" a station. */
    public static List<Long> stationsNear(String dimension, int x, int z, int margin) {
        return query(dimension, sim -> {
            List<Long> out = new ArrayList<>();
            for (var st : sim.stations) if (x >= st.getMinX() - margin && x <= st.getMaxX() + margin && z >= st.getMinZ() - margin && z <= st.getMaxZ() + margin) out.add(st.getId());
            return out;
        }).orElse(List.of());
    }

    /** Ids of every siding whose depot runs at least one route calling at the station (unlike {@link #depotServesStation}, partial service counts). */
    public static List<Long> sidingsCallingAt(String dimension, long stationId) {
        return query(dimension, sim -> {
            List<Long> out = new ArrayList<>();
            for (Depot d : sim.depots) {
                boolean calls = false;
                for (long routeId : d.getRouteIds()) for (Route r : sim.routes) {
                    if (r.getId() != routeId) continue;
                    for (var rp : r.getRoutePlatforms()) if (rp.platform != null && rp.platform.area != null && rp.platform.area.getId() == stationId) calls = true;
                }
                if (calls) for (Siding s : d.savedRails) out.add(s.getId());
            }
            return out;
        }).orElse(List.of());
    }

    /**
     * True when the depot has routes and EVERY one of them has a platform of this station in its stopping pattern (read from live MTR
     * data). A depot-wide right is only safe when no departure of the depot can be a service that never calls at the station; MTR does
     * not tell us which route a given departure index belongs to, so a depot that also runs other services does not qualify.
     */
    public static boolean depotServesStation(String dimension, long depotId, long stationId) {
        return query(dimension, sim -> {
            for (Depot d : sim.depots) {
                if (d.getId() != depotId) continue;
                if (d.getRouteIds().isEmpty()) return false;
                for (long routeId : d.getRouteIds()) {
                    boolean serves = false;
                    for (Route r : sim.routes) {
                        if (r.getId() != routeId) continue;
                        for (var rp : r.getRoutePlatforms()) {
                            var p = rp.platform;
                            if (p != null && p.area != null && p.area.getId() == stationId) serves = true;
                        }
                    }
                    if (!serves) return false;
                }
                return true;
            }
            return false;
        }).orElse(false);
    }


    /** The depots that run a route and the stations it stops at, read from live MTR data: what a company needs to actually run that route. */
    public static List<AssetRef> relatedToRoute(String dimension, long routeId) {
        return query(dimension, sim -> {
            List<AssetRef> out = new ArrayList<>();
            for (Depot d : sim.depots) if (d.getRouteIds().contains(routeId)) out.add(new AssetRef(AssetRef.Kind.DEPOT, dimension, d.getId()));
            java.util.Set<Long> seen = new java.util.HashSet<>();
            for (Route r : sim.routes) {
                if (r.getId() != routeId) continue;
                for (var rp : r.getRoutePlatforms()) if (rp.platform != null && rp.platform.area != null && seen.add(rp.platform.area.getId())) out.add(new AssetRef(AssetRef.Kind.STATION, dimension, rp.platform.area.getId()));
            }
            return out;
        }).orElse(List.of());
    }

    /** The stopping points (x, z of each platform's middle) of a route in order, from live MTR data; empty when unknown. */
    public static List<int[]> routeStops(String dimension, long routeId, int limit) {
        return query(dimension, sim -> {
            List<int[]> out = new ArrayList<>();
            for (Route r : sim.routes) {
                if (r.getId() != routeId) continue;
                for (var rp : r.getRoutePlatforms()) {
                    if (rp.platform == null || out.size() >= limit) continue;
                    var mid = rp.platform.getMidPosition();
                    out.add(new int[] {(int) mid.getX(), (int) mid.getZ()});
                }
            }
            return out;
        }).orElse(List.of());
    }

    /** Names of the stations a route calls at, in order, from live MTR data (consecutive repeats collapsed); empty when unknown. */
    public static List<String> routeStopNames(String dimension, long routeId, int limit) {
        return query(dimension, sim -> {
            List<String> out = new ArrayList<>();
            for (Route r : sim.routes) {
                if (r.getId() != routeId) continue;
                for (var rp : r.getRoutePlatforms()) {
                    if (rp.platform == null || rp.platform.area == null || out.size() >= limit) continue;
                    String n = rp.platform.area.getName();
                    if (n != null && (out.isEmpty() || !out.get(out.size() - 1).equals(n))) out.add(n);
                }
            }
            return out;
        }).orElse(List.of());
    }

    /** The middle (x, z) of a station or depot from live MTR data, or null when MTR does not know it. Used for deciding which country something lies in. */
    public static int[] centreOf(AssetRef.Kind kind, String dimension, long id) {
        return query(dimension, sim -> {
            org.mtr.core.data.AreaBase<?, ?> area = null;
            if (kind == AssetRef.Kind.STATION) { for (var s : sim.stations) if (s.getId() == id) { area = s; break; } }
            else if (kind == AssetRef.Kind.DEPOT) { for (var d : sim.depots) if (d.getId() == id) { area = d; break; } }
            if (area == null || area.getCenter() == null) return null;
            return new int[] {(int) area.getCenter().getX(), (int) area.getCenter().getZ()};
        }).orElse(null);
    }

    /**
     * The whole footprint of an asset for territorial checks (see {@link ClaimGeometry.Geometry}): the full rectangle of a station or depot, the lines between a
     * route's stops, a rail's real curve cut into pieces about a block long. Empty when MTR cannot be asked or the asset is not (completely) known, e.g. a route
     * with a platform MTR no longer has.
     */
    public static java.util.Optional<ClaimGeometry.Geometry> claimGeometry(AssetRef.Kind kind, String dimension, long id) {
        return query(dimension, sim -> {
            List<int[]> boxes = new ArrayList<>();
            List<double[]> segments = new ArrayList<>();
            switch (kind) {
                case STATION, DEPOT -> {
                    org.mtr.core.data.AreaBase<?, ?> area = null;
                    if (kind == AssetRef.Kind.STATION) { for (var s : sim.stations) if (s.getId() == id) { area = s; break; } }
                    else { for (var d : sim.depots) if (d.getId() == id) { area = d; break; } }
                    if (area == null) return null;
                    boxes.add(new int[] {(int) area.getMinX(), (int) area.getMinZ(), (int) area.getMaxX(), (int) area.getMaxZ()});
                }
                case ROUTE -> {
                    Route found = null;
                    for (Route r : sim.routes) if (r.getId() == id) { found = r; break; }
                    if (found == null || found.getRoutePlatforms().isEmpty()) return null;
                    double[] prev = null;
                    for (var rp : found.getRoutePlatforms()) {
                        if (rp.platform == null) return null;
                        var mid = rp.platform.getMidPosition();
                        double[] cur = {mid.getX(), mid.getZ()};
                        segments.add(new double[] {cur[0], cur[1], cur[0], cur[1]});   // a stop alone still counts when it is the only one
                        if (prev != null) segments.add(new double[] {prev[0], prev[1], cur[0], cur[1]});
                        prev = cur;
                    }
                }
            }
            var g = new ClaimGeometry.Geometry(boxes, segments);
            return g.isEmpty() ? null : g;
        });
    }

    public record TrainInfo(int sidingOrdinal, long sidingId, long vehicleId, long departureIndex, boolean onRoute, boolean moving, String route, String at, String next, boolean hasPosition, int x, int z) {}

    /** Live vehicles of a depot, straight from MTR's simulation (nothing is cached or invented). */
    public static List<TrainInfo> trains(String dimension, long depotId) { return query(dimension, sim -> {
        List<TrainInfo> out = new ArrayList<>();
        for (Depot d : sim.depots) {
            if (d.getId() != depotId) continue;
            List<Siding> sidings = new ArrayList<>(d.savedRails);
            sidings.sort(Comparator.comparingLong(Siding::getId));
            for (int i = 0; i < sidings.size(); i++) for (var v : DataAccess.vehiclesOf(sidings.get(i))) {
                var x = v.vehicleExtraData;
                var head = v.getIsOnRoute() ? v.getHeadPosition() : null;   // MTR's own position of the front of the train; absent while parked
                out.add(new TrainInfo(i + 1, sidings.get(i).getId(), v.getId(), v.getDepartureIndex(), v.getIsOnRoute(), v.isMoving(), x.getThisRouteName(), x.getThisStationName(), x.getNextStationName(),
                        head != null, head == null ? 0 : (int) Math.floor(head.x), head == null ? 0 : (int) Math.floor(head.z)));
            }
        }
        return out;
    }).orElse(List.of()); }

    /** Number of live vehicles in a depot's sidings, or -1 if MTR has no data for the dimension. */
    public static int vehicleCount(String dimension, long depotId) {
        return query(dimension, sim -> {
            int n = 0;
            for (Depot d : sim.depots) if (d.getId() == depotId) for (Siding s : d.savedRails) n += DataAccess.vehiclesOf(s).size();
            return n;
        }).orElse(-1);
    }

    /** Ids of the live vehicles of a depot; used to tell "the vehicles I cleared are gone" from "a new one has since spawned". */
    public static java.util.Set<Long> vehicleIds(String dimension, long depotId) {
        return query(dimension, sim -> {
            java.util.Set<Long> ids = new java.util.TreeSet<>();
            for (Depot d : sim.depots) if (d.getId() == depotId) for (Siding s : d.savedRails) for (var v : DataAccess.vehiclesOf(s)) ids.add(v.getId());
            return ids;
        }).orElse(java.util.Set.of());
    }

    /** MTR's own generation status for a depot (NONE, SUCCESSFUL, NO_SIDINGS, TWO_PLATFORMS_REQUIRED, PATH_NOT_FOUND), or null. */
    public static String generationStatus(String dimension, long depotId) {
        return query(dimension, sim -> {
            for (Depot d : sim.depots) if (d.getId() == depotId) return d.getLastGeneratedStatus().name();
            return null;
        }).orElse(null);
    }

    private static void confirm(Simulator sim, long depotId, io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type type, String detail) {
        int vehicles = 0;
        for (Depot d : sim.depots) if (d.getId() == depotId) for (Siding s : d.savedRails) vehicles += DataAccess.vehiclesOf(s).size();
        Events.publish(io.github.alexpitcher.railwaylink.core.event.ServiceEvent.of(type, io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Status.CONFIRMED,
                sim.dimension, "depot:" + Long.toHexString(depotId), -1, -1, Events.ownerOf(new AssetRef(AssetRef.Kind.DEPOT, sim.dimension, depotId)), null, detail + " (" + vehicles + " vehicle(s) now)"));
    }

    /**
     * MTR's own depot operation (the one its dashboard buttons and web API run), queued on the simulator thread. Returns
     * immediately; generation in particular continues in MTR in the background, so read {@link #generationStatus} for the result.
     */
    public static void depotOperation(String dimension, long depotId, io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp op) {
        runOnSimulator(dimension, sim -> {
            var req = new org.mtr.core.operation.DepotOperationByIds();
            req.addDepotId(depotId);
            switch (op) {
                case GENERATE -> req.generate(sim);
                case CLEAR -> { req.clear(sim); confirm(sim, depotId, io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.DEPOT_CLEARED, "all vehicles removed"); }
                case DEPLOY -> { req.instantDeploy(sim); confirm(sim, depotId, io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.DEPOT_DEPLOYED, "vehicles placed on route"); }
            }
        });
    }

    public record Outcome(boolean applied, String detail) {}

    /**
     * Runs a depot operation and reports what MTR's own state shows afterwards, instead of assuming it worked: refuses when MTR has no
     * simulator for the dimension or no longer has the depot; clear must leave no vehicle, deploy must put some on the line, generate must
     * leave the depot generating or generated. Events are published only for what was verified. The callback runs on the simulator thread.
     */
    public static void depotOperationChecked(String dimension, long depotId, io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp op, java.util.function.Consumer<Outcome> done) {
        if (SIMULATORS.get(dimension) == null) { done.accept(new Outcome(false, "MTR has no simulator for " + dimension)); return; }
        runOnSimulator(dimension, sim -> {
            Depot depot = null;
            for (Depot d : sim.depots) if (d.getId() == depotId) depot = d;
            if (depot == null) { done.accept(new Outcome(false, "the depot no longer exists")); return; }
            var req = new org.mtr.core.operation.DepotOperationByIds();
            req.addDepotId(depotId);
            switch (op) {
                case GENERATE -> req.generate(sim);
                case CLEAR -> req.clear(sim);
                case DEPLOY -> req.instantDeploy(sim);
            }
            int vehicles = 0;
            for (Siding s : depot.savedRails) vehicles += DataAccess.vehiclesOf(s).size();
            switch (op) {
                case CLEAR -> {
                    if (vehicles != 0) { done.accept(new Outcome(false, vehicles + " vehicle(s) remain after clearing")); return; }
                    confirm(sim, depotId, io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.DEPOT_CLEARED, "all vehicles removed");
                    done.accept(new Outcome(true, "all vehicles removed"));
                }
                case DEPLOY -> {
                    if (vehicles == 0) { done.accept(new Outcome(false, "no vehicles were placed on the line (does the depot have generated departures?)")); return; }
                    confirm(sim, depotId, io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.DEPOT_DEPLOYED, "vehicles placed on route");
                    done.accept(new Outcome(true, vehicles + " vehicle(s) placed on the line"));
                }
                case GENERATE -> done.accept(new Outcome(true, "generation requested; status " + depot.getLastGeneratedStatus().name()));
            }
        });
    }

    /**
     * Removes one running vehicle (identified as {@code trains} lists it: siding ordinal and departure index) from MTR's siding on the
     * simulator thread. The departure is not re-run; the next scheduled one starts normally. The number removed goes to {@code done}.
     */
    public static void withdrawVehicle(String dimension, long depotId, int sidingOrdinal, long departureIndex, String actor, java.util.function.IntConsumer done) {
        runOnSimulator(dimension, sim -> {
            int removed = 0;
            for (Depot d : sim.depots) {
                if (d.getId() != depotId) continue;
                List<Siding> sidings = new ArrayList<>(d.savedRails);
                sidings.sort(Comparator.comparingLong(Siding::getId));
                if (sidingOrdinal < 1 || sidingOrdinal > sidings.size()) break;
                var vehicles = DataAccess.vehiclesOf(sidings.get(sidingOrdinal - 1));
                var it = vehicles.iterator();
                while (it.hasNext()) {
                    var v = it.next();
                    if (v.getDepartureIndex() == departureIndex && v.getIsOnRoute()) { it.remove(); removed++; }
                }
            }
            if (removed > 0) Events.publish(io.github.alexpitcher.railwaylink.core.event.ServiceEvent.of(io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.TRAIN_WITHDRAWN,
                    io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Status.CONFIRMED, dimension, "depot:" + Long.toHexString(depotId), -1, (int) departureIndex,
                    Events.ownerOf(new AssetRef(AssetRef.Kind.DEPOT, dimension, depotId)), actor, "vehicle removed from service"));
            done.accept(removed);
        });
    }

    /**
     * Removes exactly one running vehicle, named by its stable siding id and MTR vehicle id, checked again on the simulator thread:
     * a siding reorder, a regeneration or a replacement vehicle at the same departure index cannot retarget it. Zero is passed to
     * {@code done} when that vehicle is no longer there.
     */
    public static void withdrawVehicleById(String dimension, long depotId, long sidingId, long vehicleId, String actor, java.util.function.IntConsumer done) {
        runOnSimulator(dimension, sim -> {
            int removed = 0;
            long index = -1;
            for (Depot d : sim.depots) {
                if (d.getId() != depotId) continue;
                for (Siding s : d.savedRails) {
                    if (s.getId() != sidingId) continue;
                    var it = DataAccess.vehiclesOf(s).iterator();
                    while (it.hasNext()) {
                        var v = it.next();
                        if (v.getId() == vehicleId && v.getIsOnRoute()) { index = v.getDepartureIndex(); it.remove(); removed++; break; }
                    }
                }
            }
            if (removed > 0) Events.publish(io.github.alexpitcher.railwaylink.core.event.ServiceEvent.of(io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.TRAIN_WITHDRAWN,
                    io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Status.CONFIRMED, dimension, "depot:" + Long.toHexString(depotId), -1, (int) index,
                    Events.ownerOf(new AssetRef(AssetRef.Kind.DEPOT, dimension, depotId)), actor, "vehicle removed from service"));
            done.accept(removed);
        });
    }

    /** Dwell time (ms) of the first platform of a station, or -1 when the station or its platforms are unknown. */
    public static long stationDwellMillis(String dimension, long stationId) {
        return query(dimension, sim -> {
            for (var p : sim.platforms) if (p.area != null && p.area.getId() == stationId) return p.getDwellTime();
            return -1L;
        }).orElse(-1L);
    }

    /**
     * Sets the dwell time of every platform of a station through MTR's own update path (the same one the dashboard uses), so
     * MTR persists it and tells clients. Queued on the simulator thread; the count of platforms is passed to {@code done}.
     */
    public static void setStationDwell(String dimension, long stationId, long millis, java.util.function.IntConsumer done) {
        runOnSimulator(dimension, sim -> {
            var req = new org.mtr.core.operation.UpdateDataRequest(sim);
            int n = 0;
            for (var p : new ArrayList<>(sim.platforms)) {
                if (p.area == null || p.area.getId() != stationId) continue;
                var copy = new org.mtr.core.data.Platform(new org.mtr.core.serializer.JsonReader(org.mtr.core.tool.Utilities.getJsonObjectFromData(p)), sim);
                copy.setDwellTime(millis);
                req.addPlatform(copy);
                n++;
            }
            if (n > 0) {
                req.update();
                Events.publish(io.github.alexpitcher.railwaylink.core.event.ServiceEvent.of(io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.STATION_DWELL_CHANGED,
                        io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Status.CONFIRMED, dimension, "station:" + Long.toHexString(stationId), -1, -1,
                        Events.ownerOf(new AssetRef(AssetRef.Kind.STATION, dimension, stationId)), null, n + " platform(s) now " + millis / 1000 + " s"));
            }
            done.accept(n);
        });
    }

    public static List<RouteInfo> routes(String dimension) { return query(dimension, sim -> {
        List<RouteInfo> out = new ArrayList<>();
        for (Route r : sim.routes) out.add(new RouteInfo(new AssetRef(AssetRef.Kind.ROUTE, dimension, r.getId()), r.getHexId(), r.getName()));
        out.sort(Comparator.comparing(RouteInfo::name).thenComparing(RouteInfo::hexId));
        return out;
    }).orElse(List.of()); }

    /** MTR's own arrival predictions for a station's platforms (the data its PIDS uses), soonest first. */
    public static List<io.github.alexpitcher.railwaylink.core.board.Board.Arrival> arrivals(String dimension, long stationId, int max) {
        return arrivalsFor(dimension, List.of(stationId), max).getOrDefault(stationId, List.of());
    }

    /**
     * Predictions for several stations read in one simulator pass, so every time shares one basis (seconds from the same MTR "now").
     * {@code secondsAway} is the departure, {@code arrivalSeconds} the arrival; they differ by the dwell.
     */
    public static java.util.Map<Long, List<io.github.alexpitcher.railwaylink.core.board.Board.Arrival>> arrivalsFor(String dimension, java.util.Collection<Long> stationIds, int max) {
        return query(dimension, sim -> {
            var result = new java.util.HashMap<Long, List<io.github.alexpitcher.railwaylink.core.board.Board.Arrival>>();
            for (long stationId : stationIds) {
                var platformIds = new org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongArrayList();
                for (var p : sim.platforms) if (p.area != null && p.area.getId() == stationId) platformIds.add(p.getId());
                if (platformIds.isEmpty()) { result.put(stationId, List.of()); continue; }
                var response = new org.mtr.core.operation.ArrivalsRequest(new org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongImmutableList(platformIds), max, max).getArrivals(sim);
                long now = response.getCurrentTime();
                List<io.github.alexpitcher.railwaylink.core.board.Board.Arrival> out = new ArrayList<>();
                for (var a : response.getArrivals()) {
                    out.add(new io.github.alexpitcher.railwaylink.core.board.Board.Arrival(a.getRouteNumber(), a.getRouteName(), a.getDestination(), a.getPlatformName(),
                            (a.getDeparture() - now) / 1000, a.getRealtime(), a.getIsTerminating(), (a.getArrival() - now) / 1000, a.getRouteId(), a.getPlatformId(), a.getDepartureIndex()));
                }
                result.put(stationId, out);
            }
            return result;
        }).orElse(new java.util.HashMap<>());
    }

    /** Next departures across a depot's sidings, soonest first. */
    public static List<Upcoming> upcoming(String dimension, long depotId, int limit) { return query(dimension, sim -> {
        for (Depot d : sim.depots) {
            if (d.getId() != depotId) continue;
            long perDay = sim.getGameMillisPerDay();
            long now = sim.getCurrentMillis();
            List<Upcoming> out = new ArrayList<>();
            // MTR does not say which route a departure that has not started will run. When the depot serves exactly one route, every one of its
            // departures is that route, so it is named; with several routes nothing is guessed and the route stays blank.
            String routeName = "", destination = "";
            if (d.routes.size() == 1) {
                var only = d.routes.get(0);
                routeName = only.getName() == null ? "" : only.getName();
                destination = only.getRoutePlatforms().isEmpty() ? "" : String.valueOf(only.getDestination(0));
                if (destination.equals("null")) destination = "";
            }
            for (SidingInfo s : depotInfo(sim, d).sidings()) {
                for (int i = 0; i < s.departures().length; i++) {
                    out.add(new Upcoming(s.id(), s.ordinal(), i, Math.floorMod(s.departures()[i] - now, perDay), routeName, destination));
                }
            }
            out.sort(Comparator.comparingLong(Upcoming::inMillis));
            return out.size() > limit ? List.copyOf(out.subList(0, limit)) : List.copyOf(out);
        }
        return List.<Upcoming>of();
    }).orElse(List.of()); }

    private static DepotInfo depotInfo(Simulator sim, Depot d) {
        List<Siding> sidings = new ArrayList<>(d.savedRails);
        sidings.sort(Comparator.comparingLong(Siding::getId));
        List<SidingInfo> infos = new ArrayList<>();
        for (int i = 0; i < sidings.size(); i++) infos.add(new SidingInfo(sidings.get(i).getId(), i + 1, DataAccess.departuresOf(sidings.get(i))));
        return new DepotInfo(new AssetRef(AssetRef.Kind.DEPOT, sim.dimension, d.getId()), d.getHexId(), d.getName(), List.copyOf(infos));
    }

    private static <T> Optional<T> query(String dimension, java.util.function.Function<Simulator, T> read) {
        Simulator sim = SIMULATORS.get(dimension);
        if (sim == null) return Optional.empty();
        if (Thread.currentThread() == SIM_THREADS.get(dimension)) return Optional.ofNullable(read.apply(sim));
        CompletableFuture<T> f = new CompletableFuture<>();
        sim.run(() -> { try { f.complete(read.apply(sim)); } catch (Throwable t) { f.completeExceptionally(t); } });
        try {
            return Optional.ofNullable(f.get(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (TimeoutException | java.util.concurrent.ExecutionException e) {
            org.apache.logging.log4j.LogManager.getLogger("RailwayLink").error("MTR query for {} failed", dimension, e);
            return Optional.empty();
        }
    }
}
