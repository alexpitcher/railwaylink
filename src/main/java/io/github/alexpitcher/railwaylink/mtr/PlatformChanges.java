package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Platform changes (roadmap phase 5). A route's calls are read from MTR every five seconds; when a route that called at a station on platform A now calls
 * there on platform B, the players near that station's boards hear it in the station's language. Only a change actually seen is announced: the first
 * reading is the baseline, a route or stop that appears or disappears is not a platform change, and nothing is inferred from timetables or guessed.
 */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID)
public final class PlatformChanges {
    /** What changed at one call of one route. */
    public record Change(String dimension, long stationId, String stationName, String route, String from, String to) {}

    private static Map<String, String> last = null;   // "dimension:routeId:stationId:nth" -> platform name; null until the baseline reading

    private PlatformChanges() {}

    public static void reset() { last = null; }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent t) {
        if (t.phase != TickEvent.Phase.END || t.getServer() == null || t.getServer().getTickCount() % 100 != 53) return;
        Map<String, String> now = new HashMap<>();
        Map<String, MtrNetwork.RouteCall> calls = new HashMap<>();
        for (String dim : MtrNetwork.dimensions()) for (var c : MtrNetwork.routeCalls(dim)) {
            String key = dim + ":" + c.routeId() + ":" + c.stationId() + ":" + c.nth();
            now.put(key, c.platform()); calls.put(key, c);
        }
        if (now.isEmpty()) return;   // MTR has nothing loaded: not "every platform vanished"
        for (var ch : diff(last, now, calls)) tell(ch);
        last = now;
    }

    /** The platform changes between two readings (empty for the baseline). Public for tests. */
    public static List<Change> diff(Map<String, String> before, Map<String, String> now, Map<String, MtrNetwork.RouteCall> calls) {
        List<Change> out = new ArrayList<>();
        if (before == null) return out;
        for (var e : now.entrySet()) {
            String was = before.get(e.getKey());
            if (was == null || was.equals(e.getValue()) || was.isBlank() || e.getValue().isBlank()) continue;
            var c = calls.get(e.getKey());
            if (c == null) continue;
            out.add(new Change(e.getKey().substring(0, e.getKey().indexOf(':')), c.stationId(), c.stationName(), c.routeName(), was, e.getValue()));
        }
        return out;
    }

    /** Public for the GameTest. */
    public static void tell(Change ch) {
        var done = new java.util.HashSet<String>();
        for (StationBoardBlockEntity b : StationBoardBlockEntity.loaded()) {
            var level = b.getLevel();
            if (level == null || level.isClientSide() || !b.bound() || b.stationId() != ch.stationId()) continue;
            if (!MtrNetwork.dimensionId(level.dimension().location().toString()).equals(ch.dimension())) continue;
            String text = StationLanguage.of(ch.dimension(), ch.stationId()).lang().platformChanged(ch.route(), b.stationName(), ch.from(), ch.to());
            var pos = b.getBlockPos();
            for (ServerPlayer p : ((net.minecraft.server.level.ServerLevel) level).players()) {
                if (p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > StationAnnouncer.RADIUS * StationAnnouncer.RADIUS) continue;
                if (!done.add(p.getUUID() + text)) continue;
                p.sendSystemMessage(Component.literal("[Station] " + text));
                p.displayClientMessage(Component.literal(text), true);
            }
        }
    }
}
