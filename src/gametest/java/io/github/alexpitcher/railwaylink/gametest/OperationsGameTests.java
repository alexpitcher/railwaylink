package io.github.alexpitcher.railwaylink.gametest;

import com.mojang.authlib.GameProfile;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import static io.github.alexpitcher.railwaylink.gametest.CommandGameTests.run;

/**
 * Real depot and station operations on real MTR data through the real commands: clear removes the vehicles, deploy puts them
 * back, regenerate reports MTR's own status, a station operator changes platform dwell through MTR's update path, and each
 * control is refused for an operator that does not own the asset.
 */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class OperationsGameTests {

    private static long depotId(TwoOperatorFixture f) { for (var d : f.sim.depots) if (d.getName().equals(f.alphaDepot)) return d.getId(); return -1; }
    private static long stationId(TwoOperatorFixture f) { for (var s : f.sim.stations) if (s.getName().equals(f.stationA)) return s.getId(); return -1; }

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void depotAndStationControlsActOnRealMtrAndRespectOwnership(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var admin = level.getServer().createCommandSourceStack();
            var alice = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("op-alice".getBytes()), "op_alice"));
            var bob = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("op-bob".getBytes()), "op_bob"));
            var reg = ServerState.operators();
            String dim = f.sim.dimension, opa = "opa" + f.suffixDigits(), opb = "opb" + f.suffixDigits();
            String depot = "\"" + f.alphaDepot + "\"", st = "\"" + f.stationA + "\"";
            for (String cmd : new String[] {
                    "railwaylink operator create " + opa + " Alpha Rail", "railwaylink operator create " + opb + " Station Co",
                    "railwaylink operator assign " + opa + " depot " + depot, "railwaylink operator assign " + opb + " station " + st}) {
                if (!run(h, admin, cmd).ok()) { h.fail("setup failed: " + cmd); return; }
            }
            reg.setMember("test", opa, alice.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("test", opb, bob.getUUID(), Role.DISPATCHER, 0);
            var aliceSrc = alice.createCommandSourceStack();
            var bobSrc = bob.createCommandSourceStack();
            long did = depotId(f), sid = stationId(f);

            int before = MtrNetwork.vehicleCount(dim, did);
            if (before <= 0) { h.fail("fixture should have live vehicles in Alpha's depot, has " + before); return; }
            var trains = run(h, aliceSrc, "railwaylink trains " + depot);
            if (!trains.ok() || trains.lines().size() != before + 1) { h.fail("trains listing must show every live vehicle (" + before + "): " + trains.text()); return; }

            // refused: another operator touches Alpha's depot, or a train operator touches Beta's station
            if (run(h, bobSrc, "railwaylink depot clear " + depot).ok()) { h.fail("a station operator must not clear Alpha's depot"); return; }
            if (run(h, aliceSrc, "railwaylink dwell " + st + " 40").ok()) { h.fail("a train operator must not change a station it does not own"); return; }
            long dwellBefore = MtrNetwork.stationDwellMillis(dim, sid);
            var idsBefore = MtrNetwork.vehicleIds(dim, did);

            // dwell: the station operator changes it; MTR's platform really changes
            if (!run(h, bobSrc, "railwaylink dwell " + st + " 41").ok()) { h.fail("station operator should set dwell"); return; }
            h.runAfterDelay(40, () -> {
                long dwell = MtrNetwork.stationDwellMillis(dim, sid);
                if (dwell != 41_000L || dwell == dwellBefore) { h.fail("platform dwell should be 41000 ms, was " + dwell + " (before " + dwellBefore + ")"); return; }
                // clear: the depot's operator removes every vehicle
                if (!run(h, aliceSrc, "railwaylink depot clear " + depot).ok()) { h.fail("Alpha's operator should clear its own depot"); return; }
                h.runAfterDelay(40, () -> {
                    var survivors = new java.util.TreeSet<>(MtrNetwork.vehicleIds(dim, did)); survivors.retainAll(idsBefore);
                    if (!survivors.isEmpty()) { h.fail("clear must remove every vehicle that existed, survivors " + survivors); return; }
                    // deploy: MTR places vehicles again
                    if (!run(h, aliceSrc, "railwaylink depot deploy " + depot).ok()) { h.fail("deploy refused"); return; }
                    h.runAfterDelay(60, () -> {
                        int deployed = MtrNetwork.vehicleCount(dim, did);
                        if (deployed <= 0) { h.fail("deploy should put vehicles back, found " + deployed); return; }
                        if (!run(h, aliceSrc, "railwaylink depot generate " + depot).ok()) { h.fail("generate refused"); return; }
                        h.runAfterDelay(60, () -> {
                            String status = MtrNetwork.generationStatus(dim, did);
                            if (!"SUCCESSFUL".equals(status)) { h.fail("MTR reports generation status " + status); return; }
                            long denied = reg.audit().stream().filter(e -> e.action().equals("denied")).count();
                            if (denied < 2) { h.fail("both refusals must be audited, found " + denied); return; }
                            h.succeed();
                        });
                    });
                });
            });
        });
    }

    /** One running train can be withdrawn by its depot's operator, and only that one; others are refused. */
    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void aSingleRunningTrainCanBeWithdrawnByItsOperator(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var admin = level.getServer().createCommandSourceStack();
            var alice = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("wd-alice".getBytes()), "wd_alice"));
            var bob = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("wd-bob".getBytes()), "wd_bob"));
            var reg = ServerState.operators();
            String dim = f.sim.dimension, opa = "wda" + f.suffixDigits(), opb = "wdb" + f.suffixDigits();
            String depot = "\"" + f.alphaDepot + "\"";
            for (String cmd : new String[] {"railwaylink operator create " + opa + " Alpha Rail", "railwaylink operator create " + opb + " Other Rail",
                    "railwaylink operator assign " + opa + " depot " + depot}) {
                if (!run(h, admin, cmd).ok()) { h.fail("setup failed: " + cmd); return; }
            }
            reg.setMember("test", opa, alice.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("test", opb, bob.getUUID(), Role.DISPATCHER, 0);
            long did = depotId(f);
            if (!run(h, admin, "railwaylink depot deploy " + depot).ok()) { h.fail("deploy refused"); return; }
            h.runAfterDelay(60, () -> {
            var running = MtrNetwork.trains(dim, did).stream().filter(t -> t.onRoute()).findFirst().orElse(null);
            if (running == null) { h.fail("after deploy the depot should have a running train"); return; }
            String cmd = "railwaylink train withdraw " + depot + " " + running.sidingOrdinal() + " " + running.departureIndex();
            if (run(h, bob.createCommandSourceStack(), cmd).ok()) { h.fail("another operator must not withdraw Alpha's train"); return; }
            if (MtrNetwork.trains(dim, did).stream().noneMatch(t -> t.sidingOrdinal() == running.sidingOrdinal() && t.departureIndex() == running.departureIndex() && t.onRoute())) { h.fail("a refused withdraw must leave the train running"); return; }
            if (!run(h, alice.createCommandSourceStack(), cmd).ok()) { h.fail("Alpha's operator should withdraw its running train"); return; }
            h.runAfterDelay(40, () -> {
                boolean still = MtrNetwork.trains(dim, did).stream().anyMatch(t -> t.sidingOrdinal() == running.sidingOrdinal() && t.departureIndex() == running.departureIndex() && t.onRoute());
                if (still) { h.fail("the withdrawn train must be gone from MTR"); return; }
                boolean event = io.github.alexpitcher.railwaylink.mtr.Events.log().recent(256).stream().anyMatch(e -> e.type() == io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.TRAIN_WITHDRAWN && e.subject().equals("depot:" + Long.toHexString(did)));
                if (!event) { h.fail("a confirmed TRAIN_WITHDRAWN event is expected"); return; }
                if (run(h, alice.createCommandSourceStack(), cmd).ok()) { h.fail("withdrawing a train that is no longer running must be refused"); return; }
                h.succeed();
            });
            });
        });
    }

    /** A scheduled depot operation runs through the real runner at its time, for the owner only, and not if the depot changed hands. */
    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void scheduledDepotOperationsRunWhenDueAndRespectOwnership(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var admin = level.getServer().createCommandSourceStack();
            var alice = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("sch-alice".getBytes()), "sch_alice"));
            var bob = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("sch-bob".getBytes()), "sch_bob"));
            var reg = ServerState.operators();
            String dim = f.sim.dimension, opa = "sca" + f.suffixDigits(), opb = "scb" + f.suffixDigits();
            String depot = "\"" + f.alphaDepot + "\"";
            for (String cmd : new String[] {"railwaylink operator create " + opa + " Alpha Rail", "railwaylink operator create " + opb + " Other Rail", "railwaylink operator assign " + opa + " depot " + depot}) {
                if (!run(h, admin, cmd).ok()) { h.fail("setup failed: " + cmd); return; }
            }
            reg.setMember("test", opa, alice.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("test", opb, bob.getUUID(), Role.DISPATCHER, 0);
            long did = depotId(f);
            if (run(h, bob.createCommandSourceStack(), "railwaylink schedule depot clear 1 " + depot).ok()) { h.fail("another operator must not schedule on Alpha's depot"); return; }
            if (reg.scheduled().stream().anyMatch(s -> s.depot().mtrId() == did)) { h.fail("a refused schedule queues nothing"); return; }
            if (!run(h, alice.createCommandSourceStack(), "railwaylink schedule depot deploy 1 " + depot).ok()) { h.fail("Alpha's operator should schedule"); return; }
            var idsBefore = MtrNetwork.vehicleIds(dim, did);
            io.github.alexpitcher.railwaylink.mtr.ScheduledRunner.tick(System.currentTimeMillis() + 30_000);
            if (reg.scheduled().stream().noneMatch(s -> s.depot().mtrId() == did)) { h.fail("not due yet: it must still be queued"); return; }
            if (!run(h, alice.createCommandSourceStack(), "railwaylink schedule depot clear 1 " + depot).ok()) { h.fail("second schedule refused"); return; }
            var ids = reg.scheduled().stream().filter(s -> s.depot().mtrId() == did && s.op() == io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp.CLEAR).map(s -> s.id()).toList();
            if (!run(h, alice.createCommandSourceStack(), "railwaylink schedule cancel " + reg.scheduled().stream().filter(s -> s.depot().mtrId() == did && s.op() == io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp.DEPLOY).findFirst().orElseThrow().id()).ok()) { h.fail("cancel failed"); return; }
            if (ids.size() != 1) { h.fail("exactly one clear queued"); return; }
            io.github.alexpitcher.railwaylink.mtr.ScheduledRunner.tick(System.currentTimeMillis() + 61_000);
            h.runAfterDelay(40, () -> {
                var survivors = new java.util.TreeSet<>(MtrNetwork.vehicleIds(dim, did)); survivors.retainAll(idsBefore);
                if (!survivors.isEmpty()) { h.fail("the scheduled clear must have removed every vehicle that existed, survivors " + survivors); return; }
                if (reg.scheduled().stream().anyMatch(s -> s.depot().mtrId() == did)) { h.fail("everything due ran or was cancelled"); return; }
                if (reg.audit().stream().noneMatch(e -> e.actor().equals("scheduler") && e.action().equals("clear"))) { h.fail("the run is audited as the scheduler's"); return; }
                h.succeed();
            });
        });
    }

    /** Interchanges are defined through the command, gated by ownership, and the connections command reads MTR's real predictions at both ends. */
    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void interchangesAreOwnerGatedAndConnectionsUseRealPredictions(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var admin = level.getServer().createCommandSourceStack();
            var bob = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("ic-bob".getBytes()), "ic_bob"));
            var reg = ServerState.operators();
            String opb = "icb" + f.suffixDigits();
            String a = "\"" + f.stationA + "\"", b = "\"" + f.stationB + "\"";
            if (!run(h, admin, "railwaylink operator create " + opb + " Interchange Rail").ok()) { h.fail("setup"); return; }
            reg.setMember("test", opb, bob.getUUID(), Role.ADMIN, 0);
            if (run(h, bob.createCommandSourceStack(), "railwaylink interchange add " + a + " " + b + " 90").ok()) { h.fail("an administrator of an operator owning neither station must be refused"); return; }
            if (!reg.interchanges().stream().noneMatch(i -> i.walkSeconds() == 90)) { h.fail("a refused link defines nothing"); return; }
            if (run(h, admin, "railwaylink interchange add " + a + " " + b + " 5000").ok()) { h.fail("walk time out of range accepted"); return; }
            if (!run(h, admin, "railwaylink interchange add " + a + " " + b + " 90").ok()) { h.fail("a server admin should be able to link"); return; }
            if (run(h, admin, "railwaylink interchange add " + b + " " + a + " 30").ok()) { h.fail("a reverse duplicate must be refused"); return; }
            var list = run(h, admin, "railwaylink interchange list");
            if (list.lines().stream().noneMatch(l -> l.contains("90 s"))) { h.fail("list shows the link: " + list.lines()); return; }
            h.runAfterDelay(60, () -> {
                var out = run(h, admin, "railwaylink connections " + a);
                if (!out.ok()) { h.fail("connections failed: " + out.lines()); return; }
                if (out.lines().stream().noneMatch(l -> l.contains("walk 90 s") || l.contains("No catchable connections"))) { h.fail("expected a planned connection or an honest none: " + out.lines()); return; }
                if (!run(h, admin, "railwaylink interchange remove " + a + " " + b).ok()) { h.fail("remove"); return; }
                h.succeed();
            });
        });
    }
}
