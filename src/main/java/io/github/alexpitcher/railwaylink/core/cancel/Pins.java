package io.github.alexpitcher.railwaylink.core.cancel;

import java.util.HashMap;
import java.util.Map;

/**
 * Ties a pending cancel or hold to the real occurrence it was meant for. A departure is (siding, index) and MTR repeats the list every game
 * day, so without this a control could slide to a later day's departure, or to a different journey after the timetable was regenerated.
 * A pin records the game day of the next occurrence and that departure's time of day when the control was requested. Pure Java.
 */
public final class Pins {
    /** @param dueMillis absolute MTR clock time of the occurrence the control was meant for; @param time its time of day in the departure list then */
    public record Pin(long dueMillis, long time) {}

    public enum Validity { VALID, OCCURRENCE_PASSED, TIMETABLE_CHANGED }

    private final Map<CancellationBook.Key, Pin> pins = new HashMap<>();
    private boolean dirty;

    /**
     * @param nowMillis     the MTR clock now
     * @param departureTime the time of day now at this index, or -1 if the siding or index no longer exists
     * @param graceMillis   how long past its due time an occurrence may still be waiting to be picked up by the scheduler
     */
    public static Validity check(Pin pin, long nowMillis, long departureTime, long graceMillis) {
        if (departureTime < 0 || departureTime != pin.time()) return Validity.TIMETABLE_CHANGED;
        return nowMillis > pin.dueMillis() + graceMillis ? Validity.OCCURRENCE_PASSED : Validity.VALID;
    }

    public synchronized void put(CancellationBook.Key key, Pin pin) { pins.put(key, pin); dirty = true; }

    public synchronized Pin get(CancellationBook.Key key) { return pins.get(key); }

    public synchronized void remove(CancellationBook.Key key) { if (pins.remove(key) != null) dirty = true; }

    public synchronized Map<CancellationBook.Key, Pin> snapshot() { return new HashMap<>(pins); }

    public synchronized void restore(Map<CancellationBook.Key, Pin> saved) { pins.clear(); pins.putAll(saved); dirty = false; }

    public synchronized void clear() { pins.clear(); dirty = false; }

    public synchronized boolean takeDirty() { boolean d = dirty; dirty = false; return d; }

    public synchronized void markDirty() { dirty = true; }
}
