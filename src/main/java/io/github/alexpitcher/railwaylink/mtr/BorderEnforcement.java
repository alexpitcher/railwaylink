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
    private static volatile Set<String> unenforceable = Set.of();     // "dimension:routeId": international, uncleared, but run from a depot with several routes

    private BorderEnforcement() {}

    public static void reset() { blockedSidings = Set.of(); blockedRoutes = Set.of(); unenforceable = Set.of(); }

    /** Whether this siding's departures are being held back for want of a country's approval. Cheap and safe from the simulator thread. */
    public static boolean blocked(String dim, long sidingId) { var b = blockedSidings; return !b.isEmpty() && b.contains(dim + ":" + sidingId); }

    public static boolean routeBlocked(String dim, long routeId) { return blockedRoutes.contains(dim + ":" + routeId); }

    public static boolean routeNotEnforceable(String dim, long routeId) { return unenforceable.contains(dim + ":" + routeId); }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent t) {
        if (t.phase != TickEvent.Phase.END || t.getServer() == null || t.getServer().getTickCount() % 40 != 23) return;
        refresh(t.getServer());
    }

    /** Re-reads which routes are international and uncleared. Public for the GameTest. */
    public static void refresh(net.minecraft.server.MinecraftServer server) {
        var src = BorderLinkApprovals.source();
        if (!NoticeDelivery.ENFORCE_APPROVALS.get() || !src.available()) { reset(); return; }
        Set<String> sidings = new HashSet<>(), routes = new HashSet<>(), notEnforceable = new HashSet<>();
        for (String dim : MtrNetwork.dimensions()) {
            var scope = new RouteScope(dim);
            var cache = new java.util.HashMap<Long, Boolean>();   // route -> international and not cleared
            for (var d : MtrNetwork.depotRoutes(dim)) {
                for (long routeId : d.routeIds()) {
                    boolean uncleared = cache.computeIfAbsent(routeId, r -> {
                        var required = scope.requiredCountries(r);
                        return required != null && !src.cleared(server, RouteScope.serviceId(dim, r), required);
                    });
                    if (!uncleared) continue;
                    if (d.routeIds().size() == 1) { for (long s : d.sidingIds()) sidings.add(dim + ":" + s); routes.add(dim + ":" + routeId); }
                    else notEnforceable.add(dim + ":" + routeId);
                }
            }
        }
        blockedSidings = Set.copyOf(sidings); blockedRoutes = Set.copyOf(routes); unenforceable = Set.copyOf(notEnforceable);
    }
}
