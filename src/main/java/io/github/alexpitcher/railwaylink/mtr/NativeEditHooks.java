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
        var verdict = NativeEditGuard.decide(ServerState.operators(), player.getUUID(), io.github.alexpitcher.railwaylink.Authority.isAdmin(player), dim, touched,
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

    private record Deferred(String dim, ServerPlayer player, java.util.List<io.github.alexpitcher.railwaylink.core.operator.AssetRef> candidates, int[] left) {}

    private static final java.util.List<Deferred> DEFERRED = new java.util.ArrayList<>();
    private static final int CHECK_EVERY_TICKS = 20, CHECKS = 3;

    /** Forget queued verifications (server stopping). */
    public static synchronized void reset() { DEFERRED.clear(); }

    /**
     * An allowed edit: nothing is claimed yet. MTR applies the request on its own schedule, so ownership is settled afterwards by looking at
     * what MTR actually has: assets this packet could have created are claimed only once they exist (and did not before), and anything owned
     * that MTR no longer has (deleted directly or by cascade) is forgotten. A creation that MTR refused claims nothing.
     */
    private static void claimNew(String content, ServerPlayer player, String dim) {
        var carried = AssetClaims.carried(content, dim);
        for (long[] pair : NativeEditGuard.parse(content).railPairs()) carried.add(new io.github.alexpitcher.railwaylink.core.operator.AssetRef(io.github.alexpitcher.railwaylink.core.operator.AssetRef.Kind.RAIL, dim, MtrNetwork.railKey(MtrNetwork.railHex(pair))));
        var fresh = new java.util.ArrayList<io.github.alexpitcher.railwaylink.core.operator.AssetRef>();
        for (var a : carried) if (!MtrNetwork.exists(a)) fresh.add(a); // exists() answers true while MTR cannot be asked, so those are never claimed
        synchronized (NativeEditHooks.class) { DEFERRED.add(new Deferred(dim, player, fresh, new int[] {CHECKS})); }
    }

    /** Called every server tick; runs the queued verifications every {@code CHECK_EVERY_TICKS}. */
    public static void tick(long serverTick) {
        if (serverTick % CHECK_EVERY_TICKS != 0) return;
        java.util.List<Deferred> run;
        synchronized (NativeEditHooks.class) { if (DEFERRED.isEmpty()) return; run = new java.util.ArrayList<>(DEFERRED); }
        for (Deferred d : run) {
            MtrNetwork.runOnSimulator(d.dim(), sim -> verify(sim, d));
            if (--d.left()[0] <= 0) synchronized (NativeEditHooks.class) { DEFERRED.remove(d); }
        }
    }

    private static void verify(org.mtr.core.simulation.Simulator sim, Deferred d) {
        var reg = ServerState.operators();
        long now = System.currentTimeMillis();
        var confirmed = new java.util.ArrayList<io.github.alexpitcher.railwaylink.core.operator.AssetRef>();
        for (var a : d.candidates()) if (MtrNetwork.existsOn(sim, a)) confirmed.add(a);
        d.candidates().removeAll(confirmed);
        if (!confirmed.isEmpty()) {
            // Territory rule first (fail closed under BorderLink): what the player may not claim stays unowned and is reported, never silently taken.
            var claims = io.github.alexpitcher.railwaylink.dashboard.Claims.forPlayer(d.player(), d.dim());
            var allowed = new java.util.ArrayList<io.github.alexpitcher.railwaylink.core.operator.AssetRef>();
            String refused = null;
            for (var a : confirmed) { String why = claims.refusal(a); if (why == null) allowed.add(a); else if (refused == null) refused = why; }
            var claimed = AssetClaims.claimNew(reg, d.player().getUUID(), d.player().getUUID().toString(), allowed, a -> false, now);
            if (refused != null) { String msg = "RailwayLink: not claimed automatically: " + refused; d.player().server.execute(() -> d.player().sendSystemMessage(Component.literal(msg))); }
            if (!claimed.isEmpty()) d.player().server.execute(() -> d.player().sendSystemMessage(Component.literal("RailwayLink: " + claimed.size() + " new asset(s) assigned to your operator.")));
        }
        for (var owned : reg.ownedIn(d.dim())) if (!MtrNetwork.existsOn(sim, owned)) reg.forget("mtr", owned, now);
        for (var link : reg.interchanges()) {
            if (!link.a().dimension().equals(d.dim())) continue;
            if (!MtrNetwork.existsOn(sim, link.a())) reg.forgetInterchangesOf(link.a(), now);
            else if (!MtrNetwork.existsOn(sim, link.b())) reg.forgetInterchangesOf(link.b(), now);
        }
    }
}
