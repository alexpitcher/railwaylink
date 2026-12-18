package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.guard.AssetClaims;
import io.github.alexpitcher.railwaylink.core.guard.NativeEditGuard;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.mtr.mapping.holder.ServerPlayerEntity;

/** Called from {@code PacketGuardMixin} for every MTR request packet that reaches the server from a player. */
public final class NativeEditHooks {
    private NativeEditHooks() {}

    /** True when the packet must not run: the player is not allowed to touch an asset it names. The player is told and the refusal audited. */
    public static boolean veto(String content, ServerPlayerEntity holder) {
        if (holder == null || content == null) return false;
        var touched = NativeEditGuard.parse(content);
        if (touched.isEmpty()) return false;
        ServerPlayer player = holder.data;
        String dim = MtrNetwork.dimensionId(player.level().dimension().location().toString());
        var verdict = NativeEditGuard.decide(ServerState.operators(), player.getUUID(), player.hasPermissions(2), dim, touched,
                sidingId -> MtrNetwork.depotOfSiding(dim, sidingId), platformId -> MtrNetwork.stationOfPlatform(dim, platformId), System.currentTimeMillis());
        if (verdict.allowed()) { claimNew(content, player, dim); return false; }
        ServerState.operators().log(player.getUUID().toString(), "denied", "native MTR edit of " + verdict.blocked() + " (owned by " + verdict.owners() + ")", System.currentTimeMillis());
        player.sendSystemMessage(Component.literal("RailwayLink: that edit touches assets of another operator (" + String.join(", ", verdict.owners())
                + "). Ask an administrator of that operator, or a server admin."));
        return true;
    }

    /** Assets this packet creates become the creating player's operator's, when that is unambiguous. */
    private static void claimNew(String content, ServerPlayer player, String dim) {
        var carried = AssetClaims.carried(content, dim);
        if (carried.isEmpty()) return;
        var claimed = AssetClaims.claimNew(ServerState.operators(), player.getUUID(), player.getUUID().toString(), carried, MtrNetwork::exists, System.currentTimeMillis());
        if (!claimed.isEmpty()) player.sendSystemMessage(Component.literal("RailwayLink: " + claimed.size() + " new asset(s) assigned to your operator."));
    }
}
