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
    public record Touched(Set<Long> depots, Set<Long> routes, Set<Long> sidings, Set<Long> stations, Set<Long> platforms) {
        public Touched(Set<Long> depots, Set<Long> routes, Set<Long> sidings) { this(depots, routes, sidings, new LinkedHashSet<>(), new LinkedHashSet<>()); }
        public boolean isEmpty() { return depots.isEmpty() && routes.isEmpty() && sidings.isEmpty() && stations.isEmpty() && platforms.isEmpty(); }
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
        Set<Long> depots = new LinkedHashSet<>(), routes = new LinkedHashSet<>(), sidings = new LinkedHashSet<>(), stations = new LinkedHashSet<>(), platforms = new LinkedHashSet<>();
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) return new Touched(depots, routes, sidings, stations, platforms);
            JsonObject o = root.getAsJsonObject();
            objectIds(o, "depots", depots, routes);
            objectIds(o, "routes", routes, null);
            objectIds(o, "sidings", sidings, null);
            objectIds(o, "stations", stations, null);
            objectIds(o, "platforms", platforms, null);
            longs(o, "depotIds", depots);
            longs(o, "routeIds", routes);
            longs(o, "sidingIds", sidings);
            longs(o, "stationIds", stations);
            longs(o, "platformIds", platforms);
        } catch (RuntimeException e) {
            return new Touched(new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>());
        }
        return new Touched(depots, routes, sidings, stations, platforms);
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
        return decide(reg, player, serverAdmin, dimension, t, depotOfSiding, p -> null);
    }

    /** @param depotOfSiding the depot id a siding belongs to, or null if unknown/unassigned; @param stationOfPlatform likewise for a platform and its station */
    public static Verdict decide(OperatorRegistry reg, UUID player, boolean serverAdmin, String dimension, Touched t, LongFunction<Long> depotOfSiding, LongFunction<Long> stationOfPlatform) {
        if (serverAdmin || t.isEmpty()) return Verdict.allow();
        Set<AssetRef> assets = new LinkedHashSet<>();
        for (long id : t.depots()) assets.add(new AssetRef(AssetRef.Kind.DEPOT, dimension, id));
        for (long id : t.routes()) assets.add(new AssetRef(AssetRef.Kind.ROUTE, dimension, id));
        for (long id : t.stations()) assets.add(new AssetRef(AssetRef.Kind.STATION, dimension, id));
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
        return blocked.isEmpty() ? Verdict.allow() : new Verdict(false, List.copyOf(blocked), List.copyOf(owners));
    }
}
