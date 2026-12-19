package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.core.cancel.HoldBook;
import io.github.alexpitcher.railwaylink.core.cancel.Pins;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;

/** Pins pending cancels and holds to the occurrence they were meant for, and drops them rather than let them retarget. */
public final class IntentPins {
    private static final Pins PINS = new Pins();

    private IntentPins() {}

    public static Pins pins() { return PINS; }

    /** Records which occurrence this new control is for. Does nothing (the control stays unpinned) if MTR cannot be asked. */
    public static void pin(String dim, long sidingId, int index) {
        var p = MtrNetwork.pinFor(dim, sidingId, index);
        if (p != null) PINS.put(new CancellationBook.Key(dim, sidingId, index), p);
    }

    /**
     * On the simulator thread: if this departure's pending control no longer matches the occurrence it was pinned to, remove it.
     * Only controls that have not started to apply are examined (a held or running one is past this question).
     * @return true if a control was dropped
     */
    public static boolean dropIfStale(String dim, long sidingId, int index, long nowMillis, long graceMillis, long departureTimeNow) {
        var key = new CancellationBook.Key(dim, sidingId, index);
        var pin = PINS.get(key);
        if (pin == null) return false;
        var cancel = Cancellations.book().stateOf(key);
        var hold = Holds.book().stateOf(key);
        if (cancel != CancellationBook.State.PENDING && hold != HoldBook.State.PENDING) { if (cancel == null && hold == null) PINS.remove(key); return false; }
        var v = Pins.check(pin, nowMillis, departureTimeNow, graceMillis);
        if (v == Pins.Validity.VALID) return false;
        if (cancel == CancellationBook.State.PENDING) Cancellations.book().reinstate(key);
        if (hold == HoldBook.State.PENDING) Holds.book().discard(key);
        PINS.remove(key);
        String why = v == Pins.Validity.OCCURRENCE_PASSED ? "the occurrence it was set for has passed without the departure being reached" : "the timetable changed, so it no longer points at the same departure";
        ServerState.operators().log("scheduler", "control-expired", "siding " + sidingId + " #" + index + ": " + why, System.currentTimeMillis());
        Long depot = MtrNetwork.depotOfSiding(dim, sidingId);
        Events.publish(ServiceEvent.of(ServiceEvent.Type.CONTROL_EXPIRED, ServiceEvent.Status.CONFIRMED, dim, depot == null ? "siding:" + Long.toHexString(sidingId) : "depot:" + Long.toHexString(depot),
                sidingId, index, null, null, why));
        return true;
    }

    /** On the simulator thread: examine every pinned pending control against the current timetable. */
    public static void sweep(org.mtr.core.simulation.Simulator sim) {
        long grace = sim.getGameMillisPerDay() / 20;
        long now = sim.getCurrentMillis();
        for (var e : PINS.snapshot().entrySet()) {
            var k = e.getKey();
            if (!k.dimension().equals(sim.dimension)) continue;
            dropIfStale(k.dimension(), k.sidingId(), k.departureIndex(), now, grace, MtrNetwork.departureTimeOn(sim, k.sidingId(), k.departureIndex()));
        }
    }

    public static void reset() { PINS.clear(); }
}
