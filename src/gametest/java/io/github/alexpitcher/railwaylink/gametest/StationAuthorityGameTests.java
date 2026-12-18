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

            if (run(h, bobSrc, hold).ok()) { h.fail("without an agreement Bob must not hold Alpha's service"); return; }
            if (run(h, bobSrc, "railwaylink agreement grant " + opa + " " + opb + " " + st).ok()) { h.fail("Bob is not an admin of the grantor and must not grant"); return; }
            if (!run(h, admin, "railwaylink agreement grant " + opa + " " + opb + " " + st).ok()) { h.fail("grant failed"); return; }
            if (run(h, admin, "railwaylink agreement grant " + opb + " " + opa + " " + st).ok()) { h.fail("a grantee that does not own the station must be refused"); return; }

            var held = run(h, bobSrc, hold);
            if (!held.ok() || Holds.book().stateOf(new io.github.alexpitcher.railwaylink.core.cancel.CancellationBook.Key(f.sim.dimension, f.alphaSiding.getId(), 0)) != HoldBook.State.PENDING) {
                h.fail("Bob should hold under the agreement: " + held.text()); return;
            }
            if (run(h, bobSrc, cancel).ok()) { h.fail("cancel is not delegated by the agreement"); return; }
            if (Cancellations.book().stateOf(new io.github.alexpitcher.railwaylink.core.cancel.CancellationBook.Key(f.sim.dimension, f.alphaSiding.getId(), 1)) != null) { h.fail("a refused cancel must change nothing"); return; }
            if (!run(h, bobSrc, release).ok()) { h.fail("Bob should release what he held"); return; }

            String id = reg.agreements().stream().filter(a -> a.grantor().equals(opa)).findFirst().orElseThrow().id();
            if (!run(h, admin, "railwaylink agreement revoke " + id).ok()) { h.fail("revoke failed"); return; }
            if (run(h, bobSrc, hold).ok()) { h.fail("after revocation Bob may no longer hold"); return; }
            boolean audited = reg.audit().stream().anyMatch(e -> e.action().equals("hold") && e.detail().contains("agreement " + id));
            if (!audited) { h.fail("the hold must be audited with the agreement that authorised it"); return; }
            h.succeed();
        });
    }

    private static long depotIdOf(TwoOperatorFixture f) { for (var d : f.sim.depots) if (d.getName().equals(f.alphaDepot)) return d.getId(); return -1; }
    private static long stationIdOf(TwoOperatorFixture f) { for (var s : f.sim.stations) if (s.getName().equals(f.stationA)) return s.getId(); return -1; }
}
