package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.mtr.Events;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import io.github.alexpitcher.railwaylink.mtr.SidingHooks;
import io.github.alexpitcher.railwaylink.mtr.TrackGate;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** A service whose path runs over another operator's track is blocked at the real MTR scheduler hook, until an agreement permits it. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class TrackAccessGameTests {

    /** Calls MTR's departure hook for Alpha's siding on the simulator thread (which the server tick drives), then continues with its answer. */
    private static void due(GameTestHelper h, TwoOperatorFixture f, int index, java.util.function.IntConsumer then) {
        int[] out = {-99};
        f.sim.run(() -> out[0] = SidingHooks.filterDue(f.alphaSiding, index));
        h.runAfterDelay(20, () -> then.accept(out[0]));
    }

    @GameTest(template = "empty", batch = "track-rails", timeoutTicks = 800_000)
    public static void servicesNeedAccessToOtherOperatorsTrack(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, trains = "tat" + f.suffixDigits(), network = "tan" + f.suffixDigits();
            var alpha = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            reg.create("t", trains, "Trains", 0); reg.create("t", network, "Network", 0);
            reg.assign("t", trains, new AssetRef(AssetRef.Kind.DEPOT, dim, alpha.getId()), 0);
            var keys = MtrNetwork.pathRailKeys(dim, alpha.getId());
            if (keys.isEmpty()) { h.fail("Alpha's generated path should use rails"); return; }
            final int idx = 0;
            TrackGate.invalidate();
            due(h, f, idx, r1 -> {
                if (r1 != idx) { h.fail("with no owned track the departure runs, got " + r1); return; }
                for (long k : keys) reg.assign("t", network, new AssetRef(AssetRef.Kind.RAIL, dim, k), 0);
                TrackGate.invalidate();
                due(h, f, idx, r2 -> {
                    if (r2 != -1) { h.fail("running over another operator's track without access must be blocked, got " + r2); return; }
                    due(h, f, idx, r3 -> { // a repeat must not report again
                        long blocked = Events.log().recent(256).stream().filter(e -> e.type() == ServiceEvent.Type.DEPARTURE_BLOCKED && e.sidingId() == f.alphaSiding.getId() && e.departureIndex() == idx).count();
                        if (blocked != 1) { h.fail("exactly one DEPARTURE_BLOCKED event expected, saw " + blocked); return; }
                        var g = reg.grantTrackAccess("t", network, trains, dim, 0, System.currentTimeMillis());
                        TrackGate.invalidate();
                        due(h, f, idx, r4 -> {
                            if (r4 != idx) { h.fail("with a track-access agreement it runs, got " + r4); return; }
                            reg.revokeAgreement("t", g.id(), System.currentTimeMillis());
                            TrackGate.invalidate();
                            due(h, f, idx, r5 -> {
                                if (r5 != -1) { h.fail("after revocation it is blocked again, got " + r5); return; }
                                h.succeed();
                            });
                        });
                    });
                });
            });
        });
    }

    /** A released departure goes through the same checks as a due one: no track access, no start; the release is kept, not spent. */
    @GameTest(template = "empty", batch = "track-rails-released", timeoutTicks = 800_000)
    public static void aReleasedDepartureStillNeedsTrackAccessAndCancellationWins(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, trains = "trl" + f.suffixDigits(), network = "tnl" + f.suffixDigits();
            var alpha = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            var depotRef = new AssetRef(AssetRef.Kind.DEPOT, dim, alpha.getId());
            reg.create("t", trains, "Trains", 0); reg.create("t", network, "Network", 0);
            reg.assign("t", trains, depotRef, 0);
            var keys = MtrNetwork.pathRailKeys(dim, alpha.getId());
            long sid = f.alphaSiding.getId();
            var holds = io.github.alexpitcher.railwaylink.mtr.Holds.book();
            var released = new io.github.alexpitcher.railwaylink.core.cancel.CancellationBook.Key(dim, sid, 1);
            var cancelled = new io.github.alexpitcher.railwaylink.core.cancel.CancellationBook.Key(dim, sid, 2);
            TrackGate.invalidate();
            holds.hold(released); holds.hold(cancelled);
            due(h, f, 1, r1 -> {
                if (r1 != -1) { h.fail("a due held departure stays parked, got " + r1); return; }
                due(h, f, 2, r1b -> {
                    if (r1b != -1) { h.fail("second held departure stays parked, got " + r1b); return; }
                    // someone else now owns the track and there is no agreement
                    for (long k : keys) reg.assign("t", network, new AssetRef(AssetRef.Kind.RAIL, dim, k), 0);
                    TrackGate.invalidate();
                    holds.release(released); holds.release(cancelled); // only now: MTR's own scheduler is calling the hook on this siding too
                    // cancel the second while it is released-but-not-started: cancellation wins
                    var res = io.github.alexpitcher.railwaylink.core.control.ServiceControls.cancel(reg, io.github.alexpitcher.railwaylink.mtr.Cancellations.book(), holds, "test", null, true, depotRef, dim, sid, 2, System.currentTimeMillis());
                    if (res != io.github.alexpitcher.railwaylink.core.control.ServiceControls.Result.CANCELLED_WHILE_HELD) { h.fail("cancelling a released departure: " + res); return; }
                    due(h, f, -1, r2 -> {
                        if (r2 != -1) { h.fail("a released departure must not start over another operator's track, got " + r2); return; }
                        if (holds.stateOf(released) != io.github.alexpitcher.railwaylink.core.cancel.HoldBook.State.RELEASED) { h.fail("the blocked release must not be consumed"); return; }
                        if (Events.log().recent(256).stream().anyMatch(e -> e.type() == ServiceEvent.Type.DEPARTURE_RELEASED && e.sidingId() == sid && e.departureIndex() == 1)) { h.fail("no DEPARTURE_RELEASED may be confirmed for a start that was refused"); return; }
                        var g = reg.grantTrackAccess("t", network, trains, dim, 0, System.currentTimeMillis());
                        TrackGate.invalidate();
                        due(h, f, -1, r3 -> {
                            boolean startedLate = r3 == 1 || holds.started().stream().anyMatch(s -> s.key().equals(released)); // MTR's own scheduler may have got there first
                            if (!startedLate) { h.fail("with access the released departure (and never the cancelled one) starts late, got " + r3 + " state=" + holds.stateOf(released) + " cancelledState=" + holds.stateOf(cancelled) + " agreements=" + reg.agreements()); return; }
                            due(h, f, -1, r4 -> {
                                if (r4 == 2 || holds.started().stream().anyMatch(s -> s.key().equals(cancelled))) { h.fail("the cancelled departure must never be released later, got " + r4); return; }
                                h.succeed();
                            });
                        });
                    });
                });
            });
        });
    }

    private static boolean hasAlpha(java.util.List<io.github.alexpitcher.railwaylink.core.board.Board.Arrival> l) { return l.stream().anyMatch(a -> a.routeName() != null && a.routeName().startsWith("Alpha")); }

    /** Passengers are not shown departures that cannot leave: MTR's own predictions lose a blocked depot's services and get them back with access. */
    @GameTest(template = "empty", batch = "track-rails-predictions", timeoutTicks = 800_000)
    public static void predictionsDropServicesThatCannotRunForLackOfTrackAccess(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, trains = "tpr" + f.suffixDigits(), network = "tpn" + f.suffixDigits();
            var alpha = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            var station = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            reg.create("t", trains, "Trains", 0); reg.create("t", network, "Network", 0);
            reg.assign("t", trains, new AssetRef(AssetRef.Kind.DEPOT, dim, alpha.getId()), 0);
            var keys = MtrNetwork.pathRailKeys(dim, alpha.getId());
            TrackGate.invalidate();
            awaitAlpha(h, dim, station.getId(), true, 25, () -> {
                for (long k : keys) reg.assign("t", network, new AssetRef(AssetRef.Kind.RAIL, dim, k), 0);
                TrackGate.invalidate();
                awaitAlpha(h, dim, station.getId(), false, 25, () -> {
                    reg.grantTrackAccess("t", network, trains, dim, 0, System.currentTimeMillis());
                    TrackGate.invalidate();
                    awaitAlpha(h, dim, station.getId(), true, 25, h::succeed);
                });
            });
        });
    }

    private static void awaitAlpha(GameTestHelper h, String dim, long stationId, boolean expected, int tries, Runnable then) {
        if (hasAlpha(MtrNetwork.arrivals(dim, stationId, 24)) == expected) { then.run(); return; }
        if (tries <= 0) { h.fail("Alpha's services " + (expected ? "should be predicted" : "must not be predicted while they cannot run")); return; }
        h.runAfterDelay(10, () -> awaitAlpha(h, dim, stationId, expected, tries - 1, then));
    }
}
