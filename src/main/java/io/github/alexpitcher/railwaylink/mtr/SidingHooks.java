package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.core.cancel.HoldBook;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import java.lang.reflect.Proxy;
import org.mtr.core.data.Siding;
import org.mtr.core.simulation.Simulator;

/** Called from {@code SidingMixin} on MTR's simulator thread. Keep it small, allocation-free when nothing is cancelled. */
public final class SidingHooks {

    private SidingHooks() {}

    private static String dimensionOf(Siding siding) {
        return DataAccess.dimensionOf(siding);
    }

    /**
     * MTR says departure {@code due} (or -1) is due for this siding: returns -1 instead if it has been cancelled or held, or a released
     * index to start it late. One decision, in this order: cancellation, then hold (a held departure waits only while it is not cancelled).
     */
    public static int filterDue(Siding siding, int due) {
        String dim = dimensionOf(siding);
        if (dim == null) return due;
        long id = siding.getId();
        if (due >= 0 && BorderEnforcement.blocked(dim, id)) {   // BorderLink: a country on this route has not approved it
            Integer prev = BORDER_REPORTED.put(id, due);
            if (prev == null || prev != due) confirm(siding, dim, ServiceEvent.Type.DEPARTURE_BLOCKED, due, "an international route not approved by every country it passes through");
            return -1;
        }
        CancellationBook book = Cancellations.book();
        var holds = Holds.book();
        if (book.activeCount() == 0 && holds.activeCount() == 0) return due;
        var key = due >= 0 ? new CancellationBook.Key(dim, id, due) : null;
        var cancelBefore = key == null ? null : book.stateOf(key);
        var holdBefore = key == null ? null : holds.stateOf(key);
        boolean sup = book.onDue(dim, id, due);
        int afterCancel = sup ? -1 : due;
        int result = holds.onDue(dim, id, afterCancel, i -> book.stateOf(new CancellationBook.Key(dim, id, i)) == null);
        // Confirmed transitions: MTR's own scheduler tick has now actually suppressed, parked or started the departure.
        if (sup && cancelBefore == CancellationBook.State.PENDING) confirm(siding, dim, ServiceEvent.Type.DEPARTURE_CANCELLED, due, "MTR skipped the departure");
        if (holdBefore == HoldBook.State.PENDING && key != null && holds.stateOf(key) == HoldBook.State.HELD) confirm(siding, dim, ServiceEvent.Type.DEPARTURE_HELD, due, "vehicle held parked past its scheduled time");
        if (result >= 0 && (holdBefore == HoldBook.State.RELEASED && result == due || result != due)) confirm(siding, dim, ServiceEvent.Type.DEPARTURE_RELEASED, result, "vehicle started late", MtrNetwork.lateBy(dim, id, result));
        return result;
    }


    private static final java.util.Map<Long, Integer> BORDER_REPORTED = new java.util.concurrent.ConcurrentHashMap<>();   // siding -> the last blocked departure already announced

    private static void confirm(Siding siding, String dim, ServiceEvent.Type type, int index, String detail) { confirm(siding, dim, type, index, detail, -1); }

    private static void confirm(Siding siding, String dim, ServiceEvent.Type type, int index, String detail, long delayMillis) {
        Long depot = MtrNetwork.depotOfSiding(dim, siding.getId());
        var asset = depot == null ? null : new AssetRef(AssetRef.Kind.DEPOT, dim, depot);
        Events.publish(ServiceEvent.late(type, ServiceEvent.Status.CONFIRMED, dim, depot == null ? "siding:" + Long.toHexString(siding.getId()) : "depot:" + Long.toHexString(depot),
                siding.getId(), index, asset == null ? null : Events.ownerOf(asset), null, detail, delayMillis));
    }

    private static java.lang.reflect.Method iterate;

    /** Replaces MTR's call to its private {@code iterateArrivals}: same call, with cancelled departures filtered out of the consumer. */
    public static void iterateArrivals(Siding siding, long a, long b, long c, long d, Object consumer) {
        try {
            java.lang.reflect.Method m;
            synchronized (SidingHooks.class) {
                if (iterate == null) {
                    iterate = Siding.class.getDeclaredMethod("iterateArrivals", long.class, long.class, long.class, long.class,
                            Class.forName("org.mtr.core.data.Siding$ArrivalConsumer"));
                    iterate.setAccessible(true);
                }
                m = iterate;
            }
            m.invoke(siding, a, b, c, d, filterArrivals(siding, consumer));
        } catch (java.lang.reflect.InvocationTargetException e) {
            sneaky(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("MTR 4.0.5 Siding.iterateArrivals not as pinned: " + e, e);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void sneaky(Throwable t) throws T { throw (T) t; }

    /**
     * Wraps MTR's package-private {@code Siding.ArrivalConsumer} so cancelled departure indices never reach it. The
     * consumer's 8th parameter is the departure index (checked against MTR 4.0.5's bytecode and by a GameTest).
     */
    public static Object filterArrivals(Siding siding, Object consumer) {
        CancellationBook book = Cancellations.book();
        var holds = Holds.book();
        if (consumer == null) return consumer;
        String dim = dimensionOf(siding);
        if (dim == null) return consumer;
        boolean border = BorderEnforcement.blocked(dim, siding.getId());   // not approved by every country: none of this siding's departures run, so none is predicted
        if (!border && !book.hasAnyFor(dim, siding.getId()) && !holds.hasAnyFor(dim, siding.getId())) return consumer;
        long id = siding.getId();
        return Proxy.newProxyInstance(consumer.getClass().getClassLoader(), consumer.getClass().getInterfaces(), (proxy, method, args) -> {
            if ("accept".equals(method.getName()) && args != null && args.length == 9
                    && args[7] instanceof Integer index && (border || book.hidesFromPredictions(dim, id, index) || holds.hidesFromPredictions(dim, id, index))) {
                return null;
            }
            method.setAccessible(true);
            try { return method.invoke(consumer, args); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
        });
    }
}
