package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity;
import io.github.alexpitcher.railwaylink.core.announce.ArrivalAnnouncements;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Arrival announcements at a station: players near one of its bound boards (the physical marker of the passenger area, as for {@link StationAnnouncer})
 * hear on the action bar that a service is about to arrive, from MTR's own predictions. Checked once a second, and only for stations with a player near.
 */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID)
public final class ArrivalAnnouncer {
    private static final Map<String, Set<String>> ANNOUNCED = new HashMap<>();   // dimension:station -> calls already announced

    private ArrivalAnnouncer() {}

    public static void reset() { ANNOUNCED.clear(); }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent t) {
        if (t.phase != TickEvent.Phase.END || t.getServer() == null || t.getServer().getTickCount() % 20 != 7) return;
        var stationsWithListeners = new HashMap<String, List<ServerPlayer>>();
        var boards = new HashMap<String, StationBoardBlockEntity>();
        for (StationBoardBlockEntity b : StationBoardBlockEntity.loaded()) {
            var level = b.getLevel();
            if (level == null || level.isClientSide() || !b.bound()) continue;
            String dim = MtrNetwork.dimensionId(level.dimension().location().toString());
            String key = dim + ":" + b.stationId();
            var pos = b.getBlockPos();
            for (ServerPlayer p : ((ServerLevel) level).players()) {
                if (p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > StationAnnouncer.RADIUS * StationAnnouncer.RADIUS) continue;
                var list = stationsWithListeners.computeIfAbsent(key, k -> new java.util.ArrayList<>());
                if (!list.contains(p)) list.add(p);
                boards.putIfAbsent(key, b);
            }
        }
        for (var e : stationsWithListeners.entrySet()) {
            var b = boards.get(e.getKey());
            String dim = e.getKey().substring(0, e.getKey().indexOf(':'));
            var arrivals = MtrNetwork.arrivalsFor(dim, List.of(b.stationId()), 8).getOrDefault(b.stationId(), List.of());
            for (String text : ArrivalAnnouncements.due(arrivals, ANNOUNCED.computeIfAbsent(e.getKey(), k -> new HashSet<>()), StationAnnouncer.stationLang(dim, b.stationId())))
                for (ServerPlayer p : e.getValue()) p.displayClientMessage(Component.literal(text), true);
        }
        ANNOUNCED.keySet().removeIf(k -> !stationsWithListeners.containsKey(k));   // nobody near: forget, so the next visitor hears current calls
    }
}
