package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.core.cancel.HoldBook;
import io.github.alexpitcher.railwaylink.core.cancel.Pins;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.mtr.ActiveControls;
import io.github.alexpitcher.railwaylink.mtr.Cancellations;
import io.github.alexpitcher.railwaylink.mtr.Events;
import io.github.alexpitcher.railwaylink.mtr.Holds;
import io.github.alexpitcher.railwaylink.mtr.IntentPins;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** A pending cancel or hold belongs to the occurrence it was set for: it is dropped, with an event and an audit line, rather than retarget. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class IntentPinGameTests {
    @GameTest(template = "empty", batch = "intent-pins", timeoutTicks = 800_000)
    public static void pendingControlsAreDroppedWhenTheirOccurrenceHasChangedOrPassed(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var sim = f.sim;
            long siding = f.alphaSiding.getId();
            var deps = MtrAccess.departures(f.alphaSiding);
            if (deps.size() < 4) { h.fail("fixture needs at least 4 departures"); return; }
            var valid = new CancellationBook.Key(sim.dimension, siding, 0);
            var retimed = new CancellationBook.Key(sim.dimension, siding, 1);
            var passed = new CancellationBook.Key(sim.dimension, siding, 2);
            var heldStale = new CancellationBook.Key(sim.dimension, siding, 3);
            Cancellations.book().cancel(valid);
            Cancellations.book().cancel(retimed);
            Cancellations.book().cancel(passed);
            Holds.book().hold(heldStale);
            for (var k : new CancellationBook.Key[] {valid, retimed, passed, heldStale}) IntentPins.pin(sim.dimension, siding, k.departureIndex());
            if (IntentPins.pins().get(valid) == null) { h.fail("a control requested through the actions must be pinned"); return; }
            long now = sim.getCurrentMillis();
            // The timetable of #1 and #3 changed since they were requested; #2's occurrence is long past; #0 is untouched.
            var p1 = IntentPins.pins().get(retimed);
            IntentPins.pins().put(retimed, new Pins.Pin(p1.dueMillis(), p1.time() + 7_000));
            var p2 = IntentPins.pins().get(passed);
            IntentPins.pins().put(passed, new Pins.Pin(now - 3 * sim.getGameMillisPerDay(), p2.time()));
            var p3 = IntentPins.pins().get(heldStale);
            IntentPins.pins().put(heldStale, new Pins.Pin(p3.dueMillis(), p3.time() + 1));
            long before = Events.log().lastSequence();
            sim.run(() -> IntentPins.sweep(sim));
            h.runAfterDelay(40, () -> {
                if (Cancellations.book().stateOf(valid) != CancellationBook.State.PENDING) { h.fail("an untouched pinned cancel must survive"); return; }
                if (Cancellations.book().stateOf(retimed) != null) { h.fail("a cancel whose timetable changed must be dropped"); return; }
                if (Cancellations.book().stateOf(passed) != null) { h.fail("a cancel whose occurrence passed must be dropped"); return; }
                if (Holds.book().stateOf(heldStale) != null) { h.fail("a hold whose timetable changed must be dropped"); return; }
                long expired = Events.log().recent(200).stream().filter(e -> e.sequence() > before && e.type() == ServiceEvent.Type.CONTROL_EXPIRED && e.sidingId() == siding).count();
                if (expired != 3) { h.fail("expected 3 CONTROL_EXPIRED events, got " + expired); return; }
                if (io.github.alexpitcher.railwaylink.ServerState.operators().audit().stream().noneMatch(e -> e.action().equals("control-expired"))) { h.fail("the drop must be audited"); return; }
                Cancellations.book().reinstate(valid);
                IntentPins.pins().remove(valid);
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty", batch = "intent-pins-list", timeoutTicks = 800_000)
    public static void activeControlsAreListedWhereverTheyFallInTheTimetable(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var deps = MtrAccess.departures(f.alphaSiding);
            int last = deps.size() - 1;
            var key = new CancellationBook.Key(f.sim.dimension, f.alphaSiding.getId(), last);
            var far = MtrNetwork.upcoming(f.sim.dimension, alphaDepotId(f), 1);
            Cancellations.book().cancel(key);
            var listed = ActiveControls.of(f.sim.dimension, alphaDepotId(f));
            Cancellations.book().reinstate(key);
            if (listed.stream().noneMatch(e -> e.index() == last && e.kind().equals("cancelled"))) { h.fail("a cancel on any departure must be listed: " + listed + " window " + far); return; }
            var stale = new CancellationBook.Key(f.sim.dimension, f.alphaSiding.getId(), deps.size() + 50);
            Cancellations.book().cancel(stale);
            var listed2 = ActiveControls.of(f.sim.dimension, alphaDepotId(f));
            Cancellations.book().reinstate(stale);
            if (listed2.stream().noneMatch(e -> e.index() == deps.size() + 50 && e.inMillis() < 0)) { h.fail("a control left over from an old timetable must be listed as such: " + listed2); return; }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "intent-pins-reset", timeoutTicks = 800_000)
    public static void runtimeStateIsWipedForAnotherServer(GameTestHelper h) {
        // Wipe only what is global and recoverable; the live fixture below proves restore works afterwards.
        var k = new CancellationBook.Key("minecraft/overworld", 99, 1);
        Cancellations.book().cancel(k);
        Holds.book().hold(new CancellationBook.Key("minecraft/overworld", 99, 2));
        IntentPins.pins().put(k, new Pins.Pin(1, 1));
        Events.publish(ServiceEvent.of(ServiceEvent.Type.CONTROL_EXPIRED, ServiceEvent.Status.CONFIRMED, "minecraft/overworld", "x", 99, 1, null, null, "marker"));
        io.github.alexpitcher.railwaylink.mtr.RuntimeState.reset();
        if (Cancellations.book().activeCount() != 0 || Holds.book().activeCount() != 0) { h.fail("books must be empty after a reset"); return; }
        if (!IntentPins.pins().snapshot().isEmpty()) { h.fail("pins must be empty after a reset"); return; }
        if (Events.log().recent(500).stream().anyMatch(e -> "marker".equals(e.detail()))) { h.fail("the event journal must be empty after a reset"); return; }
        h.succeed();
    }

    private static long alphaDepotId(TwoOperatorFixture f) {
        for (var d : f.sim.depots) if (d.getName().equals(f.alphaDepot)) return d.getId();
        return -1;
    }
}
