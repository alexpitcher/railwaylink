package io.github.alexpitcher.railwaylink.dashboard;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.mtr.MapFeed;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import java.util.HashMap;
import java.util.Map;

/**
 * The map part of the administration snapshot: every depot and station with its bounds and, only where the viewer may know it, its owner,
 * plus the route lines in MTR's own colours. Owners of other companies are never sent to someone who may not see them.
 */
final class MapData {
    private MapData() {}

    static JsonObject build(DashboardService.Viewer v) {
        var reg = ServerState.operators();
        var geo = MapFeed.get(v.dimension(), System.currentTimeMillis() / 50);
        Map<Long, int[]> depotBounds = new HashMap<>(), stationBounds = new HashMap<>();
        for (var a : geo.depots()) depotBounds.put(a.id(), new int[] {a.minX(), a.minZ(), a.maxX(), a.maxZ()});
        for (var a : geo.stations()) stationBounds.put(a.id(), new int[] {a.minX(), a.minZ(), a.maxX(), a.maxZ()});
        JsonArray assets = new JsonArray();
        for (var d : MtrNetwork.depots(v.dimension())) add(assets, v, reg, "depot", d.ref(), d.hexId(), d.name(), depotBounds.get(d.ref().mtrId()));
        for (var s : MtrNetwork.stations(v.dimension())) add(assets, v, reg, "station", s.ref(), s.hexId(), s.name(), stationBounds.get(s.ref().mtrId()));
        JsonArray lines = new JsonArray();
        Map<Long, String> routeHex = new HashMap<>();
        for (var r : MtrNetwork.routes(v.dimension())) routeHex.put(r.ref().mtrId(), r.hexId());
        for (var l : geo.lines()) {
            JsonObject j = new JsonObject();
            String hex = routeHex.get(l.routeId());
            if (hex != null) j.addProperty("route", hex);   // which route this line draws, so the client can scope it like the route itself
            j.addProperty("rgb", l.rgb());
            JsonArray xz = new JsonArray();
            for (int n : l.xz()) xz.add(n);
            j.add("xz", xz);
            lines.add(j);
        }
        JsonObject out = new JsonObject();
        out.add("assets", assets);
        out.add("lines", lines);
        JsonArray routes = new JsonArray();
        var scope = new RouteScope(v.dimension());
        for (var r : MtrNetwork.routes(v.dimension())) {
            JsonObject j = new JsonObject();
            j.addProperty("kind", "route"); j.addProperty("hex", r.hexId()); j.addProperty("name", r.name());
            scope.describe(j, r.ref().mtrId());
            { var sn = MtrNetwork.routeStopNames(v.dimension(), r.ref().mtrId(), 40); if (!sn.isEmpty()) { JsonArray sa = new JsonArray(); sn.forEach(sa::add); j.add("stops", sa); } }
            var owner = reg.ownerOf(r.ref());
            boolean mayKnow = (v.powerful() || owner.map(o -> o.members().containsKey(v.id())).orElse(false)) && (v.scope() == null || owner.map(o -> o.id().equals(v.scope())).orElse(true));
            if (owner.isPresent() && mayKnow) { j.addProperty("owner", owner.get().id()); j.addProperty("colour", owner.get().colour()); } else if (owner.isPresent()) j.addProperty("taken", true);
            routes.add(j);
        }
        out.add("routes", routes);
        return out;
    }

    private static void add(JsonArray out, DashboardService.Viewer v, io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry reg, String kind,
                            io.github.alexpitcher.railwaylink.core.operator.AssetRef ref, String hex, String name, int[] b) {
        if (b == null) return;
        JsonObject j = new JsonObject();
        j.addProperty("kind", kind);
        j.addProperty("hex", hex);
        j.addProperty("name", name);
        var owner = reg.ownerOf(ref);
        boolean mayKnow = (v.powerful() || owner.map(o -> o.members().containsKey(v.id())).orElse(false)) && (v.scope() == null || owner.map(o -> o.id().equals(v.scope())).orElse(true));
        if (owner.isPresent() && mayKnow) { j.addProperty("owner", owner.get().id()); j.addProperty("colour", owner.get().colour()); }
        else if (owner.isPresent()) j.addProperty("taken", true); // someone else's: shown neutral, not named
        j.addProperty("minX", b[0]); j.addProperty("minZ", b[1]); j.addProperty("maxX", b[2]); j.addProperty("maxZ", b[3]);
        out.add(j);
    }
}
