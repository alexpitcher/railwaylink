package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.track.TrackAccess;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.mtr.core.simulation.Simulator;

/**
 * A service may not start (or be placed on the line) when the rails it runs over, anywhere on its depot's main route or its siding's own
 * legs, belong to another operator without permission.
 *
 * <p>Concurrency: track state is only ever <em>computed on MTR's simulator thread</em>, where MTR's data may be read directly. No monitor is
 * held while MTR is asked anything, so the server thread cannot wait on the simulator while the simulator waits on it. Other threads read the
 * last verdict (and ask the simulator, without blocking, to refresh it). A verdict that cannot be established is {@link State#UNKNOWN},
 * and for dispatch UNKNOWN is a refusal, never a permit.
 */
public final class TrackGate {
    private static final long TTL_MILLIS = 5_000;
    private static final int REPORTED_MAX = 512;

    public enum State { OK, BLOCKED, UNKNOWN }

    private record Verdict(long at, State state, Set<String> owners, String operator, long depot) {}

    private static final Map<String, Verdict> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> REFRESHING = ConcurrentHashMap.newKeySet();
    private static final Set<String> REPORTED = new LinkedHashSet<>(); // guarded by itself; never held while MTR is asked anything

    private TrackGate() {}

    /** Forget cached answers (after ownership or agreements change). */
    public static void invalidate() { CACHE.clear(); }

    public static void reset() { CACHE.clear(); REFRESHING.clear(); synchronized (REPORTED) { REPORTED.clear(); } }

    private static String key(String dim, long sidingId) { return dim + "/" + sidingId; }

    /** Simulator thread only: the verdict for one siding, from MTR's data now. Depots and sidings MTR no longer has, or that nobody owns, are unrestricted (legacy policy). */
    static Verdict evaluate(Simulator sim, long sidingId) {
        long now = System.currentTimeMillis();
        try {
            var reg = ServerState.operators();
            if (!reg.anyTrackOwned()) return new Verdict(now, State.OK, Set.of(), null, 0);
            for (var d : sim.depots) for (var s : d.savedRails) {
                if (s.getId() != sidingId) continue;
                String operator = Events.ownerOf(new AssetRef(AssetRef.Kind.DEPOT, sim.dimension, d.getId()));
                if (operator == null) return new Verdict(now, State.OK, Set.of(), null, d.getId());
                var owners = TrackAccess.violations(reg, operator, sim.dimension, MtrNetwork.railsOfSiding(d, s), now);
                return new Verdict(now, owners.isEmpty() ? State.OK : State.BLOCKED, owners, operator, d.getId());
            }
            return new Verdict(now, State.OK, Set.of(), null, 0);
        } catch (RuntimeException e) {
            return new Verdict(now, State.UNKNOWN, Set.of(), null, 0);
        }
    }

    /** The verdict for a siding: computed here if this is the simulator thread, otherwise the cached one (a refresh is requested without waiting). */
    private static Verdict verdict(String dim, long sidingId) {
        String k = key(dim, sidingId);
        long now = System.currentTimeMillis();
        Verdict c = CACHE.get(k);
        if (c != null && now - c.at() <= TTL_MILLIS) return c;
        Simulator sim = MtrNetwork.simulator(dim);
        if (sim != null && MtrNetwork.onSimulatorThread(dim)) {
            Verdict v = evaluate(sim, sidingId);
            CACHE.put(k, v);
            return v;
        }
        if (sim != null && REFRESHING.add(k)) {
            MtrNetwork.runOnSimulator(dim, s -> { try { CACHE.put(k, evaluate(s, sidingId)); } finally { REFRESHING.remove(k); } });
        }
        return c; // may be stale, or null if never evaluated
    }

    /** What is known right now without waiting for MTR: safe from any thread. UNKNOWN until the simulator has produced a verdict. */
    public static State stateOf(String dim, long sidingId) {
        Verdict v = verdict(dim, sidingId);
        return v == null ? State.UNKNOWN : v.state();
    }

    /** True when this siding's departures cannot run for lack of track access. For passenger predictions and notices; never reports an event. UNKNOWN is not "blocked" here, but is for dispatch. */
    public static boolean wouldBlock(String dim, long sidingId) {
        if (!ServerState.operators().anyTrackOwned()) return false;
        return stateOf(dim, sidingId) == State.BLOCKED;
    }

    /** Simulator thread: whether a due departure must not run. Reported once per departure. A verdict that cannot be established refuses. */
    public static boolean blocks(String dim, long sidingId, int index) {
        if (!ServerState.operators().anyTrackOwned()) return false;
        Verdict v = verdict(dim, sidingId);
        if (v != null && v.state() == State.OK) return false;
        String once = dim + "/" + sidingId + "/" + index;
        boolean first;
        synchronized (REPORTED) {
            first = REPORTED.add(once);
            if (REPORTED.size() > REPORTED_MAX) { var it = REPORTED.iterator(); it.next(); it.remove(); }
        }
        if (first) {
            boolean unknown = v == null || v.state() == State.UNKNOWN;
            Events.publish(ServiceEvent.of(ServiceEvent.Type.DEPARTURE_BLOCKED, ServiceEvent.Status.CONFIRMED, dim, v == null || v.depot() == 0 ? "siding:" + Long.toHexString(sidingId) : "depot:" + Long.toHexString(v.depot()),
                    sidingId, index, v == null ? null : v.operator(), null, unknown ? "track access could not be verified" : "no track access over " + String.join(", ", v.owners())));
        }
        return true;
    }

    /**
     * Simulator thread: why a depot's vehicles may not be placed on the line now (instant deploy skips the scheduled-start check), or null if
     * they may. Every siding's legs and the main route are checked; an unverifiable depot is refused.
     */
    public static String deployRefusal(Simulator sim, long depotId) {
        try {
            var reg = ServerState.operators();
            if (!reg.anyTrackOwned()) return null;
            for (var d : sim.depots) {
                if (d.getId() != depotId) continue;
                String operator = Events.ownerOf(new AssetRef(AssetRef.Kind.DEPOT, sim.dimension, depotId));
                if (operator == null) return null;
                long now = System.currentTimeMillis();
                Set<String> owners = new LinkedHashSet<>();
                for (var s : d.savedRails) owners.addAll(TrackAccess.violations(reg, operator, sim.dimension, MtrNetwork.railsOfSiding(d, s), now));
                return owners.isEmpty() ? null : "no track access over " + String.join(", ", owners);
            }
            return null;
        } catch (RuntimeException e) {
            return "track access could not be verified";
        }
    }
}
