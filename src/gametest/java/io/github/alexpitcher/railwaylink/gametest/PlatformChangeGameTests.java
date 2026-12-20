package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import io.github.alexpitcher.railwaylink.mtr.PlatformChanges;
import java.util.HashMap;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Platform changes come only from what MTR really reports: real route calls, a real change of one, nothing for the baseline or an unchanged reading. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class PlatformChangeGameTests {
    @GameTest(template = "empty", batch = "platform-changes", timeoutTicks = 800_000)
    public static void aChangedPlatformIsReportedOnceAndNothingElseIs(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var calls = MtrNetwork.routeCalls(f.sim.dimension);
            if (calls.isEmpty()) { h.fail("MTR reports the fixture's route calls"); return; }
            var before = new HashMap<String, String>();
            var detail = new HashMap<String, MtrNetwork.RouteCall>();
            for (var c : calls) { String k = f.sim.dimension + ":" + c.routeId() + ":" + c.stationId() + ":" + c.nth(); before.put(k, c.platform()); detail.put(k, c); }
            if (!PlatformChanges.diff(null, before, detail).isEmpty()) { h.fail("the first reading is only a baseline"); return; }
            if (!PlatformChanges.diff(before, new HashMap<>(before), detail).isEmpty()) { h.fail("an unchanged reading announces nothing"); return; }
            String key = before.keySet().iterator().next();
            var after = new HashMap<>(before);
            after.put(key, before.get(key) + "X");
            var changes = PlatformChanges.diff(before, after, detail);
            if (changes.size() != 1 || !changes.get(0).from().equals(before.get(key)) || !changes.get(0).to().equals(before.get(key) + "X")) { h.fail("exactly the one changed call is reported: " + changes); return; }
            after.remove(key);
            if (!PlatformChanges.diff(before, after, detail).isEmpty()) { h.fail("a stop that disappears is not a platform change"); return; }
            h.succeed();
        });
    }
}
