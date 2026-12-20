package io.github.alexpitcher.railwaylink.dashboard;

import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.compat.BorderLinkCountries;
import io.github.alexpitcher.railwaylink.core.geo.ClaimGeometry;
import io.github.alexpitcher.railwaylink.core.geo.RouteCountries;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;

import java.util.List;

/**
 * Who may claim what. A railway is claimed, not assigned by a server admin: a company's administrator may take any unowned asset, except that when
 * BorderLink is present the asset must lie in a country the claimer administers (territory nobody has claimed is open to anyone). A server admin in
 * admin view may claim anything. The rule is {@link ClaimGeometry}: it reads BorderLink's whole territory and the asset's whole geometry, and anything
 * unknown (territory unreadable, geometry missing) is refused, not treated as unclaimed. Same rule for the click, "claim all", the list, and the
 * automatic claim of what a player builds.
 */
public final class Claims {
    private final DashboardService.Viewer v;
    private final boolean borderlink;
    private final boolean known;
    private final List<RouteCountries.Rect> rects;

    Claims(DashboardService.Viewer v) {
        this.v = v;
        var dir = BorderLinkCountries.directory();
        var server = AdminActions.SERVER.get().get();
        this.borderlink = dir.available();
        if (!borderlink || v.powerful()) { known = true; rects = List.of(); return; }   // standalone, or an administrator overriding: no territory needed
        var t = server == null ? new BorderLinkCountries.Territory(false, List.of()) : dir.territory(server, v.dimension().replace('/', ':'));
        this.known = t.known();
        this.rects = t.borders().stream().map(b -> new RouteCountries.Rect(b.country(), b.minX(), b.minZ(), b.maxX(), b.maxZ())).toList();
    }

    /** For the automatic claim of what a player just built: the player's own authority in their dimension. */
    public static Claims forPlayer(net.minecraft.server.level.ServerPlayer p) {
        return new Claims(io.github.alexpitcher.railwaylink.network.DashboardNet.viewerOf(p, null, false));
    }

    /** The same, judged in the dimension the asset is in. The player may have moved on by the time a deferred check runs; their current dimension is not the asset's. */
    public static Claims forPlayer(net.minecraft.server.level.ServerPlayer p, String assetDimension) {
        return new Claims(io.github.alexpitcher.railwaylink.network.DashboardNet.viewerOf(p, null, false).inDimension(assetDimension));
    }

    /** Null when the viewer may claim {@code ref}, else why not. The company check is the caller's. */
    public String refusal(AssetRef ref) {
        if (ServerState.operators().ownerOf(ref).isPresent()) return "Someone already owns that.";
        if (v.powerful() || !borderlink) return null;
        var geometry = MtrNetwork.claimGeometry(ref.kind(), ref.dimension(), ref.mtrId()).orElse(null);
        return ClaimGeometry.refusal(geometry, known, rects, v.countries());
    }
}
