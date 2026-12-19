package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.core.announce.Announcements;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.mtr.Events;
import io.github.alexpitcher.railwaylink.mtr.ServiceActions;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Withdrawing a hold before the departure falls due is not a late departure: nobody is told the train is "now departing". */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class HoldWithdrawalWordingGameTests {
    @GameTest(template = "empty", batch = "hold-withdrawal", timeoutTicks = 800_000)
    public static void withdrawingAFutureHoldNeverAnnouncesADeparture(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            String dim = f.sim.dimension;
            var depot = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            var ref = new AssetRef(AssetRef.Kind.DEPOT, dim, depot.getId());
            var admin = new ServiceActions.Actor(new UUID(9, 9), "admin", true);
            int index = 3;
            ServiceActions.apply(ServiceActions.Action.HOLD, admin, ref, dim, f.alphaSiding.getId(), index, null);
            var res = ServiceActions.apply(ServiceActions.Action.RELEASE, admin, ref, dim, f.alphaSiding.getId(), index, null);
            if (res != io.github.alexpitcher.railwaylink.core.control.ServiceControls.Result.HOLD_WITHDRAWN) { h.fail("a hold that has not fallen due is withdrawn, got " + res); return; }
            var events = Events.log().recent(64, e -> e.sidingId() == f.alphaSiding.getId() && e.departureIndex() == index);
            if (events.stream().anyMatch(e -> e.type() == ServiceEvent.Type.DEPARTURE_RELEASED)) { h.fail("withdrawal must not publish DEPARTURE_RELEASED: " + events); return; }
            var withdrawn = events.stream().filter(e -> e.type() == ServiceEvent.Type.DEPARTURE_HOLD_WITHDRAWN).findFirst().orElse(null);
            if (withdrawn == null || withdrawn.status() != ServiceEvent.Status.CONFIRMED) { h.fail("a distinct confirmed withdrawal event is published: " + events); return; }
            if (Announcements.text(withdrawn, "Central") != null) { h.fail("nothing is announced for a withdrawn future hold"); return; }
            // a genuine late start is still a confirmed release and is announced
            var late = ServiceEvent.of(ServiceEvent.Type.DEPARTURE_RELEASED, ServiceEvent.Status.CONFIRMED, dim, "depot:1", f.alphaSiding.getId(), 4, null, null, "vehicle started late");
            if (Announcements.text(late, "Central") == null || !Announcements.text(late, "Central").contains("now departing")) { h.fail("a real late start is announced"); return; }
            h.succeed();
        });
    }
}
