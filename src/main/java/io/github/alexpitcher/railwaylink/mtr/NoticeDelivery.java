package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.api.RailwayServiceEvent;
import io.github.alexpitcher.railwaylink.core.notice.NoticeBatcher;
import io.github.alexpitcher.railwaylink.core.notice.Notices;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Tells staff (and, if enabled, everyone in the dimension) about confirmed service events, in chat. */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID)
public final class NoticeDelivery {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue PUBLIC_ANNOUNCEMENTS;
    public static final ForgeConfigSpec.BooleanValue ENFORCE_APPROVALS;

    static {
        var b = new ForgeConfigSpec.Builder();
        PUBLIC_ANNOUNCEMENTS = b.comment("Announce confirmed cancellations, holds and late departures to passengers standing near the station board of a station the service calls at (not the whole dimension). Staff always get operational notices.")
                .define("publicAnnouncements", false);
        ENFORCE_APPROVALS = b.comment("With BorderLink installed: departures of an international route are not run until every country it passes through has approved it (BorderLink's country approvals). Only applies where the depot runs that one route, so the route of each departure is certain.")
                .define("enforceCountryApprovals", true);
        SPEC = b.build();
    }

    /** A bulk change (withdrawing every hold on a depot, say) is announced once and then summarised, not sent line by line. */
    static final int WINDOW_TICKS = 60;
    private static final NoticeBatcher BATCH = new NoticeBatcher(WINDOW_TICKS);

    private NoticeDelivery() {}

    @SubscribeEvent
    public static void onTick(net.minecraftforge.event.TickEvent.ServerTickEvent t) {
        if (t.phase != net.minecraftforge.event.TickEvent.Phase.END || t.getServer() == null || t.getServer().getTickCount() % 10 != 0) return;
        for (var line : BATCH.expire(t.getServer().getTickCount())) {
            var p = t.getServer().getPlayerList().getPlayer(line.player());
            if (p != null) p.sendSystemMessage(Component.literal(line.text()));
        }
    }

    @SubscribeEvent
    public static void onEvent(RailwayServiceEvent evt) {
        var e = evt.event();
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server != null && e.subject() != null && e.subject().startsWith("agreement:")
                && (e.type() == io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.AGREEMENT_EXPIRING || e.type() == io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.AGREEMENT_EXPIRED)) {
            var reg = ServerState.operators();
            var ag = reg.agreements().stream().filter(x -> ("agreement:" + x.id()).equals(e.subject())).findFirst().orElse(null);
            if (ag == null) return;
            String text = "Agreement " + ag.id() + " (" + ag.kind().name().toLowerCase().replace('_', ' ') + ", " + ag.grantor() + " -> " + ag.grantee() + ") "
                    + (e.type() == io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type.AGREEMENT_EXPIRING ? "expires within a day." : "has expired.");
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                boolean party = reg.get(ag.grantor()).map(o -> o.members().containsKey(p.getUUID())).orElse(false) || reg.get(ag.grantee()).map(o -> o.members().containsKey(p.getUUID())).orElse(false);
                if (party) p.sendSystemMessage(Component.literal("[RailwayLink] " + text));
            }
            return;
        }
        if (server == null || e.subject() == null || !e.subject().startsWith("depot:")) return;
        String subject = depotName(e.dimension(), e.subject().substring("depot:".length()));
        var online = server.getPlayerList().getPlayers().stream()
                .filter(p -> MtrNetwork.dimensionId(p.level().dimension().location().toString()).equals(e.dimension())).toList();
        // Passengers hear a service's news only at the station: the same audience as the station's own announcement (near its board).
        var heard = StationAnnouncer.audience(e, online);
        var items = Notices.recipientItems(ServerState.operators(), e, subject, online.stream().map(ServerPlayer::getUUID).toList(),
                heard, PUBLIC_ANNOUNCEMENTS.get());
        long now = server.getTickCount();
        for (ServerPlayer p : online) {
            var item = items.get(p.getUUID());
            if (item == null) continue;
            String line = BATCH.offer(now, p.getUUID(), item.group(), e.departureIndex(), item.text(), item.more());
            if (line != null) p.sendSystemMessage(Component.literal(line));
        }
    }

    private static String depotName(String dim, String hex) {
        for (var d : MtrNetwork.depots(dim)) if (d.ref().mtrId() == Long.parseUnsignedLong(hex, 16)) return d.name();
        return "depot " + hex;
    }
}
