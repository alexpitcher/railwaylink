package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.mtr.Events;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import io.github.alexpitcher.railwaylink.mtr.SidingHooks;
import io.github.alexpitcher.railwaylink.mtr.TrackGate;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mtr.core.operation.DepotOperationByIds;

/**
 * The forbidden rail is on a siding's own leg only (not the depot's main route). Normal departure, MTR's native instant deploy, RailwayLink's
 * deploy and a scheduled deploy must all be refused without a track-access agreement, and all work with one.
 */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class TrackLegsGameTests {
    @GameTest(template = "empty", batch = "track-legs", timeoutTicks = 800_000)
    public static void everyWayOfStartingAServiceHonoursTrackAccessOnSidingLegs(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, trains = "tlt" + f.suffixDigits(), network = "tln" + f.suffixDigits();
            var alpha = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            long depotId = alpha.getId();
            reg.create("t", trains, "Trains", 0); reg.create("t", network, "Network", 0);
            reg.assign("t", trains, new AssetRef(AssetRef.Kind.DEPOT, dim, depotId), 0);
            Set<Long> main = MtrNetwork.pathRailKeys(dim, depotId);
            Set<Long> legsOnly = new LinkedHashSet<>();
            var done = new java.util.concurrent.CountDownLatch(1);
            f.sim.run(() -> { for (var s : alpha.savedRails) legsOnly.addAll(MtrNetwork.railsOfSiding(alpha, s)); done.countDown(); });
            h.runAfterDelay(20, () -> {
                legsOnly.removeAll(main);
                if (legsOnly.isEmpty()) { h.fail("fixture has no rail that is on a siding leg but not on the main route; legs=" + legsOnly); return; }
                for (long k : legsOnly) reg.assign("t", network, new AssetRef(AssetRef.Kind.RAIL, dim, k), 0);
                TrackGate.invalidate();
                int[] due = {-99};
                f.sim.run(() -> due[0] = SidingHooks.filterDue(f.alphaSiding, 0));
                h.runAfterDelay(20, () -> {
                    if (due[0] != -1) { h.fail("a restricted rail only on a siding leg must block the normal departure, got " + due[0]); return; }
                    final int baseline = MtrNetwork.vehicleCount(dim, depotId);
                    // 1. native instant deploy (MTR's own entry point)
                    f.sim.run(() -> { var r = new DepotOperationByIds(); r.addDepotId(depotId); r.instantDeploy(f.sim); });
                    // 2. RailwayLink's deploy (dashboard/command path), 3. scheduled deploy (same checked path)
                    var checked = new java.util.concurrent.atomic.AtomicReference<MtrNetwork.Outcome>();
                    MtrNetwork.depotOperationChecked(dim, depotId, DepotOp.DEPLOY, checked::set);
                    h.runAfterDelay(40, () -> {
                        int vehicles = MtrNetwork.vehicleCount(dim, depotId);
                        if (vehicles != baseline) { h.fail("no deploy path may place vehicles over restricted track, vehicles=" + vehicles + " baseline=" + baseline + " checked=" + checked.get()); return; }
                        var out = checked.get();
                        if (out == null || out.applied() || !out.detail().contains("no track access")) { h.fail("the checked/scheduled deploy must be refused for track access: " + out); return; }
                        long blocked = Events.log().recent(256).stream().filter(e -> e.type() == ServiceEvent.Type.DEPARTURE_BLOCKED && e.subject().equals("depot:" + Long.toHexString(depotId)) && e.detail().startsWith("instant deploy refused")).count();
                        if (blocked < 1) { h.fail("MTR native instant deploy must be intercepted and reported (the checked path reports nothing itself)"); return; }
                        var g = reg.grantTrackAccess("t", network, trains, dim, 0, System.currentTimeMillis());
                        TrackGate.invalidate();
                        int[] due2 = {-99};
                        f.sim.run(() -> due2[0] = SidingHooks.filterDue(f.alphaSiding, 0));
                        f.sim.run(() -> { var r = new DepotOperationByIds(); r.addDepotId(depotId); r.instantDeploy(f.sim); });
                        var ok = new java.util.concurrent.atomic.AtomicReference<MtrNetwork.Outcome>();
                        int[] nativeAfter = {-1};
                        h.runAfterDelay(10, () -> nativeAfter[0] = MtrNetwork.vehicleCount(dim, depotId));
                        MtrNetwork.depotOperationChecked(dim, depotId, DepotOp.DEPLOY, ok::set);
                        h.runAfterDelay(40, () -> {
                            if (nativeAfter[0] <= baseline) { h.fail("with an agreement MTR native instant deploy must place vehicles (else the refusal above proves nothing): " + nativeAfter[0] + " vs " + baseline); return; }
                            if (due2[0] != 0) { h.fail("with an agreement the departure runs, got " + due2[0]); return; }
                            if (ok.get() == null || !ok.get().applied()) { h.fail("with an agreement the deploy works: " + ok.get()); return; }
                            if (MtrNetwork.vehicleCount(dim, depotId) <= baseline) { h.fail("and places vehicles"); return; }
                            h.succeed();
                        });
                    });
                });
            });
        });
    }

    /** A state the gate cannot establish refuses; it never becomes a permit. */
    @GameTest(template = "empty", batch = "track-legs-unknown", timeoutTicks = 800_000)
    public static void unverifiableTrackStateRefusesAndNeverBlocksTheServerThread(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension;
            reg.create("t", "tlu" + f.suffixDigits(), "U", 0);
            reg.assign("t", "tlu" + f.suffixDigits(), new AssetRef(AssetRef.Kind.RAIL, dim, 123L), 0); // some owned track, so the gate is active
            // an unknown siding on a dimension MTR has no simulator for
            if (!TrackGate.blocks("minecraft/nowhere", 5, 1)) { h.fail("a siding whose track state cannot be established must be refused, not permitted"); return; }
            if (TrackGate.stateOf("minecraft/nowhere", 5) != TrackGate.State.UNKNOWN) { h.fail("and it is reported as unknown, not ok"); return; }
            // server-thread readers return immediately even while the simulator thread is busy and holds nothing they need
            var release = new java.util.concurrent.CountDownLatch(1);
            f.sim.run(() -> { try { release.await(2, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { } });
            long t0 = System.nanoTime();
            for (int i = 0; i < 50; i++) TrackGate.wouldBlock(dim, f.alphaSiding.getId());
            long ms = (System.nanoTime() - t0) / 1_000_000;
            release.countDown();
            if (ms > 500) { h.fail("server-thread track checks must not wait on a busy simulator (took " + ms + " ms)"); return; }
            h.succeed();
        });
    }
}
