package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** #95: the dashboard's relationships (agreements to stations, platforms to routes) are by stable id, so duplicate or changed names cannot cross them. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class StableIdentityGameTests {
    @GameTest(template = "empty", batch = "stableid", timeoutTicks = 800_000)
    public static void twoStationsWithTheSameNameKeepTheirOwnAgreementsAndRoutes(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, n = f.suffixDigits(), a = "sia" + n, b = "sib" + n;
            var stA = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            var stB = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationB)).findFirst().orElseThrow();
            stB.setName(stA.getName());   // two different stations now share one name
            f.betaRoute.setName(f.alphaRoute.getName());   // and two routes share one name
            reg.create("t", a, "A Co", 0); reg.create("t", b, "B Co", 0);
            var refB = new AssetRef(AssetRef.Kind.STATION, dim, stB.getId());
            reg.assign("t", b, refB, 0);
            reg.assign("t", a, new AssetRef(AssetRef.Kind.STATION, dim, stA.getId()), 0);
            reg.grantPlatformAccess("t", b, a, refB, 0, 0);
            UUID boss = new UUID(41, 1);
            reg.setMember("t", b, boss, Role.ADMIN, 0);
            var snap = DashboardService.snapshot(new Viewer(boss, "boss", false, dim));
            boolean found = false;
            for (var e : snap.getAsJsonArray("agreements")) {
                var ag = e.getAsJsonObject();
                if (!ag.get("grantor").getAsString().equals(b)) continue;
                found = true;
                if (!ag.has("stationHex") || !ag.get("stationHex").getAsString().equals(stB.getHexId())) { h.fail("the agreement names station B by id even though A has the same name: " + ag); return; }
            }
            if (!found) { h.fail("the administrator's snapshot lists the agreement"); return; }
            // each platform lists exactly the routes that call there, by id, whatever they are called
            for (var s : io.github.alexpitcher.railwaylink.mtr.MtrNetwork.stations(dim)) {
                if (!s.hexId().equals(stA.getHexId()) && !s.hexId().equals(stB.getHexId())) continue;
                for (var p : io.github.alexpitcher.railwaylink.mtr.MtrNetwork.platformsOf(dim, s.ref().mtrId(), 40)) {
                    var expected = new TreeSet<String>();
                    for (var r : f.sim.routes) for (var rp : r.getRoutePlatforms()) if (rp.platform != null && f.sim.platforms.stream().anyMatch(pl -> pl.getId() == rp.platform.getId() && pl.area != null && pl.area.getId() == s.ref().mtrId() && pl.getName().equals(p.name()))) expected.add(r.getHexId());
                    if (!new TreeSet<>(p.routeHexes()).equals(expected)) { h.fail("platform " + p.name() + " lists routes " + p.routeHexes() + ", expected " + expected); return; }
                }
            }
            h.succeed();
        });
    }
}
