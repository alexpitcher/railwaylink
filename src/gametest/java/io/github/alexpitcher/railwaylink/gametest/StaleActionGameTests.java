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

    /** A held departure that has already fallen due can still be cancelled from the dashboard (it has left the upcoming list, so it has no occurrence time to quote). */
    @GameTest(template = "empty", batch = "stale-action", timeoutTicks = 800_000)
    public static void aDepartureThatIsHeldAndHasFallenDueCanBeCancelled(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            String dim = f.sim.dimension;
            var depot = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            var admin = new Viewer(new UUID(8, 8), "admin", true, dim);
            String hex = depot.getHexId();
            long siding = f.alphaSiding.getId();
            int index = 2;
            var up = io.github.alexpitcher.railwaylink.mtr.MtrNetwork.upcoming(dim, depot.getId(), 500).stream().filter(u -> u.sidingId() == siding && u.index() == index).findFirst().orElse(null);
            if (up == null) { h.fail("the fixture timetable lists the departure at index " + index); return; }
            long due = System.currentTimeMillis() + up.inMillis();
            String hold = StaleIds.stamped("{\"type\":\"service\",\"action\":\"hold\",\"depot\":\"" + hex + "\",\"siding\":1,\"index\":" + index + ",\"due\":" + due + "}", dim, siding, index);
            var r1 = DashboardService.act(admin, JsonParser.parseString(hold).getAsJsonObject());
            if (!r1.get("ok").getAsBoolean()) { h.fail("holding the departure works: " + r1); return; }
            var key = new CancellationBook.Key(dim, siding, index);
            io.github.alexpitcher.railwaylink.mtr.Holds.book().onDue(dim, siding, index);   // the departure falls due: the vehicle is now waiting, held
            if (io.github.alexpitcher.railwaylink.mtr.Holds.book().stateOf(key) != io.github.alexpitcher.railwaylink.core.cancel.HoldBook.State.HELD) { h.fail("the hold is in force once the departure fell due"); return; }
            String cancel = StaleIds.stamped("{\"type\":\"service\",\"action\":\"cancel\",\"depot\":\"" + hex + "\",\"siding\":1,\"index\":" + index + "}", dim, siding, index).replaceAll(",\"due\":-?\\d+", "");   // what the dashboard sends from a controls row: no occurrence time
            var r2 = DashboardService.act(admin, JsonParser.parseString(cancel).getAsJsonObject());
            if (!r2.get("ok").getAsBoolean() || !r2.get("message").getAsString().contains("while held")) { h.fail("cancelling a held departure without an occurrence time works and says so: " + r2); return; }
            if (io.github.alexpitcher.railwaylink.mtr.Holds.book().stateOf(key) != null) { h.fail("the cancelled departure is no longer held"); return; }
            // and an ordinary (not held) departure still needs its occurrence time
            var r3 = DashboardService.act(admin, JsonParser.parseString(cancel).getAsJsonObject());
            if (r3.get("ok").getAsBoolean()) { h.fail("a cancel with no occurrence time on a departure that is not held is still refused: " + r3); return; }
            h.succeed();
        });
    }
}
