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
    private long stationId;
    private boolean bound;
    private String stationName = "";
    private List<String> lines = List.of();

    private static final java.util.Set<StationBoardBlockEntity> LOADED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Boards currently loaded in any world (server side use: the station announcer finds its stations through them). */
    public static java.util.List<StationBoardBlockEntity> loaded() { return java.util.List.copyOf(LOADED); }

    @Override public void onLoad() { super.onLoad(); LOADED.add(this); }

    @Override public void setRemoved() { super.setRemoved(); LOADED.remove(this); }

    public StationBoardBlockEntity(BlockPos pos, BlockState state) { super(Content.STATION_BOARD_ENTITY.get(), pos, state); }

    public long stationId() { return stationId; }
    public boolean bound() { return bound; }
    public String stationName() { return stationName; }
    public List<String> lines() { return lines; }

    public void bind(long id, String name) {
        stationId = id;
        bound = true;
        stationName = name == null ? "" : name;
        lines = List.of();
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    public void unbind() {
        bound = false;
        stationId = 0;
        stationName = "";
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
        if (!bound) return;
        String dim = MtrNetwork.dimensionId(level.dimension().location().toString());
        List<String> next = Board.lines(MtrNetwork.arrivals(dim, stationId, Board.LINES * 2), io.github.alexpitcher.railwaylink.mtr.Disruption.at(dim, stationId));
        if (next.equals(lines)) return;
        lines = next;
        level.sendBlockUpdated(pos, state, state, 2);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putBoolean("bound", bound);
        tag.putLong("station", stationId);
        tag.putString("name", stationName);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        bound = tag.getBoolean("bound");
        stationId = tag.getLong("station");
        stationName = tag.getString("name");
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", stationName);
        tag.putString("lines", Board.encode(lines));
        tag.putBoolean("bound", bound);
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
        bound = tag.getBoolean("bound");
    }
}
