package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.core.cancel.HoldBook;
import io.github.alexpitcher.railwaylink.mtr.Holds;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import static io.github.alexpitcher.railwaylink.gametest.CancelDepartureGameTests.instantOf;
import static io.github.alexpitcher.railwaylink.gametest.CancelDepartureGameTests.sample;
import static io.github.alexpitcher.railwaylink.gametest.CancelDepartureGameTests.setCurrentMillis;

/**
 * Hold/release: a held departure keeps its real vehicle parked while its neighbours run, and the same vehicle leaves late
 * once released. Same MTR time replay as the cancel test.
 */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class HoldReleaseGameTests {
    private static final Logger LOG = LogManager.getLogger("RailwayLinkHold");

    // Batched alone: this test rewinds MTR's shared simulator clock, so no other test may run beside it.
    @GameTest(template = "empty", batch = "rewind-hold", timeoutTicks = 800_000)
    public static void heldDepartureWaitsThenLeavesLateWhenReleased(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var sim = f.sim;
            var betaDep = MtrAccess.departures(f.betaSiding);
            var alphaDep = MtrAccess.departures(f.alphaSiding);
            long now = sim.getCurrentMillis();
            java.util.List<Integer> recent = new java.util.ArrayList<>();
            for (int i = 0; i < betaDep.size(); i++) {
                long ago = now - instantOf(sim, betaDep, i);
                if (ago > 3_000 && ago < 100_000) recent.add(i);
            }
            recent.sort((x, y) -> Long.compare(instantOf(sim, betaDep, x), instantOf(sim, betaDep, y)));
            int b = -1, c = -1;
            for (int i = 0; i < recent.size() && c < 0; i++) for (int j = i + 1; j < recent.size(); j++) {
                if (instantOf(sim, betaDep, recent.get(j)) - instantOf(sim, betaDep, recent.get(i)) >= 3_000) { b = recent.get(i); c = recent.get(j); break; }
            }
            if (b < 0) { h.fail("fixture has no two Beta departures 3 s apart in the last 100 s; recent=" + recent); return; }
            long xb = instantOf(sim, betaDep, b), xc = instantOf(sim, betaDep, c);
            int a = -1;
            for (int i = 0; i < alphaDep.size(); i++) {
                long ago = now - instantOf(sim, alphaDep, i);
                if (ago < 3_000 || ago > 100_000) continue;
                if (a < 0 || Math.abs(instantOf(sim, alphaDep, i) - xb) < Math.abs(instantOf(sim, alphaDep, a) - xb)) a = i;
            }
            if (a < 0) { h.fail("no Alpha departure within the replayed window"); return; }
            final int holdIdx = b, controlIdx = c, alphaIdx = a;
            final long rewindTo = Math.min(Math.min(xb, xc), instantOf(sim, alphaDep, a)) - 1_500;
            LOG.info("plan: hold beta#{}, control beta#{}, alpha#{}", b, c, a);

            var holds = Holds.book();
            var key = new CancellationBook.Key(sim.dimension, f.betaSiding.getId(), holdIdx);
            if (holds.hold(key) != HoldBook.Outcome.ACCEPTED) { h.fail("hold not accepted"); return; }
            if (holds.hold(key) != HoldBook.Outcome.ALREADY_HELD) { h.fail("second hold must be idempotent"); return; }

            sim.run(() -> setCurrentMillis(sim, rewindTo));
            var alphaRan = new java.util.TreeSet<Integer>();
            var betaRan = new java.util.TreeSet<Integer>();
            sample(h, f, alphaRan, betaRan, 0, () -> {
                LOG.info("phase 1 (held): alpha started {} beta started {} hold state {}", alphaRan, betaRan, holds.stateOf(key));
                if (betaRan.contains(holdIdx)) { h.fail("held departure " + holdIdx + " started a vehicle: " + betaRan); return; }
                if (!betaRan.contains(controlIdx)) { h.fail("Beta's next departure " + controlIdx + " must run: " + betaRan); return; }
                if (!alphaRan.contains(alphaIdx)) { h.fail("Alpha's adjacent departure " + alphaIdx + " must run: " + alphaRan); return; }
                if (holds.stateOf(key) != HoldBook.State.HELD) { h.fail("hold must be HELD after its time passed, was " + holds.stateOf(key)); return; }
                var evs = io.github.alexpitcher.railwaylink.mtr.Events.log().recent(100);
                var held1 = evs.stream().filter(e -> e.type() == io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.DEPARTURE_HELD && e.sidingId() == f.betaSiding.getId()).toList();
                if (held1.size() != 1 || held1.get(0).departureIndex() != holdIdx || held1.get(0).status() != io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Status.CONFIRMED) { h.fail("expected one CONFIRMED held event for #" + holdIdx + ": " + held1); return; }
                if (holds.release(key) != HoldBook.Outcome.RELEASING) { h.fail("release not accepted"); return; }
                var betaLate = new java.util.TreeSet<Integer>();
                var alphaLate = new java.util.TreeSet<Integer>();
                sample(h, f, alphaLate, betaLate, 3000, () -> {
                    LOG.info("phase 2 (released): beta started {} history={} state={} vehicles={}", betaLate, holds.started(), holds.stateOf(key), CancelDepartureGameTests.describe(f.betaSiding));
                    if (!betaLate.contains(holdIdx)) { h.fail("released departure " + holdIdx + " never started: " + betaLate); return; }
                    if (holds.stateOf(key) != null || holds.started().stream().filter(s -> s.key().equals(key)).count() != 1) { h.fail("hold must be consumed exactly once: " + holds.started()); return; }
                    var rel = io.github.alexpitcher.railwaylink.mtr.Events.log().recent(100).stream().filter(e -> e.type() == io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.DEPARTURE_RELEASED && e.sidingId() == f.betaSiding.getId()).toList();
                    if (rel.size() != 1 || rel.get(0).departureIndex() != holdIdx || rel.get(0).status() != io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Status.CONFIRMED) { h.fail("expected one CONFIRMED started-late event for #" + holdIdx + ": " + rel); return; }
                    long delay = rel.get(0).delayMillis();
                    if (delay < 0) { h.fail("a released departure must carry the delay measured from MTR's clock, got " + delay + ": " + rel.get(0).toJson()); return; }
                    LOG.info("phase 2: released event carries delayMillis={}", delay);
                    h.succeed();
                });
            });
        });
    }
}
