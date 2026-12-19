package io.github.alexpitcher.railwaylink.dashboard;

import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.compat.BorderLinkCountries;
import io.github.alexpitcher.railwaylink.core.geo.RouteCountries;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Who may claim what. A railway is claimed, not assigned by a server admin: a company's administrator may take any unowned asset, except that when
 * BorderLink is present the asset must lie in a country the claimer administers (unclaimed space, outside every territory, is open to anyone). A server
 * admin in admin view may claim anything. Always the same rule, for the click, for "claim all" and for what the list offers.
 */
final class Claims {
    private final DashboardService.Viewer v;
    private final boolean borderlink;
    private final List<RouteCountries.Rect> rects;


    Claims(DashboardService.Viewer v) {
        this.v = v;
        var dir = BorderLinkCountries.directory();
        var server = AdminActions.SERVER.get().get();
        this.borderlink = dir.available() && server != null;
        this.rects = borderlink ? dir.borders(server, v.dimension().replace('/', ':'), 512).stream().map(b -> new RouteCountries.Rect(b.country(), b.minX(), b.minZ(), b.maxX(), b.maxZ())).toList() : List.of();
    }

    /** Null when the viewer may claim {@code ref}, else why not. The company check is the caller's. */
    String refusal(AssetRef ref) {
        if (ServerState.operators().ownerOf(ref).isPresent()) return "Someone already owns that.";
        if (v.powerful() || !borderlink) return null;
        Set<String> countries = new HashSet<>();
        if (ref.kind() == AssetRef.Kind.ROUTE) {
            countries.addAll(RouteCountries.classify(MtrNetwork.routeStops(ref.dimension(), ref.mtrId(), 64), rects).countries());
        } else {
            int[] centre = MtrNetwork.centreOf(ref.kind(), ref.dimension(), ref.mtrId());
            if (centre == null) return "MTR does not know where that is, so it cannot be claimed under BorderLink yet.";
            for (var r : rects) if (centre[0] >= r.minX() && centre[0] <= r.maxX() && centre[1] >= r.minZ() && centre[1] <= r.maxZ()) countries.add(r.country());
        }
        for (String c : countries) if (!v.countries().contains(c)) return "That lies in " + c + ", which you do not administer in BorderLink.";
        return null;
    }
}
