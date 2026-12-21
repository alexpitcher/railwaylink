package io.github.alexpitcher.railwaylink.network;

import io.github.alexpitcher.railwaylink.bind.BindService;
import io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity;
import io.github.alexpitcher.railwaylink.block.WorkstationBlockEntity;
import io.github.alexpitcher.railwaylink.core.operator.Operator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * The first-bind and reconfigure screen of a workstation or station board. The server sends what the player may choose (the operators
 * they belong to, and the station a board would show); the client sends back one choice. The server decides everything, through
 * {@link BindService}, and checks the player stands at the block.
 */
public final class BindNet {
    public enum Kind { WORKSTATION, BOARD }

    public record Choice(String id, String name) {}

    /** Server to client: what the screen shows. {@code current} is the bound operator (workstation) or station name (board). */
    public record Offer(BlockPos pos, Kind kind, boolean bound, String current, String owner, String station, List<Choice> operators) {
        void write(FriendlyByteBuf b) {
            b.writeBlockPos(pos);
            b.writeEnum(kind);
            b.writeBoolean(bound);
            b.writeUtf(current, 64);
            b.writeUtf(owner, 64);
            b.writeUtf(station, 64);
            b.writeVarInt(operators.size());
            for (Choice c : operators) { b.writeUtf(c.id(), 32); b.writeUtf(c.name(), 64); }
        }
        static Offer read(FriendlyByteBuf b) {
            BlockPos pos = b.readBlockPos();
            Kind kind = b.readEnum(Kind.class);
            boolean bound = b.readBoolean();
            String current = b.readUtf(64), owner = b.readUtf(64), station = b.readUtf(64);
            int n = b.readVarInt();
            List<Choice> ops = new ArrayList<>();
            for (int i = 0; i < n; i++) ops.add(new Choice(b.readUtf(32), b.readUtf(64)));
            return new Offer(pos, kind, bound, current, owner, station, ops);
        }
    }

    /** Client to server: the player's choice. {@code unbind} wins; otherwise {@code operator} (workstations) is bound. */
    public record Set(BlockPos pos, Kind kind, boolean unbind, String operator) {
        void write(FriendlyByteBuf b) { b.writeBlockPos(pos); b.writeEnum(kind); b.writeBoolean(unbind); b.writeUtf(operator, 32); }
        static Set read(FriendlyByteBuf b) { return new Set(b.readBlockPos(), b.readEnum(Kind.class), b.readBoolean(), b.readUtf(32)); }
    }

    private BindNet() {}

    public static void register(SimpleChannel channel, int firstId) {
        channel.registerMessage(firstId, Offer.class, Offer::write, Offer::read, BindNet::onOffer, java.util.Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        channel.registerMessage(firstId + 1, Set.class, Set::write, Set::read, BindNet::onSet, java.util.Optional.of(NetworkDirection.PLAY_TO_SERVER));
    }

    /** Opens the screen for the block at {@code pos} on the player's client, with what this player may choose. */
    public static void offer(ServerPlayer p, BlockPos pos, Kind kind) {
        BlockEntity be = p.level().getBlockEntity(pos);
        boolean bound;
        String current = "";
        List<Choice> ops = List.of();
        String owner = "", station = "";
        if (kind == Kind.WORKSTATION && be instanceof WorkstationBlockEntity ws) {
            bound = ws.operator() != null;
            current = bound ? io.github.alexpitcher.railwaylink.ServerState.operators().get(ws.operator()).map(Operator::name).orElse(ws.operator()) : "";
            ops = BindService.operatorChoices(p).stream().map(o -> new Choice(o.id(), o.name())).toList();
        } else if (kind == Kind.BOARD && be instanceof StationBoardBlockEntity board) {
            bound = board.bound();
            current = bound ? board.stationName() : "";
            owner = BindService.ownerLabel(p, pos);
            station = BindService.stationFor(p, pos).map(s -> s.name()).orElse("");
        } else return;
        Offer offer = new Offer(pos, kind, bound, current, owner, station, ops);
        DashboardNet.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), offer);
    }

    private static void onOffer(Offer o, Supplier<NetworkEvent.Context> sup) {
        var ctx = sup.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.alexpitcher.railwaylink.client.BindClient.open(o)));
        ctx.setPacketHandled(true);
    }

    private static void onSet(Set m, Supplier<NetworkEvent.Context> sup) {
        var ctx = sup.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sp = ctx.getSender();
            if (sp == null) return;
            BlockEntity be = sp.level().isLoaded(m.pos()) ? sp.level().getBlockEntity(m.pos()) : null;
            BindService.Outcome out;
            if (m.kind() == Kind.WORKSTATION && be instanceof WorkstationBlockEntity ws) out = BindService.bindWorkstation(sp, ws, m.unbind() ? null : m.operator());
            else if (m.kind() == Kind.BOARD && be instanceof StationBoardBlockEntity board) out = BindService.bindBoard(sp, board, !m.unbind(), null);
            else out = BindService.Outcome.refused("That block is not set up for this.");
            sp.displayClientMessage(Component.literal(out.message()), true);
        });
        ctx.setPacketHandled(true);
    }
}
