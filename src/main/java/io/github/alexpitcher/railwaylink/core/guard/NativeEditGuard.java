package io.github.alexpitcher.railwaylink.core.guard;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Operator;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongFunction;

/**
 * Decides whether a player's native MTR edit (the dashboard's save/delete, depot generate/clear/deploy) may touch the
 * depots, routes and sidings it names. Pure Java: the MTR hook feeds it the packet's JSON.
 *
 * <p>Policy: a server administrator (permission 2) may do anything; a member of the operator that owns an asset may edit
 * it; an asset nobody owns (legacy data, or not yet assigned) stays editable by anyone who could already edit it in MTR;
 * an asset owned by another operator is refused. Sidings belong to their depot. Rails, lifts and
 * signals are not operator-owned in this model and are never refused by this guard. Stations are owned by their station operator; a platform belongs to its station.
 */
public final class NativeEditGuard {
    private NativeEditGuard() {}

    /** The ids a request names. */
    /** A route entry of an update and the platforms it stops at. */
    public record RouteUse(long routeId, Set<Long> platforms) {}

    public record Touched(Set<Long> depots, Set<Long> routes, Set<Long> sidings, Set<Long> stations, Set<Long> platforms, List<RouteUse> routeUses, Set<Long> rails, Set<String> railHex, List<long[]> railPairs, List<long[]> nodes) {
        public Touched(Set<Long> depots, Set<Long> routes, Set<Long> sidings, Set<Long> stations, Set<Long> platforms, List<RouteUse> routeUses) { this(depots, routes, sidings, stations, platforms, routeUses, new LinkedHashSet<>(), new LinkedHashSet<>(), List.of(), List.of()); }
        /** The same request with the rail ids the MTR side resolved from hex ids, position pairs and nodes. */
        public Touched withRails(Set<Long> resolved) { return new Touched(depots, routes, sidings, stations, platforms, routeUses, resolved, railHex, railPairs, nodes); }
        public Touched(Set<Long> depots, Set<Long> routes, Set<Long> sidings, Set<Long> stations, Set<Long> platforms) { this(depots, routes, sidings, stations, platforms, List.of()); }
        public Touched(Set<Long> depots, Set<Long> routes, Set<Long> sidings) { this(depots, routes, sidings, new LinkedHashSet<>(), new LinkedHashSet<>()); }
        public boolean isEmpty() { return depots.isEmpty() && routes.isEmpty() && sidings.isEmpty() && stations.isEmpty() && platforms.isEmpty() && routeUses.isEmpty() && rails.isEmpty() && railHex.isEmpty() && railPairs.isEmpty() && nodes.isEmpty(); }
    }

    public record Verdict(boolean allowed, List<AssetRef> blocked, List<String> owners) {
        static Verdict allow() { return new Verdict(true, List.of(), List.of()); }
    }

