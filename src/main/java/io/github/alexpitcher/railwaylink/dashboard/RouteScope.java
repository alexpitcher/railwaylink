package io.github.alexpitcher.railwaylink.dashboard;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.alexpitcher.railwaylink.compat.BorderLinkCountries;
import io.github.alexpitcher.railwaylink.core.geo.RouteCountries;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Domestic or international, per service (#82). A route is international when its stops, joined in order, pass through more than one BorderLink country.
 * Derived from territory on demand: there is no separate "international" permission; operating across a border needs the same agreements as any other
 * track or platform use, and BorderLink alone decides immigration. Without BorderLink nothing is added.
 */
final class RouteScope {
    private final String dimension;
    private final List<RouteCountries.Rect> rects;
    private final Map<String, String> names = new HashMap<>();

    RouteScope(String dimension) {
        this.dimension = dimension;
        var dir = BorderLinkCountries.directory();
        var server = AdminActions.SERVER.get().get();
        if (dir.available() && server != null) {
            for (var c : dir.all(server)) names.put(c.id(), c.name());
            rects = dir.borders(server, dimension.replace('/', ':'), 512).stream().map(b -> new RouteCountries.Rect(b.country(), b.minX(), b.minZ(), b.maxX(), b.maxZ())).toList();
        } else rects = List.of();
    }

    /** Adds {@code scope} ("domestic" / "international" / "unknown") and {@code countries} (names, in running order); nothing when no territory is known. */
    void describe(JsonObject j, long routeId) {
        if (rects.isEmpty()) return;
        var r = RouteCountries.classify(MtrNetwork.routeStops(dimension, routeId, 64), rects);
        j.addProperty("scope", r.kind().name().toLowerCase(java.util.Locale.ROOT));
        JsonArray cs = new JsonArray();
        r.countries().forEach(c -> cs.add(names.getOrDefault(c, c)));
        j.add("countries", cs);
    }
}
