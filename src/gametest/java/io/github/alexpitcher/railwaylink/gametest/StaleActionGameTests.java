package io.github.alexpitcher.railwaylink.gametest;

import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import io.github.alexpitcher.railwaylink.mtr.Cancellations;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** An action names a departure by siding id and scheduled time; if the timetable changed since the list was drawn, it is refused and nothing else is touched. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class StaleActionGameTests {
    @GameTest(template = "empty", batch = "stale-action", timeoutTicks = 800_000)
    public static void aStaleDashboardActionCannotHitADifferentDeparture(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            String dim = f.sim.dimension;
            var depot = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            var admin = new Viewer(new UUID(7, 7), "admin", true, dim);
            String hex = depot.getHexId();
            long siding = f.alphaSiding.getId();
            int index = 2;
            String good = StaleIds.stamped("{\"type\":\"service\",\"action\":\"cancel\",\"depot\":\"" + hex + "\",\"siding\":1,\"index\":" + index + "}", dim, siding, index);
            // the view the client holds was drawn for time-of-day X at this index; the timetable then changed so index 2 is another departure
            String stale = good.replaceAll("\"dep\":-?\\d+", "\"dep\":123456");
            var r1 = DashboardService.act(admin, JsonParser.parseString(stale).getAsJsonObject());
            if (r1.get("ok").getAsBoolean() || !r1.get("message").getAsString().contains("timetable has changed")) { h.fail("a stale action is refused with a refresh message: " + r1); return; }
            if (Cancellations.book().stateOf(new CancellationBook.Key(dim, siding, index)) != null) { h.fail("a refused stale action must change nothing"); return; }
            var missing = JsonParser.parseString("{\"type\":\"service\",\"action\":\"cancel\",\"depot\":\"" + hex + "\",\"siding\":1,\"index\":" + index + "}").getAsJsonObject();
            if (DashboardService.act(admin, missing).get("ok").getAsBoolean()) { h.fail("an action with no identity is refused"); return; }
            String wrongSiding = good.replaceAll("\"sid\":\"[0-9a-f]+\"", "\"sid\":\"deadbeef\"");
            if (DashboardService.act(admin, JsonParser.parseString(wrongSiding).getAsJsonObject()).get("ok").getAsBoolean()) { h.fail("a siding that no longer exists is refused"); return; }
            if (!DashboardService.act(admin, JsonParser.parseString(good).getAsJsonObject()).get("ok").getAsBoolean()) { h.fail("the same action with the right identity works"); return; }
            if (Cancellations.book().stateOf(new CancellationBook.Key(dim, siding, index)) == null) { h.fail("and cancels exactly that departure"); return; }
            // existing controls can still be released/reinstated even if their departure has left the timetable
            String undo = "{\"type\":\"service\",\"action\":\"reinstate\",\"depot\":\"" + hex + "\",\"siding\":1,\"index\":" + index + ",\"sid\":\"" + Long.toHexString(siding) + "\",\"dep\":-1}";
            // dep -1 is only accepted when the index is outside the timetable; index 2 is in it, so the stale identity is refused
            if (DashboardService.act(admin, JsonParser.parseString(undo).getAsJsonObject()).get("ok").getAsBoolean()) { h.fail("an identity that disagrees with the timetable is refused even for undo"); return; }
            h.succeed();
        });
    }
}
