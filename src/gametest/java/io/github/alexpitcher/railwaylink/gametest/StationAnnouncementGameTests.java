package io.github.alexpitcher.railwaylink.gametest;

import com.mojang.authlib.GameProfile;
import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.mtr.StationAnnouncer;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** The PA speaks only for confirmed events of services that call at a board's station, and only to people near that board. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class StationAnnouncementGameTests {
    @GameTest(template = "empty", batch = "pa", timeoutTicks = 800_000)
    public static void announcementsComeFromConfirmedEventsForNearbyPassengersOnly(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            String dim = f.sim.dimension;
            var station = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            var rel = new BlockPos(1, 2, 1);
            h.setBlock(rel, Content.STATION_BOARD.get());
            var abs = h.absolutePos(rel);
            var board = (StationBoardBlockEntity) level.getBlockEntity(abs);
            board.bind(station.getId(), station.getName());
            var near = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("pa-near".getBytes()), "pa_near"));
            var far = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("pa-far".getBytes()), "pa_far"));
            near.setPos(abs.getX() + 5, abs.getY(), abs.getZ());
            far.setPos(abs.getX() + 200, abs.getY(), abs.getZ());
            java.util.function.Function<net.minecraft.server.level.ServerLevel, java.util.List<net.minecraft.server.level.ServerPlayer>> who = l -> java.util.List.of(near, far); // fake players are not in the level's own list
            long siding = f.alphaSiding.getId();
            long now = System.currentTimeMillis();
            var requested = ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.REQUESTED, dim, "depot:1", siding, 1, null, null, "x");
            if (!StationAnnouncer.plan(requested, now, who).isEmpty()) { h.fail("a request MTR has not carried out must not be announced"); return; }
            var held = ServiceEvent.of(ServiceEvent.Type.DEPARTURE_HELD, ServiceEvent.Status.CONFIRMED, dim, "depot:1", siding, 1, null, null, "x");
            var heard = StationAnnouncer.plan(held, now, who);
            if (heard.size() != 1 || heard.get(0).player() != near || !heard.get(0).text().contains(f.stationA)) { h.fail("only the player near the board hears, naming the station: " + heard); return; }
            if (!StationAnnouncer.plan(held, now + 1000, who).isEmpty()) { h.fail("the same announcement must not repeat within the throttle window"); return; }
            var cancelled = ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.CONFIRMED, dim, "depot:1", siding, 2, null, null, "x");
            if (StationAnnouncer.plan(cancelled, now + 1000, who).size() != 1) { h.fail("a different kind of announcement is not throttled by the first"); return; }
            var elsewhere = ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.CONFIRMED, dim, "depot:9", 123456789L, 2, null, null, "x");
            if (!StationAnnouncer.plan(elsewhere, now + 60_000, who).isEmpty()) { h.fail("a siding that does not call at the station is not announced here"); return; }
            var otherDim = ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.CONFIRMED, "minecraft/the_nether", "depot:1", siding, 2, null, null, "x");
            if (!StationAnnouncer.plan(otherDim, now + 60_000, who).isEmpty()) { h.fail("another dimension's event is not announced here"); return; }
            board.unbind();
            if (!StationAnnouncer.plan(ServiceEvent.of(ServiceEvent.Type.DEPARTURE_BLOCKED, ServiceEvent.Status.CONFIRMED, dim, "depot:1", siding, 1, null, null, "x"), now + 120_000, who).isEmpty()) { h.fail("an unbound board announces nothing"); return; }
            h.succeed();
        });
    }
}
