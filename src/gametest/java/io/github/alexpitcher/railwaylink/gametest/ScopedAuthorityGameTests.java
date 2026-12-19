package io.github.alexpitcher.railwaylink.gametest;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import io.github.alexpitcher.railwaylink.mtr.Holds;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** A workstation acts within its own operator: the visiting service it shows is the one it can hold, even for staff of several operators. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class ScopedAuthorityGameTests {
    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void aStationConsoleHoldsVisitingServicesUnderItsOwnAgreementWhateverElseTheUserDoes(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var reg = ServerState.operators();
            String dim = f.sim.dimension;
            String train = "sct" + f.suffixDigits(), stA = "sca" + f.suffixDigits(), stB = "scb" + f.suffixDigits(), other = "sco" + f.suffixDigits();
            var dual = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("sc-dual".getBytes()), "sc_dual"));
            var onlyTrain = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("sc-train".getBytes()), "sc_train"));
            var admin = new UUID(0, 7);
            for (String id : new String[] {train, stA, stB, other}) reg.create("t", id, id, 0);
            for (String id : new String[] {train, stA, stB, other}) reg.setMember("t", id, dual.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("t", train, onlyTrain.getUUID(), Role.DISPATCHER, 0);
            var depot = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            var stationA = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            var stationB = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationB)).findFirst().orElseThrow();
            reg.assign("t", train, new AssetRef(AssetRef.Kind.DEPOT, dim, depot.getId()), 0);
            var refA = new AssetRef(AssetRef.Kind.STATION, dim, stationA.getId());
            var refB = new AssetRef(AssetRef.Kind.STATION, dim, stationB.getId());
            reg.assign("t", stA, refA, 0);
            reg.assign("t", stB, refB, 0);
            if (reg.grantHold("t", train, stA, refA, 0, 1).result() != io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.GrantResult.OK
                    || reg.grantHold("t", train, stB, refB, 0, 2).result() != io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.GrantResult.OK) { h.fail("setup: two hold agreements with different grantees"); return; }

            String hex = depot.getHexId();
            long siding = f.alphaSiding.getId();
            java.util.function.BiFunction<String, Integer, String> req = (action, index) -> StaleIds.stamped("{\"type\":\"service\",\"action\":\"" + action + "\",\"depot\":\"" + hex + "\",\"siding\":1,\"index\":" + index + "}", dim, f.alphaSiding.getId(), index);
            java.util.function.Function<Integer, CancellationBook.Key> key = i -> new CancellationBook.Key(dim, siding, i);
            var dualA = new Viewer(dual.getUUID(), "dual", false, dim, stA);
            var dualB = new Viewer(dual.getUUID(), "dual", false, dim, stB);
            var dualOther = new Viewer(dual.getUUID(), "dual", false, dim, other);
            var dualTrain = new Viewer(dual.getUUID(), "dual", false, dim, train);
            var dualFree = new Viewer(dual.getUUID(), "dual", false, dim);
            var trainOnlyA = new Viewer(onlyTrain.getUUID(), "train", false, dim, stA);
            var adminA = new Viewer(admin, "admin", true, dim, stA);
            var adminOther = new Viewer(admin, "admin", true, dim, other);

            // what the console shows is what it can do
            for (var scoped : new Viewer[] {dualA, dualB, adminA}) {
                var snap = DashboardService.snapshot(scoped);
                if (snap.getAsJsonArray("visiting").size() != 1) { h.fail("the station console must show the visiting depot: " + snap.get("visiting")); return; }
            }
            if (DashboardService.snapshot(dualOther).getAsJsonArray("visiting").size() != 0) { h.fail("a console with no agreement shows no visiting depot"); return; }
            if (DashboardService.snapshot(trainOnlyA).getAsJsonArray("visiting").size() != 0) { h.fail("a user who is not station staff sees nothing through that console"); return; }

            // dual member (train + station operators) through the station console: hold and release under that station's agreement
            if (!DashboardService.act(dualA, JsonParser.parseString(req.apply("hold", 0)).getAsJsonObject()).get("ok").getAsBoolean() || Holds.book().stateOf(key.apply(0)) == null) { h.fail("a dual member must hold through the station console under its agreement"); return; }
            if (!DashboardService.act(dualA, JsonParser.parseString(req.apply("release", 0)).getAsJsonObject()).get("ok").getAsBoolean()) { h.fail("and release it"); return; }
            // a different station operator's console uses its own agreement, not the first one found
            if (!DashboardService.act(dualB, JsonParser.parseString(req.apply("hold", 1)).getAsJsonObject()).get("ok").getAsBoolean() || Holds.book().stateOf(key.apply(1)) == null) { h.fail("with several valid agreements, each console must use its own"); return; }
            // a console with no agreement is refused even though the user owns the depot's operator
            var denied = DashboardService.act(dualOther, JsonParser.parseString(req.apply("hold", 2)).getAsJsonObject());
            if (denied.get("ok").getAsBoolean() || Holds.book().stateOf(key.apply(2)) != null) { h.fail("a console of an operator with no agreement must be denied: " + denied); return; }
            // the owner's own console and an unscoped console keep working
            if (!DashboardService.act(dualTrain, JsonParser.parseString(req.apply("hold", 3)).getAsJsonObject()).get("ok").getAsBoolean()) { h.fail("the depot owner's console holds its own service"); return; }
            if (!DashboardService.act(dualFree, JsonParser.parseString(req.apply("hold", 4)).getAsJsonObject()).get("ok").getAsBoolean()) { h.fail("an unscoped console keeps ownership rights"); return; }
            // not station staff: refused through the station console
            if (DashboardService.act(trainOnlyA, JsonParser.parseString(req.apply("hold", 5)).getAsJsonObject()).get("ok").getAsBoolean() || Holds.book().stateOf(key.apply(5)) != null) { h.fail("train staff who are not station staff must not hold through the station console"); return; }
            // server admin: within the console's operator and its agreements only
            if (!DashboardService.act(adminA, JsonParser.parseString(req.apply("hold", 6)).getAsJsonObject()).get("ok").getAsBoolean()) { h.fail("a server admin at the station console acts under its agreement"); return; }
            if (DashboardService.act(adminOther, JsonParser.parseString(req.apply("hold", 7)).getAsJsonObject()).get("ok").getAsBoolean() || Holds.book().stateOf(key.apply(7)) != null) { h.fail("a scoped server admin must not widen beyond the console's operator"); return; }
            // cancel is never delegated by an agreement
            var cancel = DashboardService.act(dualA, JsonParser.parseString(req.apply("cancel", 8)).getAsJsonObject());
            if (cancel.get("ok").getAsBoolean()) { h.fail("cancel stays with the owner even at a station console: " + cancel); return; }
            for (int i = 0; i < 8; i++) Holds.book().discard(key.apply(i));
            h.succeed();
        });
    }
}
