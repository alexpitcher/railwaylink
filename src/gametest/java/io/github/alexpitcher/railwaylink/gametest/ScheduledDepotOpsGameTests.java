package io.github.alexpitcher.railwaylink.gametest;

import com.google.gson.JsonObject;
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

/** #183: a depot action can be scheduled, listed and cancelled from the dashboard, with the same authority as running it now. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class ScheduledDepotOpsGameTests {
    private static JsonObject act(Viewer v, String json) { return DashboardService.act(v, JsonParser.parseString(json).getAsJsonObject()); }

    @GameTest(template = "empty", batch = "sched", timeoutTicks = 800_000)
    public static void aDepotActionCanBeScheduledListedAndCancelledFromTheDashboard(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, id = "sd" + f.suffixDigits();
            UUID boss = new UUID(21, 1), outsider = new UUID(21, 2);
            var depot = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            reg.create("t", id, "Sched Co", 0);
            reg.setMember("t", id, boss, Role.ADMIN, 0);
            reg.assign("t", id, new AssetRef(AssetRef.Kind.DEPOT, dim, depot.getId()), 0);
            var bossV = new Viewer(boss, "boss", false, dim);
            var outV = new Viewer(outsider, "outsider", false, dim);
            String hex = depot.getHexId();
            String req = "{\"type\":\"depot\",\"op\":\"deploy\",\"depot\":\"" + hex + "\",\"minutes\":15}";
            int before = reg.scheduled().size();
            if (act(outV, req).get("ok").getAsBoolean() || reg.scheduled().size() != before) { h.fail("someone who cannot control the depot must not schedule anything on it"); return; }
            if (act(bossV, "{\"type\":\"depot\",\"op\":\"deploy\",\"depot\":\"" + hex + "\",\"minutes\":5000}").get("ok").getAsBoolean()) { h.fail("more than 24 hours ahead is refused"); return; }
            var r = act(bossV, req);
            if (!r.get("ok").getAsBoolean() || reg.scheduled().size() != before + 1) { h.fail("the depot's administrator schedules a deploy: " + r); return; }
            // the depot's snapshot lists it, pending, for the viewer
            JsonObject listed = null;
            for (var e : DashboardService.snapshot(bossV).getAsJsonArray("operators")) if (e.getAsJsonObject().get("id").getAsString().equals(id)) for (var dj : e.getAsJsonObject().getAsJsonArray("depots")) if (dj.getAsJsonObject().get("hex").getAsString().equals(hex)) for (var s : dj.getAsJsonObject().getAsJsonArray("scheduled")) listed = s.getAsJsonObject();
            if (listed == null || !listed.get("state").getAsString().equals("pending") || !listed.get("op").getAsString().equals("deploy") || listed.get("inMinutes").getAsInt() < 14) { h.fail("the depot lists the pending operation: " + listed); return; }
            String sid = listed.get("id").getAsString();
            if (act(outV, "{\"type\":\"schedule_cancel\",\"id\":\"" + sid + "\"}").get("ok").getAsBoolean() || reg.scheduled().size() != before + 1) { h.fail("someone who cannot control the depot must not cancel it"); return; }
            var c = act(bossV, "{\"type\":\"schedule_cancel\",\"id\":\"" + sid + "\"}");
            if (!c.get("ok").getAsBoolean() || reg.scheduled().size() != before) { h.fail("the administrator cancels it: " + c); return; }
            h.succeed();
        });
    }
}