    /**
     * Reads the JSON MTR sends for update_data ({@code depots/routes/sidings: [{id,...}]}, plus {@code routeIds} on a depot),
     * delete_data and the depot operations ({@code depotIds/routeIds/sidingIds: [..]}). Anything unparseable names nothing
     * (MTR will reject it itself).
     */
    public static Touched parse(String json) {
        List<RouteUse> routeUses = List.of();
        Set<String> railHex = new LinkedHashSet<>();
        List<long[]> railPairs = List.of(), nodes = List.of();
        Set<Long> depots = new LinkedHashSet<>(), routes = new LinkedHashSet<>(), sidings = new LinkedHashSet<>(), stations = new LinkedHashSet<>(), platforms = new LinkedHashSet<>();
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) return new Touched(depots, routes, sidings, stations, platforms, routeUses, new LinkedHashSet<>(), railHex, railPairs, nodes);
            JsonObject o = root.getAsJsonObject();
            objectIds(o, "depots", depots, routes);
            objectIds(o, "routes", routes, null);
            routeUses = routeUses(o);
            objectIds(o, "sidings", sidings, null);
            objectIds(o, "stations", stations, null);
            objectIds(o, "platforms", platforms, null);
            longs(o, "depotIds", depots);
            longs(o, "routeIds", routes);
            longs(o, "sidingIds", sidings);
            longs(o, "stationIds", stations);
            longs(o, "platformIds", platforms);
            if (o.has("railIds") && o.get("railIds").isJsonArray()) for (JsonElement e : o.getAsJsonArray("railIds")) railHex.add(e.getAsString());
            railPairs = railPairs(o);
            nodes = nodes(o);
        } catch (RuntimeException e) {
            return new Touched(new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>());
        }
        return new Touched(depots, routes, sidings, stations, platforms, routeUses, new LinkedHashSet<>(), railHex, railPairs, nodes);
    }

    private static List<RouteUse> routeUses(JsonObject o) {
        List<RouteUse> out = new ArrayList<>();
        if (!o.has("routes") || !o.get("routes").isJsonArray()) return out;
        for (JsonElement e : o.getAsJsonArray("routes")) {
            if (!e.isJsonObject() || !e.getAsJsonObject().has("id")) continue;
            JsonObject r = e.getAsJsonObject();
            Set<Long> plats = new LinkedHashSet<>();
            if (r.has("routePlatformData") && r.get("routePlatformData").isJsonArray()) {
                for (JsonElement p : r.getAsJsonArray("routePlatformData")) {
                    if (p.isJsonObject() && p.getAsJsonObject().has("platformId")) plats.add(p.getAsJsonObject().get("platformId").getAsLong());
                }
            }
            if (!plats.isEmpty()) out.add(new RouteUse(r.get("id").getAsLong(), plats));
        }
        return out;
    }

    private static long[] position(JsonObject p) { return new long[] {p.get("x").getAsLong(), p.get("y").getAsLong(), p.get("z").getAsLong()}; }

    /** Rails an update carries: each as the six coordinates of its two end positions. */
    private static List<long[]> railPairs(JsonObject o) {
        List<long[]> out = new ArrayList<>();
        if (!o.has("rails") || !o.get("rails").isJsonArray()) return out;
        for (JsonElement e : o.getAsJsonArray("rails")) {
            if (!e.isJsonObject()) continue;
            JsonObject r = e.getAsJsonObject();
            if (!r.has("position1") || !r.has("position2")) continue;
            long[] a = position(r.getAsJsonObject("position1")), b = position(r.getAsJsonObject("position2"));
            out.add(new long[] {a[0], a[1], a[2], b[0], b[1], b[2]});
        }
        return out;
    }

    /** Node positions a delete names: every rail touching one goes. */
    private static List<long[]> nodes(JsonObject o) {
        List<long[]> out = new ArrayList<>();
        if (!o.has("railNodePositions") || !o.get("railNodePositions").isJsonArray()) return out;
        for (JsonElement e : o.getAsJsonArray("railNodePositions")) if (e.isJsonObject()) out.add(position(e.getAsJsonObject()));
        return out;
    }

    private static void objectIds(JsonObject o, String key, Set<Long> ids, Set<Long> referencedRoutes) {
        if (!o.has(key) || !o.get(key).isJsonArray()) return;
        for (JsonElement e : o.getAsJsonArray(key)) {
            if (!e.isJsonObject()) continue;
            JsonObject item = e.getAsJsonObject();
            if (item.has("id")) ids.add(item.get("id").getAsLong());
            if (referencedRoutes != null && item.has("routeIds") && item.get("routeIds").isJsonArray()) {
                for (JsonElement r : item.getAsJsonArray("routeIds")) referencedRoutes.add(r.getAsLong());
            }
        }
    }

    private static void longs(JsonObject o, String key, Set<Long> out) {
        if (!o.has(key) || !o.get(key).isJsonArray()) return;
        JsonArray a = o.getAsJsonArray(key);
        for (JsonElement e : a) out.add(e.getAsLong());
    }

    public static Verdict decide(OperatorRegistry reg, UUID player, boolean serverAdmin, String dimension, Touched t, LongFunction<Long> depotOfSiding) {
        return decide(reg, player, serverAdmin, dimension, t, depotOfSiding, p -> null, 0);
    }

    /** @param depotOfSiding the depot id a siding belongs to, or null if unknown/unassigned; @param stationOfPlatform likewise for a platform and its station */
    public static Verdict decide(OperatorRegistry reg, UUID player, boolean serverAdmin, String dimension, Touched t, LongFunction<Long> depotOfSiding, LongFunction<Long> stationOfPlatform, long now) {
        if (serverAdmin || t.isEmpty()) return Verdict.allow();
        Set<AssetRef> assets = new LinkedHashSet<>();
        for (long id : t.depots()) assets.add(new AssetRef(AssetRef.Kind.DEPOT, dimension, id));
        for (long id : t.routes()) assets.add(new AssetRef(AssetRef.Kind.ROUTE, dimension, id));
        for (long id : t.stations()) assets.add(new AssetRef(AssetRef.Kind.STATION, dimension, id));
        for (long id : t.rails()) assets.add(new AssetRef(AssetRef.Kind.RAIL, dimension, id));
        for (long id : t.platforms()) {
            Long station = stationOfPlatform.apply(id);
            if (station != null) assets.add(new AssetRef(AssetRef.Kind.STATION, dimension, station));
        }
        for (long id : t.sidings()) {
            Long depot = depotOfSiding.apply(id);
            if (depot != null) assets.add(new AssetRef(AssetRef.Kind.DEPOT, dimension, depot));
        }
        List<AssetRef> blocked = new ArrayList<>();
        List<String> owners = new ArrayList<>();
        for (AssetRef a : assets) {
            Operator owner = reg.ownerOf(a).orElse(null);
            if (owner == null || owner.members().containsKey(player)) continue;
            blocked.add(a);
            if (!owners.contains(owner.id())) owners.add(owner.id());
        }
        // Platform access: a route may stop only at stations its operator owns, unowned stations, or ones whose operator granted access.
        for (RouteUse use : t.routeUses()) {
            // Access is the route's operator's, never the editor's: an owned route is judged as its owner; a new or unowned route is judged as the
            // operator AssetClaims would assign it to (the player's only operator), and as nobody's if that is ambiguous.
            var routeOwner = reg.ownerOf(new AssetRef(AssetRef.Kind.ROUTE, dimension, use.routeId()));
            List<String> candidates = new ArrayList<>();
            if (routeOwner.isPresent()) candidates.add(routeOwner.get().id());
            else { var mine = reg.operatorsOf(player); if (mine.size() == 1) candidates.add(mine.get(0).id()); }
            for (long platform : use.platforms()) {
                Long stationId = stationOfPlatform.apply(platform);
                if (stationId == null) continue;
                AssetRef station = new AssetRef(AssetRef.Kind.STATION, dimension, stationId);
                Operator owner = reg.ownerOf(station).orElse(null);
                if (owner == null || candidates.stream().anyMatch(c -> reg.mayUsePlatformsAt(c, station, now))) continue;
                if (routeOwner.isEmpty() && owner.members().containsKey(player)) continue; // an unassigned route at a station of the editor's own company
                if (!blocked.contains(station)) blocked.add(station);
                if (!owners.contains(owner.id())) owners.add(owner.id());
            }
        }
        return blocked.isEmpty() ? Verdict.allow() : new Verdict(false, List.copyOf(blocked), List.copyOf(owners));
    }
}
