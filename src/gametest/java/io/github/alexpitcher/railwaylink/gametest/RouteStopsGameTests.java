package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** The route inspector's "Calls at" list is real MTR data, in running order, not invented. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class RouteStopsGameTests {
    @GameTest(template = "empty", batch = "routestops", timeoutTicks = 800_000)
    public static void theMapCarriesTheStationsEachRouteCallsAt(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var snap = DashboardService.snapshot(new Viewer(UUID.nameUUIDFromBytes("rs".getBytes()), "rs", true, f.sim.dimension));
            for (var e : snap.getAsJsonObject("map").getAsJsonArray("routes")) {
                var r = e.getAsJsonObject();
                if (!r.get("name").getAsString().equals(f.alphaRoute_)) continue;
                if (!r.has("stops")) { h.fail("a route with platforms must list its stops"); return; }
                var stops = r.getAsJsonArray("stops");
                if (stops.size() < 2 || !stops.get(0).getAsString().equals(f.stationA)) { h.fail("Alpha's route starts at " + f.stationA + " but lists " + stops); return; }
                h.succeed();
                return;
            }
            h.fail("Alpha's route is missing from the map");
        });
    }
}
