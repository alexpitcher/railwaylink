package io.github.alexpitcher.railwaylink.gametest;

import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** #95: claiming a route with its depots and stations says what it could not take, instead of reporting success for a partial claim. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class BulkClaimReportGameTests {
    @GameTest(template = "empty", batch = "bulkclaim", timeoutTicks = 800_000)
    public static void aPartialBulkClaimSaysWhatItSkipped(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, n = f.suffixDigits(), mine = "bcm" + n, rival = "bcr" + n;
            UUID boss = new UUID(51, 1);
            var depot = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            reg.create("t", mine, "My Co", 0); reg.create("t", rival, "Rival Co", 0);
            reg.setMember("t", mine, boss, Role.ADMIN, 0);
            reg.assign("t", rival, new AssetRef(AssetRef.Kind.DEPOT, dim, depot.getId()), 0);   // part of what the route needs is already taken
            var v = new Viewer(boss, "boss", false, dim);
            var routeRef = new AssetRef(AssetRef.Kind.ROUTE, dim, f.alphaRoute.getId());
            var preview = DashboardService.act(v, JsonParser.parseString("{\"type\":\"asset_adopt\",\"dryRun\":true,\"operator\":\"" + mine + "\",\"hex\":\"" + f.alphaRoute.getHexId() + "\"}").getAsJsonObject());
            String pm = preview.get("message").getAsString();
            if (!pm.startsWith("This claims ") || !pm.contains("Skipped 1")) { h.fail("a preview says what it would claim and what it would skip: " + pm); return; }
            if (reg.ownerOf(routeRef).isPresent()) { h.fail("a preview must not claim anything"); return; }
            var r = DashboardService.act(v, JsonParser.parseString("{\"type\":\"asset_adopt\",\"operator\":\"" + mine + "\",\"hex\":\"" + f.alphaRoute.getHexId() + "\"}").getAsJsonObject());
            String msg = r.get("message").getAsString();
            if (!r.get("ok").getAsBoolean() || !msg.startsWith("Claimed ")) { h.fail("the free parts are still claimed: " + r); return; }
            if (!msg.contains("Skipped 1")) { h.fail("the depot that is someone else's is reported as skipped: " + msg); return; }
            if (reg.ownerOf(new AssetRef(AssetRef.Kind.DEPOT, dim, depot.getId())).map(o -> !o.id().equals(rival)).orElse(true)) { h.fail("the rival keeps its depot"); return; }
            h.succeed();
        });
    }
}
