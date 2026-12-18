package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.mtr.Cancellations;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.mtr.core.data.Siding;
import org.mtr.core.data.Vehicle;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectObjectImmutablePair;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongArrayList;
import org.mtr.core.data.Route;

/** Issue #2: cancelling one scheduled departure must stop that one real vehicle and nothing adjacent, and change predictions. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class CancelDepartureGameTests {
    static final Logger LOG = LogManager.getLogger("RailwayLinkCancel");

    static String describe(Siding sd) {
        StringBuilder sb = new StringBuilder();
        for (Vehicle v : MtrAccess.vehicles(sd)) sb.append("[idx=").append(v.getDepartureIndex()).append(" onRoute=").append(v.getIsOnRoute()).append("]");
        return sb.toString();
    }

    static long timeOfDay(org.mtr.core.simulation.Simulator sim) {
        long per = sim.getGameMillisPerDay();
        return Math.floorMod(sim.getCurrentMillis() - sim.getMillisOfGameMidnight(), per);
    }

    /** Predictions MTR would publish for a siding: platform id -> departure millis of its route's first stop. */
    static java.util.Set<Long> predictions(Siding sd, long now) {
        Long2ObjectOpenHashMap<ObjectObjectImmutablePair<Route, LongArrayList>> map = new Long2ObjectOpenHashMap<>();
        sd.getDeparturesForDirections(now, map);
        java.util.Set<Long> all = new java.util.TreeSet<>();
        map.forEach((k, v) -> all.addAll(v.right()));
        return all;
    }

    static boolean started(Siding sd, long index) {
        for (Vehicle v : MtrAccess.vehicles(sd)) if (v.getIsOnRoute() && v.getDepartureIndex() == index) return true;
        return false;
    }

    /** Absolute time (MTR millis) of departure {@code index} in the current cycle, by MTR's own rule in Siding.matchDeparture. */
    static long instantOf(org.mtr.core.simulation.Simulator sim, LongArrayList dep, int index) {
        long cycle = sim.getGameMillisPerDay();
        long offset = (sim.getCurrentMillis() - dep.getLong(0)) / cycle * cycle;
        return dep.getLong(index) + offset;
    }

    static java.util.Set<Integer> onRoute(Siding sd) {
        java.util.Set<Integer> out = new java.util.TreeSet<>();
        for (Vehicle v : MtrAccess.vehicles(sd)) if (v.getIsOnRoute()) out.add((int) v.getDepartureIndex());
        return out;
    }

    static void sample(GameTestHelper h, TwoOperatorFixture f, java.util.Set<Integer> alpha, java.util.Set<Integer> beta, int tick, Runnable done) {
        h.runAfterDelay(1, () -> {
            f.sim.run(() -> { alpha.addAll(onRoute(f.alphaSiding)); beta.addAll(onRoute(f.betaSiding)); });
            if (tick < 4000) sample(h, f, alpha, beta, tick + 1, done); else done.run();
        });
    }

    static void setCurrentMillis(org.mtr.core.simulation.Simulator sim, long value) {
        try {
            var m = org.mtr.core.data.Data.class.getDeclaredMethod("setCurrentMillis", long.class);
            m.setAccessible(true);
            m.invoke(sim, value);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    /**
     * Issue #2. MTR's own scheduler is made to replay a short stretch of time (the same catch-up it performs after a lag
     * spike) that contains three real departures, with Beta's middle one cancelled:
     * <ul>
     *   <li>Beta #b (cancelled) must NOT start its vehicle;</li>
     *   <li>Beta #c, the next one, must start (the cancellation does not leak to a neighbour);</li>
     *   <li>Alpha #a, the other depot's departure closest in time to #b, must start (other operator unaffected);</li>
     *   <li>the cancellation is consumed exactly once, and Beta's predictions lost #b (all its repeats) and nothing else.</li>
     * </ul>
     */
    // Batched alone: this test rewinds MTR's shared simulator clock, so no other test may run beside it.
    @GameTest(template = "empty", batch = "rewind-cancel", timeoutTicks = 800_000)
    public static void cancellingOneDepartureStopsOnlyThatRealVehicle(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var sim = f.sim;
            long perDay = sim.getGameMillisPerDay();
            var betaDep = MtrAccess.departures(f.betaSiding);
            var alphaDep = MtrAccess.departures(f.alphaSiding);
            long now = sim.getCurrentMillis();
            // Beta departures that were due 3..20 s ago, in order of time.
            java.util.List<Integer> recent = new java.util.ArrayList<>();
            for (int i = 0; i < betaDep.size(); i++) {
                long ago = now - instantOf(sim, betaDep, i);
                if (ago > 3_000 && ago < 100_000) recent.add(i);
            }
            recent.sort((x, y) -> Long.compare(instantOf(sim, betaDep, x), instantOf(sim, betaDep, y)));
            LOG.info("recent beta departures (3-100 s ago): {}", recent);
            // Need two at least 3 s apart so MTR's 1 s catch-up steps cannot fold them together.
            int b = -1, c = -1;
            for (int i = 0; i < recent.size() && c < 0; i++) for (int j = i + 1; j < recent.size(); j++) {
                if (instantOf(sim, betaDep, recent.get(j)) - instantOf(sim, betaDep, recent.get(i)) >= 3_000) { b = recent.get(i); c = recent.get(j); break; }
            }
            if (b < 0) { h.fail("fixture has no two Beta departures 3 s apart in the last 100 s; recent=" + recent); return; }
            long xb = instantOf(sim, betaDep, b), xc = instantOf(sim, betaDep, c);
            int a = -1;
            for (int i = 0; i < alphaDep.size(); i++) {
                long d = Math.abs(instantOf(sim, alphaDep, i) - xb);
                long ago = now - instantOf(sim, alphaDep, i);
                if (ago < 3_000 || ago > 100_000) continue;
                if (a < 0 || d < Math.abs(instantOf(sim, alphaDep, a) - xb)) a = i;
            }
            long da = a < 0 ? Long.MAX_VALUE : instantOf(sim, alphaDep, a);
            LOG.info("plan: cancel beta#{} ({} s ago), control beta#{} ({} s ago), alpha#{} ({} s ago)", b, (now - xb) / 1000.0, c, (now - xc) / 1000.0, a, (now - da) / 1000.0);
            if (a < 0 || da > now || now - da > 100_000) { h.fail("no Alpha departure within the replayed window"); return; }
            final int cancelIdx = b, controlIdx = c, alphaIdx = a;
            final long rewindTo = Math.min(Math.min(xb, xc), da) - 1_500;

            var book = Cancellations.book();
            var key = new CancellationBook.Key(sim.dimension, f.betaSiding.getId(), cancelIdx);
            var betaBefore = predictions(f.betaSiding, now);
            var alphaBefore = predictions(f.alphaSiding, now);
            if (book.cancel(key) != CancellationBook.Outcome.ACCEPTED) { h.fail("cancel not accepted"); return; }
            if (book.cancel(key) != CancellationBook.Outcome.ALREADY_PENDING) { h.fail("second cancel must be idempotent"); return; }
            var betaAfter = predictions(f.betaSiding, now);
            var alphaAfter = predictions(f.alphaSiding, now);
            var removed = new java.util.TreeSet<>(betaBefore);
            removed.removeAll(betaAfter);
            LOG.info("predictions: beta before={} after={} removed={} alpha before={} after={}", betaBefore.size(), betaAfter.size(), removed.size(), alphaBefore.size(), alphaAfter.size());
            if (removed.isEmpty()) { h.fail("cancelled departure still appears in Beta's predictions"); return; }
            long mod = Math.floorMod(removed.first(), perDay);
            for (long r : removed) if (Math.floorMod(r, perDay) != mod) { h.fail("removed predictions are not all one departure"); return; }
            if (!alphaBefore.equals(alphaAfter)) { h.fail("Alpha's predictions must be unchanged"); return; }
            if (!betaAfter.stream().allMatch(betaBefore::contains)) { h.fail("cancelling must not add predictions"); return; }

            // Make MTR's own scheduler replay the stretch of time that holds the three departures.
            sim.run(() -> setCurrentMillis(sim, rewindTo));
            var alphaRan = new java.util.TreeSet<Integer>();
            var betaRan = new java.util.TreeSet<Integer>();
            sample(h, f, alphaRan, betaRan, 0, () -> {
                LOG.info("result: alpha started {} beta started {} history={}", alphaRan, betaRan, book.applied());
                if (betaRan.contains(cancelIdx)) { h.fail("Beta's cancelled departure " + cancelIdx + " started a vehicle: " + betaRan); return; }
                if (!betaRan.contains(controlIdx)) { h.fail("Beta's next departure " + controlIdx + " must run: " + betaRan); return; }
                if (!alphaRan.contains(alphaIdx)) { h.fail("Alpha's adjacent departure " + alphaIdx + " must run: " + alphaRan); return; }
                if (book.stateOf(key) != null || book.applied().size() != 1) { h.fail("cancellation must be consumed exactly once: " + book.applied()); return; }
                var cancelled = io.github.alexpitcher.railwaylink.mtr.Events.log().recent(100).stream().filter(e -> e.type() == io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.DEPARTURE_CANCELLED && e.sidingId() == f.betaSiding.getId()).toList();
                if (cancelled.size() != 1 || cancelled.get(0).departureIndex() != cancelIdx || cancelled.get(0).status() != io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Status.CONFIRMED) { h.fail("exactly one CONFIRMED cancel event for the cancelled departure expected, got " + cancelled); return; }
                h.succeed();
            });
        });
    }
}
