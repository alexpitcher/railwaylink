package io.github.alexpitcher.railwaylink.gametest;

import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import io.github.alexpitcher.railwaylink.mtr.NoticeDelivery;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** #183: the public-announcements switch is reachable from the dashboard, for a server administrator only, and the snapshot tells the admin its state. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class AnnounceSwitchGameTests {
    @GameTest(template = "empty", batch = "announce-switch", timeoutTicks = 800_000)
    public static void onlyAServerAdminCanSwitchPublicAnnouncementsFromTheDashboard(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            boolean was = NoticeDelivery.PUBLIC_ANNOUNCEMENTS.get();
            var admin = new Viewer(new UUID(71, 1), "root", true, f.sim.dimension);
            var user = new Viewer(new UUID(71, 2), "user", false, f.sim.dimension);
            String off = "{\"type\":\"announce\",\"on\":false}", on = "{\"type\":\"announce\",\"on\":true}";
            var refused = DashboardService.act(user, JsonParser.parseString(on).getAsJsonObject());
            if (refused.get("ok").getAsBoolean()) { h.fail("a player who is not a server administrator must not switch public announcements: " + refused); return; }
            if (DashboardService.snapshot(user).has("publicAnnouncements")) { h.fail("only a server administrator is told the switch's state"); return; }
            // the config file is saved on each change and Forge may reload it a moment later, so each state is read after it has settled
            if (!DashboardService.act(admin, JsonParser.parseString(off).getAsJsonObject()).get("ok").getAsBoolean()) { h.fail("the administrator switches announcements off"); return; }
            h.runAfterDelay(60, () -> {
                if (NoticeDelivery.PUBLIC_ANNOUNCEMENTS.get() || DashboardService.snapshot(admin).get("publicAnnouncements").getAsBoolean()) { h.fail("announcements are off and the snapshot shows it"); return; }
                if (!DashboardService.act(admin, JsonParser.parseString(on).getAsJsonObject()).get("ok").getAsBoolean()) { h.fail("the administrator switches announcements on"); return; }
                h.runAfterDelay(60, () -> {
                    boolean isOn = NoticeDelivery.PUBLIC_ANNOUNCEMENTS.get() && DashboardService.snapshot(admin).get("publicAnnouncements").getAsBoolean();
                    NoticeDelivery.PUBLIC_ANNOUNCEMENTS.set(was); NoticeDelivery.SPEC.save();
                    if (!isOn) { h.fail("announcements are on and the snapshot shows it"); return; }
                    h.succeed();
                });
            });
        });
    }
}
