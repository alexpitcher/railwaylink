package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.compat.BorderLinkApprovals;
import io.github.alexpitcher.railwaylink.dashboard.RouteScope;
import java.util.HashSet;
import java.util.Set;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * BorderLink's entry rule (ADR 0016): a service may not depart towards a country that has not approved it. With BorderLink installed and
 * {@code enforceCountryApprovals} on, the departures of an international route that is not cleared are not run (and not predicted), exactly as a cancelled
 * departure is, until every country on its route has approved. Where it can be applied: only on a depot that runs that one route, because MTR does not
 * say which route a departure of a many-route depot will run, and a domestic departure is never stopped on a guess. Services already running are
 * never stopped between stations; withdrawing an approval ends the next departures, not the trains on their way.
 */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID)
public final class BorderEnforcement {
    private static volatile Set<String> blockedSidings = Set.of();    // "dimension:sidingId", read from MTR's simulator thread
    private static volatile Set<String> blockedRoutes = Set.of();     // "dimension:routeId": international, uncleared, and enforceable
    private static volatile Set<String> unclearedRoutes = Set.of();  // "dimension:routeId": international and not cleared, wherever it runs from
    private static volatile Set<String> unenforceable = Set.of();     // "dimension:routeId": international, uncleared, but run from a depot with several routes

    private static final Set<String> KNOWN = new HashSet<>();     // "dimension:routeId" of international routes asked about, to notice one that has been deleted

    private BorderEnforcement() {}

    public static void reset() { blockedSidings = Set.of(); blockedRoutes = Set.of(); unenforceable = Set.of(); unclearedRoutes = Set.of(); KNOWN.clear(); }

    /** Whether this siding's departures are being held back for want of a country's approval. Cheap and safe from the simulator thread. */
    public static boolean blocked(String dim, long sidingId) { var b = blockedSidings; return !b.isEmpty() && b.contains(dim + ":" + sidingId); }

    public static boolean routeBlocked(String dim, long routeId) { return blockedRoutes.contains(dim + ":" + routeId); }

    public static boolean routeNotEnforceable(String dim, long routeId) { return unenforceable.contains(dim + ":" + routeId); }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent t) {
        if (t.phase != TickEvent.Phase.END || t.getServer() == null || t.getServer().getTickCount() % 40 != 23) return;
        refresh(t.getServer());
        haltAtStations(t.getServer());
    }

    /** Re-reads which routes are international and uncleared. Public for the GameTest. */
    public static void refresh(net.minecraft.server.MinecraftServer server) {
        var src = BorderLinkApprovals.source();
        if (!NoticeDelivery.ENFORCE_APPROVALS.get() || !src.available()) { reset(); return; }
        Set<String> sidings = new HashSet<>(), routes = new HashSet<>(), notEnforceable = new HashSet<>(), uncleared = new HashSet<>();
        for (String dim : MtrNetwork.dimensions()) {
            forgetDeleted(server, src, dim);
            var scope = new RouteScope(dim);
            var cache = new java.util.HashMap<Long, Boolean>();   // route -> international and not cleared
            for (var d : MtrNetwork.depotRoutes(dim)) {
                for (long routeId : d.routeIds()) {
                    boolean isUncleared = cache.computeIfAbsent(routeId, r -> {
                        var required = scope.requiredCountries(r);
                        return required != null && !src.cleared(server, RouteScope.serviceId(dim, r), required);
                    });
                    if (!isUncleared) continue;
                    uncleared.add(dim + ":" + routeId);
                    if (d.routeIds().size() == 1) { for (long s : d.sidingIds()) sidings.add(dim + ":" + s); routes.add(dim + ":" + routeId); }
                    else notEnforceable.add(dim + ":" + routeId);
                }
            }
        }
        blockedSidings = Set.copyOf(sidings); blockedRoutes = Set.copyOf(routes); unclearedRoutes = Set.copyOf(uncleared); unenforceable = Set.copyOf(notEnforceable);
    }

    /**
     * ADR 0016: a country that withdraws (or never gave) its approval may stop a running service, but only where passengers can get off, never between
     * stations. A running vehicle is removed only while it stands at a platform with its doors open, and only when its own route (which MTR reports for
     * each vehicle, even from a many-route depot) is international and not cleared. Public for the GameTest.
     */
    public static int haltAtStations(net.minecraft.server.MinecraftServer server) {
        var routes = unclearedRoutes;
        if (routes.isEmpty()) return 0;
        int[] removed = {0};
        for (String dim : MtrNetwork.dimensions()) {
            for (var v : MtrNetwork.runningVehicles(dim)) {
                if (!v.atPlatformDoorsOpen() || !routes.contains(dim + ":" + v.routeId())) continue;
                MtrNetwork.withdrawVehicleById(dim, v.depotId(), v.sidingId(), v.vehicleId(), "BorderLink approvals", n -> removed[0] += n);
            }
        }
        return removed[0];
    }

    /** A route that was international and has since been deleted: its approvals are no longer anyone's, so BorderLink is told to drop them. Only when routes can be read at all. */
    private static void forgetDeleted(net.minecraft.server.MinecraftServer server, BorderLinkApprovals.Source src, String dim) {
        var routes = MtrNetwork.routes(dim);
        if (routes.isEmpty()) return;
        Set<String> now = new HashSet<>();
        var scope = new RouteScope(dim);
        for (var r : routes) { String key = dim + ":" + r.ref().mtrId(); now.add(key); if (!KNOWN.contains(key) && scope.requiredCountries(r.ref().mtrId()) != null) KNOWN.add(key); }
        for (var it = KNOWN.iterator(); it.hasNext();) {
            String key = it.next();
            if (!key.startsWith(dim + ":") || now.contains(key)) continue;
            src.forget(server, RouteScope.serviceId(dim, Long.parseLong(key.substring(dim.length() + 1))));
            it.remove();
        }
    }
}
