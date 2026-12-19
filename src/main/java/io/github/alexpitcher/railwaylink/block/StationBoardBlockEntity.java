package io.github.alexpitcher.railwaylink.block;

import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.core.board.Board;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A departure board bound to one station. The server asks MTR for that station's predictions every two seconds and sends the clients
 * only the resulting text lines, which are what any passenger could read off a real board.
 */
public final class StationBoardBlockEntity extends BlockEntity {
    private long stationId = -1;
    private String stationName = "";
    private List<String> lines = List.of();

    public StationBoardBlockEntity(BlockPos pos, BlockState state) { super(Content.STATION_BOARD_ENTITY.get(), pos, state); }

    public long stationId() { return stationId; }
    public String stationName() { return stationName; }
    public List<String> lines() { return lines; }

    public void bind(long id, String name) {
        stationId = id;
        stationName = name == null ? "" : name;
        lines = List.of();
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    static void tick(Level level, BlockPos pos, BlockState state, StationBoardBlockEntity board) {
        if ((level.getGameTime() + pos.hashCode()) % 40 != 0) return;
        board.refresh(level, pos, state);
    }

    /** Re-reads MTR's predictions and pushes them to clients if they changed. Public for the GameTest. */
    public void refresh(Level level, BlockPos pos, BlockState state) {
        if (stationId < 0) return;
        String dim = MtrNetwork.dimensionId(level.dimension().location().toString());
        List<String> next = Board.lines(MtrNetwork.arrivals(dim, stationId, Board.LINES * 2));
        if (next.equals(lines)) return;
        lines = next;
        level.sendBlockUpdated(pos, state, state, 2);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putLong("station", stationId);
        tag.putString("name", stationName);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        stationId = tag.contains("station") ? tag.getLong("station") : -1;
        stationName = tag.getString("name");
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", stationName);
        tag.putString("lines", Board.encode(lines));
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    @Override
    public void onDataPacket(Connection connection, ClientboundBlockEntityDataPacket packet) {
        if (packet.getTag() != null) handleUpdateTag(packet.getTag());
    }

    @Override
    public void handleUpdateTag(CompoundTag tag) {
        stationName = tag.getString("name");
        lines = Board.decode(tag.getString("lines"));
    }
}
