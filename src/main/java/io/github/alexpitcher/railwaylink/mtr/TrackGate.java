package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.track.TrackAccess;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * A service may not start when its depot's path runs over another operator's track without permission. Evaluated on MTR's
 * simulator thread each time a departure is due; the (small) answer is cached for a few seconds per depot, and nothing is computed at
 * all while no track is owned.
 */
public final class TrackGate {
    private static final long TTL_MILLIS = 5_000;
    private static final int REPORTED_MAX = 512;

    private record Cached(long at, Set<String> owners) {}

    private static final Map<String, Cached> CACHE = new HashMap<>();
    private static final Set<String> REPORTED = new LinkedHashSet<>();

    private TrackGate() {}

    /** Forget cached answers (after ownership or agreements change). */
    public static synchronized void invalidate() { CACHE.clear(); }

    public static synchronized void reset() { CACHE.clear(); REPORTED.clear(); }

    /** True when this siding's departures cannot currently run for lack of track access. Never reports an event; used for passenger predictions. */
    public static synchronized boolean wouldBlock(String dim, long sidingId) {
        var reg = ServerState.operators();
        if (!reg.anyTrackOwned()) return false;
        Long depot = MtrNetwork.depotOfSiding(dim, sidingId);
        if (depot == null) return false;
        String operator = Events.ownerOf(new AssetRef(AssetRef.Kind.DEPOT, dim, depot));
        if (operator == null) return false;
        return !owners(reg, operator, dim, depot).isEmpty();
    }

    private static Set<String> owners(io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry reg, String operator, String dim, long depot) {
        long now = System.currentTimeMillis();
        String key = dim + "/" + depot;
        Cached c = CACHE.get(key);
        if (c == null || now - c.at() > TTL_MILLIS) {
            c = new Cached(now, TrackAccess.violations(reg, operator, dim, MtrNetwork.pathRailKeys(dim, depot), now));
            CACHE.put(key, c);
        }
        return c.owners();
    }

    /** True (and reported once per departure) when this due departure must not run for lack of track access. */
    public static synchronized boolean blocks(String dim, long sidingId, int index) {
        var reg = ServerState.operators();
        if (!reg.anyTrackOwned()) return false;
        Long depot = MtrNetwork.depotOfSiding(dim, sidingId);
        if (depot == null) return false;
        var ref = new AssetRef(AssetRef.Kind.DEPOT, dim, depot);
        String operator = Events.ownerOf(ref);
        if (operator == null) return false;
        long now = System.currentTimeMillis();
        String key = dim + "/" + depot;
        Cached c = CACHE.get(key);
        if (c == null || now - c.at() > TTL_MILLIS) {
            c = new Cached(now, TrackAccess.violations(reg, operator, dim, MtrNetwork.pathRailKeys(dim, depot), now));
            CACHE.put(key, c);
        }
        if (c.owners().isEmpty()) return false;
        String once = dim + "/" + sidingId + "/" + index;
        if (REPORTED.add(once)) {
            if (REPORTED.size() > REPORTED_MAX) { var it = REPORTED.iterator(); it.next(); it.remove(); }
            Events.publish(ServiceEvent.of(ServiceEvent.Type.DEPARTURE_BLOCKED, ServiceEvent.Status.CONFIRMED, dim, "depot:" + Long.toHexString(depot), sidingId, index, operator, null,
                    "no track access over " + String.join(", ", c.owners())));
        }
        return true;
    }
}
