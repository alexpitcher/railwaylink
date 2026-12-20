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

/** #11 / #183: walking links between stations are made, shown and removed through the dashboard, with the same authority rules as the command. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class InterchangeActionGameTests {
    private static JsonObject act(Viewer v, String json) { return DashboardService.act(v, JsonParser.parseString(json).getAsJsonObject()); }

    private static JsonObject stationOf(JsonObject snap, String company, String name) {
        for (var oe : snap.getAsJsonArray("operators")) {
            var o = oe.getAsJsonObject();
            if (!o.get("id").getAsString().equals(company)) continue;
            for (var se : o.getAsJsonArray("stations")) if (se.getAsJsonObject().get("name").getAsString().equals(name)) return se.getAsJsonObject();
        }
        return null;
    }

    @GameTest(template = "empty", batch = "interchange", timeoutTicks = 800_000)
    public static void aStationOwnerLinksAndUnlinksStationsThroughTheDashboard(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, n = f.suffixDigits(), mine = "icm" + n, other = "ico" + n;
            UUID boss = new UUID(61, 1), stranger = new UUID(61, 2);
            var sa = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            var sb = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationB)).findFirst().orElseThrow();
            reg.create("t", mine, "Mine", 0); reg.create("t", other, "Other", 0);
            reg.setMember("t", mine, boss, Role.ADMIN, 0);
            reg.setMember("t", other, stranger, Role.ADMIN, 0);
            reg.assign("t", mine, new AssetRef(AssetRef.Kind.STATION, dim, sa.getId()), 0);
            var vBoss = new Viewer(boss, "boss", false, dim);
            var vStranger = new Viewer(stranger, "stranger", false, dim);
            String add = "{\"type\":\"interchange_add\",\"a\":\"" + sa.getHexId() + "\",\"b\":\"" + sb.getHexId() + "\",\"seconds\":120}";
            var denied = act(vStranger, add);
            if (denied.get("ok").getAsBoolean()) { h.fail("a company that owns neither station must not be able to link them: " + denied); return; }
            if (!reg.interchanges().isEmpty()) { h.fail("a refused link must not be stored"); return; }
            var made = act(vBoss, add);
            if (!made.get("ok").getAsBoolean()) { h.fail("the owner of one station links it to another: " + made); return; }
            if (act(vBoss, add).get("ok").getAsBoolean()) { h.fail("the same two stations cannot be linked twice"); return; }
            if (act(vBoss, add.replace("120", "5")).get("ok").getAsBoolean()) { h.fail("a walking time under the minimum is refused"); return; }
            var st = stationOf(DashboardService.snapshot(vBoss), mine, f.stationA);
            if (st == null || !st.has("connections") || st.getAsJsonArray("connections").size() != 1) { h.fail("the owner's station lists its link: " + st); return; }
            var link = st.getAsJsonArray("connections").get(0).getAsJsonObject();
            if (!link.get("name").getAsString().equals(f.stationB) || link.get("seconds").getAsInt() != 120 || !link.get("canRemove").getAsBoolean()) { h.fail("the link names the other station, its walking time, and may be removed by the owner: " + link); return; }
            var plan = act(vBoss, "{\"type\":\"connections\",\"station\":\"" + sa.getHexId() + "\"}");
            if (!plan.get("ok").getAsBoolean() || !plan.has("connections") || !plan.get("station").getAsString().equalsIgnoreCase(sa.getHexId())) { h.fail("the connections request answers for that station: " + plan); return; }
            for (var line : plan.getAsJsonArray("connections")) if (!line.getAsString().contains("walk 120 s to " + f.stationB)) { h.fail("every connection offered goes over the link made, with its walking time: " + line); return; }
            var gone = act(vStranger, "{\"type\":\"interchange_remove\",\"id\":\"" + link.get("id").getAsString() + "\"}");
            if (gone.get("ok").getAsBoolean() || reg.interchanges().size() != 1) { h.fail("a stranger cannot remove the link: " + gone); return; }
            var removed = act(vBoss, "{\"type\":\"interchange_remove\",\"id\":\"" + link.get("id").getAsString() + "\"}");
            if (!removed.get("ok").getAsBoolean() || !reg.interchanges().isEmpty()) { h.fail("the owner removes the link: " + removed); return; }
            h.succeed();
        });
    }
}
