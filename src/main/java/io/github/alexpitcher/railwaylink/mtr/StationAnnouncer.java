package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.api.RailwayServiceEvent;
import io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity;
import io.github.alexpitcher.railwaylink.core.announce.Announcements;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Station public address: players standing near a station board hear (in chat and on the action bar) about confirmed holds, releases,
 * cancellations and blocked departures of services that call at that board's station. A board is the physical marker of a station's
 * passenger area, so no board means no announcement; nothing is announced from a request MTR has not carried out.
 */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID)
public final class StationAnnouncer {
    public static final double RADIUS = 32;
    private static final Announcements.Throttle THROTTLE = new Announcements.Throttle(20_000);

    public record Heard(ServerPlayer player, String text) {}

    private StationAnnouncer() {}

    public static void reset() { THROTTLE.clear(); }

    @SubscribeEvent
    public static void onEvent(RailwayServiceEvent evt) {
        for (Heard h : plan(evt.event(), System.currentTimeMillis(), l -> l.players())) {
            h.player().sendSystemMessage(Component.literal("[Station] " + h.text()));
            h.player().displayClientMessage(Component.literal(h.text()), true);
        }
    }

    static io.github.alexpitcher.railwaylink.core.announce.Lang stationLang(String dim, long stationId) { return StationLanguage.of(dim, stationId).lang(); }

    /** The name of the company that owns this station, or null if nobody does. */
    private static String stationOperator(String dim, long stationId) {
        return io.github.alexpitcher.railwaylink.ServerState.operators().ownerOf(new io.github.alexpitcher.railwaylink.core.operator.AssetRef(io.github.alexpitcher.railwaylink.core.operator.AssetRef.Kind.STATION, dim, stationId))
                .map(io.github.alexpitcher.railwaylink.core.operator.Operator::name).orElse(null);
    }

    /**
     * The players who can hear a station announcement for this event: those within {@link #RADIUS} of a bound board at a station that
     * calls at the event's siding. Pure query (no throttle, nothing sent), so it can be asked alongside {@link #plan}.
     */
    public static java.util.Set<java.util.UUID> audience(ServiceEvent e, java.util.Collection<ServerPlayer> dimensionPlayers) {
        var heard = new java.util.HashSet<java.util.UUID>();
        if (e.sidingId() == -1 || Announcements.text(e, "x") == null) return heard;
        for (StationBoardBlockEntity b : StationBoardBlockEntity.loaded()) {
            var level = b.getLevel();
            if (level == null || level.isClientSide() || !b.bound()) continue;
            String dim = MtrNetwork.dimensionId(level.dimension().location().toString());
            if (!dim.equals(e.dimension()) || !MtrNetwork.sidingsCallingAt(dim, b.stationId()).contains(e.sidingId())) continue;
            var pos = b.getBlockPos();
            for (ServerPlayer p : dimensionPlayers) {
                if (p.level() == level && p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= RADIUS * RADIUS) heard.add(p.getUUID());
            }
        }
        return heard;
    }

    /** Who hears what for this event (without sending): one announcement per station, to everyone near any of its boards. */
    public static List<Heard> plan(ServiceEvent e, long now, java.util.function.Function<net.minecraft.server.level.ServerLevel, ? extends Iterable<ServerPlayer>> players) {
        List<Heard> out = new ArrayList<>();
        if (e.sidingId() == -1 || Announcements.text(e, "x") == null) return out;
        var done = new java.util.HashSet<String>();
        var suppressed = new java.util.HashSet<String>();
        for (StationBoardBlockEntity b : StationBoardBlockEntity.loaded()) {
            var level = b.getLevel();
            if (level == null || level.isClientSide() || !b.bound()) continue;
            String dim = MtrNetwork.dimensionId(level.dimension().location().toString());
            if (!dim.equals(e.dimension()) || !MtrNetwork.sidingsCallingAt(dim, b.stationId()).contains(e.sidingId())) continue;
            String text = Announcements.text(e, b.stationName(), stationOperator(dim, b.stationId()), stationLang(dim, b.stationId()));
            if (text == null) continue;
            String key = dim + ":" + b.stationId() + ":" + e.type();
            if (suppressed.contains(key)) continue;
            if (done.add(key) && !THROTTLE.allow(key, now)) { suppressed.add(key); continue; } // first board of a station asks; its other boards follow that answer
            var pos = b.getBlockPos();
            for (ServerPlayer p : players.apply((net.minecraft.server.level.ServerLevel) level)) {
                if (p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > RADIUS * RADIUS) continue;
                if (out.stream().anyMatch(h -> h.player() == p && h.text().equals(text))) continue;
                out.add(new Heard(p, text));
            }
        }
        return out;
    }
}
