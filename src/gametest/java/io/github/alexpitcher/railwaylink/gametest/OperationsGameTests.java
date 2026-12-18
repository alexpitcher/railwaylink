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
}
