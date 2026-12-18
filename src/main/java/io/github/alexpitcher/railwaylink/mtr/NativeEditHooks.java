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
        NativeEditGuard.Touched touched = NativeEditGuard.parse(content);
        if (touched.isEmpty()) return false;
        touched = withRails(touched, MtrNetwork.dimensionId(holder.data.level().dimension().location().toString()));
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

    /** Resolves the rails a request names (hex ids, position pairs, node positions) to ownership keys. */
    static NativeEditGuard.Touched withRails(NativeEditGuard.Touched t, String dim) {
        if (t.railHex().isEmpty() && t.railPairs().isEmpty() && t.nodes().isEmpty()) return t;
        java.util.Set<Long> keys = new java.util.LinkedHashSet<>();
        for (String hex : t.railHex()) keys.add(MtrNetwork.railKey(hex));
        for (long[] pair : t.railPairs()) keys.add(MtrNetwork.railKey(MtrNetwork.railHex(pair)));
        for (long[] n : t.nodes()) keys.addAll(MtrNetwork.railsAtNode(dim, n[0], n[1], n[2]));
        return t.withRails(keys);
    }

    /** Assets this packet creates become the creating player's operator's, when that is unambiguous. */
    private static void claimNew(String content, ServerPlayer player, String dim) {
        var carried = AssetClaims.carried(content, dim);
        for (long[] pair : NativeEditGuard.parse(content).railPairs()) carried.add(new io.github.alexpitcher.railwaylink.core.operator.AssetRef(io.github.alexpitcher.railwaylink.core.operator.AssetRef.Kind.RAIL, dim, MtrNetwork.railKey(MtrNetwork.railHex(pair))));
        if (carried.isEmpty()) return;
        var claimed = AssetClaims.claimNew(ServerState.operators(), player.getUUID(), player.getUUID().toString(), carried, MtrNetwork::exists, System.currentTimeMillis());
        if (!claimed.isEmpty()) player.sendSystemMessage(Component.literal("RailwayLink: " + claimed.size() + " new asset(s) assigned to your operator."));
    }
}
