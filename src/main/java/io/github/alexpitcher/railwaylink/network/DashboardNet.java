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
    private static final String PROTOCOL = "1";
    private static final int MAX_JSON = 1 << 18;
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(new ResourceLocation(RailwayLink.MOD_ID, "main"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    public record Msg(BlockPos pos, String json) {
        void encode(FriendlyByteBuf b) { b.writeBlockPos(pos); b.writeUtf(json, MAX_JSON); }
        static Msg decode(FriendlyByteBuf b) { return new Msg(b.readBlockPos(), b.readUtf(MAX_JSON)); }
    }

    private DashboardNet() {}

    public static void register() { CHANNEL.registerMessage(0, Msg.class, Msg::encode, Msg::decode, DashboardNet::handle); }

    private static void handle(Msg m, Supplier<NetworkEvent.Context> sup) {
        var ctx = sup.get();
        if (ctx.getDirection().getReceptionSide().isServer()) {
            ctx.enqueueWork(() -> { if (ctx.getSender() != null) answer(ctx.getSender(), m.pos(), m.json()); });
        } else {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.alexpitcher.railwaylink.client.DashboardClient.receive(m.pos(), m.json()));
        }
        ctx.setPacketHandled(true);
    }

    /** The player must be next to a Railway Administration block. */
    public static boolean inReach(ServerPlayer p, BlockPos pos) {
        return p.level().isLoaded(pos) && p.level().getBlockState(pos).is(Content.RAILWAY_ADMIN.get()) && p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64;
    }

    public static DashboardService.Viewer viewerOf(ServerPlayer p) {
        return new DashboardService.Viewer(p.getUUID(), p.getUUID().toString(), p.hasPermissions(2), MtrNetwork.dimensionId(p.level().dimension().location().toString()));
    }

    /** Builds the reply to a request. Separate from the packet plumbing so it can be tested. */
    public static JsonObject reply(ServerPlayer p, BlockPos pos, String requestJson, boolean open) {
        JsonObject out = new JsonObject();
        if (!inReach(p, pos)) { out.addProperty("error", "Not at a Railway Administration block."); return out; }
        var viewer = viewerOf(p);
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
    public static void open(ServerPlayer p, BlockPos pos) { send(p, pos, reply(p, pos, "{\"type\":\"refresh\"}", true)); }

    private static void send(ServerPlayer p, BlockPos pos, JsonObject out) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new Msg(pos, out.toString()));
    }
}
