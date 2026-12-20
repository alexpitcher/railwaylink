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

/** #23: a station's announcement language is set through the dashboard by those who manage it, and nobody else. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class StationLanguageGameTests {
    private static JsonObject act(Viewer v, String json) { return DashboardService.act(v, JsonParser.parseString(json).getAsJsonObject()); }

    private static JsonObject stationOf(JsonObject snap, String company, String name) {
        for (var oe : snap.getAsJsonArray("operators")) {
            var o = oe.getAsJsonObject();
            if (!o.get("id").getAsString().equals(company)) continue;
            for (var se : o.getAsJsonArray("stations")) if (se.getAsJsonObject().get("name").getAsString().equals(name)) return se.getAsJsonObject();
        }
        return null;
    }

    @GameTest(template = "empty", batch = "station-language", timeoutTicks = 800_000)
    public static void aStationsOwnerChoosesItsAnnouncementLanguage(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, n = f.suffixDigits(), mine = "lgm" + n, other = "lgo" + n;
            UUID boss = new UUID(81, 1), stranger = new UUID(81, 2);
            var sa = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            reg.create("t", mine, "Mine", 0); reg.create("t", other, "Other", 0);
            reg.setMember("t", mine, boss, Role.ADMIN, 0);
            reg.setMember("t", other, stranger, Role.ADMIN, 0);
            var ref = new AssetRef(AssetRef.Kind.STATION, dim, sa.getId());
            reg.assign("t", mine, ref, 0);
            var vBoss = new Viewer(boss, "boss", false, dim);
            var vStranger = new Viewer(stranger, "stranger", false, dim);
            String fr = "{\"type\":\"station_language\",\"a\":\"" + sa.getHexId() + "\",\"lang\":\"fr\"}";
            if (act(vStranger, fr).get("ok").getAsBoolean() || !reg.languageOf(ref).equals("en")) { h.fail("a stranger cannot set another company's station language"); return; }
            if (act(vBoss, fr.replace("\"fr\"", "\"xx\"")).get("ok").getAsBoolean()) { h.fail("an unknown language is refused"); return; }
            var set = act(vBoss, fr);
            if (!set.get("ok").getAsBoolean() || !reg.languageOf(ref).equals("fr")) { h.fail("the owner sets French: " + set); return; }
            var st = stationOf(DashboardService.snapshot(vBoss), mine, f.stationA);
            if (st == null || !st.get("language").getAsString().equals("fr") || !st.get("canSetLanguage").getAsBoolean()) { h.fail("the snapshot shows the language and that the owner may change it: " + st); return; }
            var seen = stationOf(DashboardService.snapshot(vStranger), mine, f.stationA);
            if (seen != null && seen.get("canSetLanguage").getAsBoolean()) { h.fail("a stranger is not offered the control"); return; }
            var back = act(vBoss, fr.replace("\"fr\"", "\"en\""));
            if (!back.get("ok").getAsBoolean() || !reg.languageOf(ref).equals("en")) { h.fail("English again: " + back); return; }
            if (!reg.hasLanguage(ref) || !stationOf(DashboardService.snapshot(vBoss), mine, f.stationA).get("languageFrom").getAsString().equals("set")) { h.fail("English chosen on purpose is a choice, not the default"); return; }
            if (act(vStranger, fr.replace("\"fr\"", "\"auto\"")).get("ok").getAsBoolean()) { h.fail("a stranger cannot hand the station back to its country"); return; }
            if (!act(vBoss, fr.replace("\"fr\"", "\"ru\"")).get("ok").getAsBoolean() || !reg.languageOf(ref).equals("ru")) { h.fail("Russian is available"); return; }
            if (!act(vBoss, fr.replace("\"fr\"", "\"auto\"")).get("ok").getAsBoolean() || reg.hasLanguage(ref) || !stationOf(DashboardService.snapshot(vBoss), mine, f.stationA).get("languageFrom").getAsString().equals("default")) { h.fail("following the country again clears the choice (no BorderLink here, so the default)"); return; }
            h.succeed();
        });
    }
}
