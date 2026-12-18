package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.ServerState;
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
                sidingId -> MtrNetwork.depotOfSiding(dim, sidingId), platformId -> MtrNetwork.stationOfPlatform(dim, platformId));
        if (verdict.allowed()) return false;
        ServerState.operators().log(player.getUUID().toString(), "denied", "native MTR edit of " + verdict.blocked() + " (owned by " + verdict.owners() + ")", System.currentTimeMillis());
        player.sendSystemMessage(Component.literal("RailwayLink: that edit touches assets of another operator (" + String.join(", ", verdict.owners())
                + "). Ask an administrator of that operator, or a server admin."));
        return true;
    }
}
