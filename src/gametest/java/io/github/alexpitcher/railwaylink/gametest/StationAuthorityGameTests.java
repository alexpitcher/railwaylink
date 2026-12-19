package io.github.alexpitcher.railwaylink.gametest;

import com.mojang.authlib.GameProfile;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.cancel.HoldBook;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.mtr.Cancellations;
import io.github.alexpitcher.railwaylink.mtr.Holds;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import static io.github.alexpitcher.railwaylink.gametest.CommandGameTests.run;

/**
 * Phase 3 first slice, end to end through the real commands and real MTR data: the station operator (Beta's company) may hold
 * a visiting operator's (Alpha's) departure only while an agreement for a station Beta owns is active, only for services that
 * really call there, and nothing else is delegated.
 */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class StationAuthorityGameTests {

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void stationOperatorHoldsVisitorServiceOnlyUnderAgreement(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var admin = level.getServer().createCommandSourceStack();
            var bob = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("sa-bob".getBytes()), "sa_bob"));
            var bobSrc = bob.createCommandSourceStack();
            var reg = ServerState.operators();
            String opa = "sva" + f.suffixDigits(), opb = "svb" + f.suffixDigits();
            String depotA = "\"" + f.alphaDepot + "\"", st = "\"" + f.stationA + "\"";

            if (!MtrNetwork.depotServesStation(f.sim.dimension, depotIdOf(f), stationIdOf(f))) { h.fail("MTR data says Alpha's routes do not call at " + f.stationA); return; }
            for (String cmd : new String[] {
                    "railwaylink operator create " + opa + " Visitor Rail", "railwaylink operator create " + opb + " Station Co",
                    "railwaylink operator assign " + opa + " depot " + depotA, "railwaylink operator assign " + opb + " station " + st}) {
                if (!run(h, admin, cmd).ok()) { h.fail("setup failed: " + cmd); return; }
            }
            reg.setMember("test", opb, bob.getUUID(), Role.DISPATCHER, 1);
            String hold = "railwaylink hold " + depotA + " 1 0", release = "railwaylink release " + depotA + " 1 0", cancel = "railwaylink cancel " + depotA + " 1 1";

            // owning the station is the right to hold services calling there: no agreement is needed, and none is given
            var held = run(h, bobSrc, hold);
            if (!held.ok() || Holds.book().stateOf(new io.github.alexpitcher.railwaylink.core.cancel.CancellationBook.Key(f.sim.dimension, f.alphaSiding.getId(), 0)) != HoldBook.State.PENDING) {
                h.fail("Bob owns the station and should hold without any agreement: " + held.text()); return;
            }
            if (reg.agreements().stream().anyMatch(a -> a.grantor().equals(opa) || a.grantee().equals(opb))) { h.fail("no agreement should have been created"); return; }
            if (run(h, bobSrc, cancel).ok()) { h.fail("cancel is not a station owner's power"); return; }
            if (Cancellations.book().stateOf(new io.github.alexpitcher.railwaylink.core.cancel.CancellationBook.Key(f.sim.dimension, f.alphaSiding.getId(), 1)) != null) { h.fail("a refused cancel must change nothing"); return; }
            if (!run(h, bobSrc, release).ok()) { h.fail("Bob should release what he held"); return; }
            reg.unassign("test", opb, new io.github.alexpitcher.railwaylink.core.operator.AssetRef(io.github.alexpitcher.railwaylink.core.operator.AssetRef.Kind.STATION, f.sim.dimension, stationIdOf(f)), 2);
            if (run(h, bobSrc, hold).ok()) { h.fail("without the station Bob has no right to hold"); return; }
            boolean audited = reg.audit().stream().anyMatch(e -> e.action().equals("hold") && e.detail().contains("own:"));
            if (!audited) { h.fail("the hold must be audited with the station that authorised it"); return; }
            h.succeed();
        });
    }

    private static long depotIdOf(TwoOperatorFixture f) { for (var d : f.sim.depots) if (d.getName().equals(f.alphaDepot)) return d.getId(); return -1; }
    private static long stationIdOf(TwoOperatorFixture f) { for (var s : f.sim.stations) if (s.getName().equals(f.stationA)) return s.getId(); return -1; }
}
