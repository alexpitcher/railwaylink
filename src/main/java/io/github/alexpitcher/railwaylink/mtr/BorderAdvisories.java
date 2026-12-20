package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity;
import io.github.alexpitcher.railwaylink.compat.BorderLinkAdvisories;
import io.github.alexpitcher.railwaylink.core.border.BorderAdvisory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * BorderLink advisories at stations (#7). Every two seconds the current advisories are read; a crossing "inside or next to" a station (within
 * {@link #MARGIN} blocks of its area) puts a line on that station's boards, and when an advisory starts or ends the players near its boards hear it,
 * in the station's language. The first reading after start is the baseline: nothing already in force is announced as news.
 */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID)
public final class BorderAdvisories {
    public static final int MARGIN = 16;

    private static volatile Map<String, List<BorderAdvisory>> byStation = Map.of();   // "dimension:stationId" -> advisories
    private static Map<String, BorderAdvisory> last = null;                           // null until the baseline reading

    private BorderAdvisories() {}

    public static void reset() { byStation = Map.of(); last = null; }

    /** The board line for this station: closed first, then works; null when BorderLink reports nothing at it. */
    public static String noticeAt(String dim, long stationId) {
        var here = byStation.get(dim + ":" + stationId);
        if (here == null || here.isEmpty()) return null;
        for (var a : here) if (a.kind() == BorderAdvisory.Kind.CLOSED) return a.boardNotice();
        return here.get(0).boardNotice();
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent t) {
        if (t.phase != TickEvent.Phase.END || t.getServer() == null || t.getServer().getTickCount() % 40 != 11) return;
        var src = BorderLinkAdvisories.source();
        if (!src.available()) { if (!byStation.isEmpty()) reset(); return; }
        apply(src.current(t.getServer()));
    }

    /** Takes a reading of BorderLink's current advisories: updates the board lines and announces what started or ended since the last reading. Public for the GameTest. */
    public static void apply(List<BorderAdvisory> now) {
        Map<String, List<BorderAdvisory>> index = new HashMap<>();
        for (BorderAdvisory a : now) {
            String dim = MtrNetwork.dimensionId(a.dimension());
            for (long station : MtrNetwork.stationsNear(dim, a.x(), a.z(), MARGIN)) index.computeIfAbsent(dim + ":" + station, k -> new ArrayList<>()).add(a);
        }
        byStation = index;
        var before = last;
        Map<String, BorderAdvisory> cur = new LinkedHashMap<>();
        for (var a : now) cur.put(a.id(), a);
        last = cur;
        if (before == null) return;   // baseline
        var changes = BorderAdvisory.diff(before, now);
        for (var a : changes.started()) tell(a, false);
        for (var a : changes.reopened()) tell(a, true);
    }

    private static void tell(BorderAdvisory a, boolean reopened) {
        String dim = MtrNetwork.dimensionId(a.dimension());
        var stations = new java.util.HashSet<>(MtrNetwork.stationsNear(dim, a.x(), a.z(), MARGIN));
        var done = new java.util.HashSet<String>();
        for (StationBoardBlockEntity b : StationBoardBlockEntity.loaded()) {
            var level = b.getLevel();
            if (level == null || level.isClientSide() || !b.bound()) continue;
            if (!MtrNetwork.dimensionId(level.dimension().location().toString()).equals(dim) || !stations.contains(b.stationId())) continue;
            var lang = StationLanguage.of(dim, b.stationId()).lang();
            String text = reopened ? a.reopenedAnnouncement(lang) : a.announcement(lang);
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
