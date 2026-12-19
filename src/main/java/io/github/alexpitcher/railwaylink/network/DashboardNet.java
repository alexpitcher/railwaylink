package io.github.alexpitcher.railwaylink.network;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * One message type in both directions, carrying JSON: the client asks ("refresh" or an action), the server answers with the viewer's
 * snapshot (and the result of an action). The server decides everything: it checks the player is really at the block and builds the
 * viewer from the connection, never from anything the client says about itself.
 */
public final class DashboardNet {
    /** Bumped whenever the messages change incompatibly (2: separate request and reply messages with fixed directions). A mismatched client or server is refused when connecting. */
    private static final String PROTOCOL = "4";
    private static final int MAX_JSON = 1 << 18;
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(new ResourceLocation(RailwayLink.MOD_ID, "main"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    public record Msg(BlockPos pos, String json) {
        void encode(FriendlyByteBuf b) { b.writeBlockPos(pos); b.writeUtf(json, MAX_JSON); }
        static Msg decode(FriendlyByteBuf b) { return new Msg(b.readBlockPos(), b.readUtf(MAX_JSON)); }
    }

    private DashboardNet() {}

    /** Server-bound requests and client-bound replies are separate messages with a fixed direction each. */
    public static void register() {
        CHANNEL.registerMessage(0, Msg.class, Msg::encode, Msg::decode, DashboardNet::handleRequest, java.util.Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(1, Reply.class, Reply::encode, Reply::decode, DashboardNet::handleReply, java.util.Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT));
    }

    public record Reply(BlockPos pos, String json) {
        void encode(FriendlyByteBuf b) { b.writeBlockPos(pos); b.writeUtf(json, MAX_JSON); }
        static Reply decode(FriendlyByteBuf b) { return new Reply(b.readBlockPos(), b.readUtf(MAX_JSON)); }
    }

    private static void handleRequest(Msg m, Supplier<NetworkEvent.Context> sup) {
        var ctx = sup.get();
        ctx.enqueueWork(() -> { if (ctx.getSender() != null) answer(ctx.getSender(), m.pos(), m.json()); });
        ctx.setPacketHandled(true);
    }

    /**
     * Runs on the network thread, so nothing is touched here: the work is queued onto Minecraft's client thread, where screens may be
     * created and mutated. (Handling it on the network thread is what crashed the client when the admin block was opened.)
     */
    private static void handleReply(Reply r, Supplier<NetworkEvent.Context> sup) {
        var ctx = sup.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.alexpitcher.railwaylink.client.DashboardClient.receive(r.pos(), r.json())));
        ctx.setPacketHandled(true);
    }

    private static boolean isConsole(net.minecraft.world.level.block.state.BlockState s) { return s.is(Content.RAILWAY_ADMIN.get()) || s.is(Content.RAILWAY_WORKSTATION.get()); }

    /** The player must be next to a Railway Administration block or a control-room workstation. */
    public static boolean inReach(ServerPlayer p, BlockPos pos) {
        return p.level().isLoaded(pos) && isConsole(p.level().getBlockState(pos)) && p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64;
    }

    /**
     * What a console at {@code pos} lets this player do. Returns the operator scope ({@code ""} for the unscoped administration block),
     * or null with {@code why[0]} set when the player may not use it.
     */
    public static String scopeFor(ServerPlayer p, BlockPos pos, String[] why) {
        var state = p.level().getBlockState(pos);
        if (!state.is(Content.RAILWAY_WORKSTATION.get())) return "";
        var be = p.level().getBlockEntity(pos);
        String op = be instanceof io.github.alexpitcher.railwaylink.block.WorkstationBlockEntity w ? w.operator() : null;
        if (op == null) { why[0] = "This workstation is not bound to an operator. An operator administrator binds it with /railwaylink workstation bind."; return null; }
        var reg = io.github.alexpitcher.railwaylink.ServerState.operators();
        String boundUid = be instanceof io.github.alexpitcher.railwaylink.block.WorkstationBlockEntity w2 ? w2.operatorUid() : null;
        if (reg.get(op).isEmpty() || (boundUid != null && !boundUid.equals(reg.get(op).get().uid()))) { why[0] = "This workstation is bound to an operator that no longer exists. An operator administrator binds it again with /railwaylink workstation bind."; return null; }
        if (!io.github.alexpitcher.railwaylink.Authority.isAdmin(p) && !reg.get(op).get().members().containsKey(p.getUUID())) { why[0] = "You are not staff of " + op + "; this workstation is theirs."; return null; }
        return op;
    }

    public static DashboardService.Viewer viewerOf(ServerPlayer p, String scope) {
        return new DashboardService.Viewer(p.getUUID(), p.getUUID().toString(), io.github.alexpitcher.railwaylink.Authority.isAdmin(p), MtrNetwork.dimensionId(p.level().dimension().location().toString()), scope == null || scope.isEmpty() ? null : scope, io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.directory().administeredBy(p));
    }

    /** Builds the reply to a request. Separate from the packet plumbing so it can be tested. */
    public static JsonObject reply(ServerPlayer p, BlockPos pos, String requestJson, boolean open) {
        JsonObject out = new JsonObject();
        if (!inReach(p, pos)) { out.addProperty("error", "Not at a Railway Administration block."); return out; }
        String[] why = {null};
        String scope = scopeFor(p, pos, why);
        if (scope == null) { out.addProperty("error", why[0]); return out; }
        io.github.alexpitcher.railwaylink.dashboard.AdminActions.players(new ServerPlayers(p.getServer()));
        var viewer = viewerOf(p, scope);
        try {
            JsonObject req = JsonParser.parseString(requestJson).getAsJsonObject();
            if (!"refresh".equals(req.has("type") ? req.get("type").getAsString() : "")) out.add("result", DashboardService.act(viewer, req));
        } catch (RuntimeException e) {
            JsonObject bad = new JsonObject();
            bad.addProperty("ok", false);
            bad.addProperty("message", "Malformed request");
            out.add("result", bad);
        }
        out.add("snapshot", DashboardService.snapshot(viewer));
        if (open) out.addProperty("open", true);
        return out;
    }

    private static void answer(ServerPlayer p, BlockPos pos, String json) { send(p, pos, reply(p, pos, json, false)); }

    /** Server to client: open the screen with a fresh snapshot. */
    public static String open(ServerPlayer p, BlockPos pos) {
        var out = reply(p, pos, "{\"type\":\"refresh\"}", true);
        if (out.has("error")) return out.get("error").getAsString();
        send(p, pos, out);
        return null;
    }

    private static void send(ServerPlayer p, BlockPos pos, JsonObject out) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new Reply(pos, out.toString()));
    }
}
