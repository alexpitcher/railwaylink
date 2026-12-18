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

    @GameTest(template = "empty", timeoutTicks = 800_000)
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
}
