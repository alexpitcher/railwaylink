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
public final class RouteScope {
    private final String dimension;
    private final List<RouteCountries.Rect> rects;
    private final Map<String, String> names = new HashMap<>();

    public RouteScope(String dimension) {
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

    /** The id BorderLink knows this route's approvals by: opaque to it, stable for the route, never reused for another. */
    public static String serviceId(String dimension, long routeId) { return "railwaylink:" + dimension + ":route:" + routeId; }

    /** The complete set of countries an international route passes through, in running order; null when it is not international or not fully known (then nothing may be asked). */
    public List<String> requiredCountries(long routeId) {
        if (rects.isEmpty()) return null;
        var r = RouteCountries.classify(MtrNetwork.routeStops(dimension, routeId, 64), rects);
        return r.kind() == RouteCountries.Kind.INTERNATIONAL && !r.partlyUnknown() ? List.copyOf(r.countries()) : null;
    }

    /** For an international route: each country's answer from BorderLink, whether every country has approved, and whether this viewer may ask. */
    void approvals(JsonObject j, long routeId, boolean canRequest) {
        var required = requiredCountries(routeId);
        var src = io.github.alexpitcher.railwaylink.compat.BorderLinkApprovals.source();
        if (required == null || !src.available()) return;
        var server = AdminActions.SERVER.get().get();
        String id = serviceId(dimension, routeId);
        var have = new HashMap<String, io.github.alexpitcher.railwaylink.compat.BorderLinkApprovals.Approval>();
        for (var a : src.approvals(server, id)) have.put(a.countryId(), a);
        JsonArray arr = new JsonArray();
        for (String c : required) {
            JsonObject o = new JsonObject();
            o.addProperty("country", names.getOrDefault(c, c));
            var a = have.get(c);
            o.addProperty("state", a == null ? "NOT_ASKED" : a.state());
            if (a != null && !a.reason().isBlank() && !a.reason().equals("null")) o.addProperty("reason", a.reason());
            arr.add(o);
        }
        j.add("approvals", arr);
        j.addProperty("cleared", src.cleared(server, id, required));
        j.addProperty("canRequestApproval", canRequest);
        j.addProperty("enforcing", io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.ENFORCE_APPROVALS.get());
        j.addProperty("blocked", io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.routeBlocked(dimension, routeId));
        j.addProperty("notEnforceable", io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.routeNotEnforceable(dimension, routeId));
    }
}
