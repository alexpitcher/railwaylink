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
    /** Bumped whenever the messages change incompatibly (6: the bind screen messages; 2: separate request and reply messages with fixed directions). A mismatched client or server is refused when connecting. */
    private static final String PROTOCOL = "6";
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
        CHANNEL.registerMessage(2, ConsoleAction.class, ConsoleAction::write, ConsoleAction::read, DashboardNet::onConsoleAction, java.util.Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(3, ConsoleView.class, ConsoleView::write, ConsoleView::read, DashboardNet::onConsoleView, java.util.Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(4, ConsoleSetup.class, ConsoleSetup::write, ConsoleSetup::read, DashboardNet::onConsoleSetup, java.util.Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER));
        BindNet.register(CHANNEL, 5);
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


    // ---- control-room console (adapted from BorderLink's console protocol; the argument is a string, not a UUID) ----

    /** Client to server: one button of the seated console. The server believes only the mount, the operation and a short argument, and re-checks everything. */
    public record ConsoleAction(int mount, String action, String arg) {
        void write(FriendlyByteBuf b) { b.writeVarInt(mount); b.writeUtf(action, 24); b.writeUtf(arg, 96); }
        static ConsoleAction read(FriendlyByteBuf b) { return new ConsoleAction(b.readVarInt(), b.readUtf(24), b.readUtf(96)); }
    }

    /** Server to client: the private snapshot for the seated player ({@code mount} -1 means "open setup", the body then describes the desk). */
    public record ConsoleView(int mount, net.minecraft.nbt.CompoundTag body) {
        void write(FriendlyByteBuf b) { b.writeVarInt(mount); b.writeNbt(body); }
        static ConsoleView read(FriendlyByteBuf b) { return new ConsoleView(b.readVarInt(), b.readNbt()); }
    }

    /** Client to server: the setup screen's Done. */
    public record ConsoleSetup(BlockPos pos, java.util.UUID instance, String layout, String scope) {
        void write(FriendlyByteBuf b) { b.writeBlockPos(pos); b.writeUUID(instance); b.writeUtf(layout, 3); b.writeUtf(scope, 48); }
        static ConsoleSetup read(FriendlyByteBuf b) { return new ConsoleSetup(b.readBlockPos(), b.readUUID(), b.readUtf(3), b.readUtf(48)); }
    }

    private static void onConsoleSetup(ConsoleSetup m, Supplier<NetworkEvent.Context> sup) {
        var ctx = sup.get();
        ctx.enqueueWork(() -> { if (ctx.getSender() != null) io.github.alexpitcher.railwaylink.console.ConsoleSettings.save(ctx.getSender(), m); });
        ctx.setPacketHandled(true);
    }

    private static void onConsoleAction(ConsoleAction a, Supplier<NetworkEvent.Context> sup) {
        var ctx = sup.get();
        ServerPlayer p = ctx.getSender();
        ctx.enqueueWork(() -> {
            if (p != null && p.getVehicle() instanceof io.github.alexpitcher.railwaylink.console.ConsoleSeat mount && p.level().isLoaded(mount.anchor())
                    && p.level().getBlockEntity(mount.anchor()) instanceof io.github.alexpitcher.railwaylink.block.ConsoleDesk desk) desk.handle(p, a.mount(), a.action(), a.arg());
        });
        ctx.setPacketHandled(true);
    }

    private static void onConsoleView(ConsoleView v, Supplier<NetworkEvent.Context> sup) {
        var ctx = sup.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.alexpitcher.railwaylink.client.ConsoleClient.receive(v)));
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

    public static DashboardService.Viewer viewerOf(ServerPlayer p, String scope) { return viewerOf(p, scope, true); }

    /** {@code adminView}: whether a server admin asked to see every company; at a bound console the admin keeps their authority over that one company. */
    public static DashboardService.Viewer viewerOf(ServerPlayer p, String scope, boolean adminView) {
        return new DashboardService.Viewer(p.getUUID(), p.getUUID().toString(), io.github.alexpitcher.railwaylink.Authority.isAdmin(p), MtrNetwork.dimensionId(p.level().dimension().location().toString()), scope == null || scope.isEmpty() ? null : scope, io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.directory().administeredBy(p), adminView || (scope != null && !scope.isEmpty()));
    }

    /** Builds the reply to a request. Separate from the packet plumbing so it can be tested. */
    public static JsonObject reply(ServerPlayer p, BlockPos pos, String requestJson, boolean open) {
        JsonObject out = new JsonObject();
        if (!inReach(p, pos)) { out.addProperty("error", "Not at a Railway Administration block."); return out; }
        String[] why = {null};
        String scope = scopeFor(p, pos, why);
        if (scope == null) { out.addProperty("error", why[0]); return out; }
        io.github.alexpitcher.railwaylink.dashboard.AdminActions.players(new ServerPlayers(p.getServer()));
        boolean wantsAdminView = false;
        try { var rq = JsonParser.parseString(requestJson).getAsJsonObject(); wantsAdminView = rq.has("adminView") && rq.get("adminView").getAsBoolean(); } catch (RuntimeException ignored) { }
        var viewer = viewerOf(p, scope, wantsAdminView);
        String rid = null;
        try { var rq = JsonParser.parseString(requestJson).getAsJsonObject(); if (rq.has("rid") && rq.get("rid").isJsonPrimitive()) rid = rq.get("rid").getAsString(); } catch (RuntimeException ignored) { }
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
        if (rid != null) out.addProperty("rid", rid);   // lets the client show the result against the request it answers, not against whatever is selected by now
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
