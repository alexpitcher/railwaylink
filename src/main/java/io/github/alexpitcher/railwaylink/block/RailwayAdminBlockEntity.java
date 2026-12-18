package io.github.alexpitcher.railwaylink.block;

import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.map.MapData;
import io.github.alexpitcher.railwaylink.core.map.OperatorColours;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.mtr.MapFeed;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Transient public geometry for the deck map: depot boxes (coloured by the operator that owns them), stations and route
 * lines within {@link MapData#RADIUS} blocks. Never saved to disk, and it carries nothing that is not on a public map.
 */
public final class RailwayAdminBlockEntity extends BlockEntity {
    private int[] map = new int[0];

    public RailwayAdminBlockEntity(BlockPos pos, BlockState state) {
        super(Content.RAILWAY_ADMIN_ENTITY.get(), pos, state);
    }

    public int[] map() { return map; }

    static void tick(Level level, BlockPos pos, BlockState state, RailwayAdminBlockEntity table) {
        if ((level.getGameTime() + pos.hashCode()) % 40 != 0) return;
        table.refresh(level, pos, state);
    }

    /** Recompute the map data from the live network and push it to nearby clients if it changed. Public for the GameTest. */
    public void refresh(Level level, BlockPos pos, BlockState state) {
        String dim = MtrNetwork.dimensionId(level.dimension().location().toString());
        var geometry = MapFeed.get(dim, level.getGameTime());
        var operators = ServerState.operators();
        int[] next = MapData.encode(pos.getX(), pos.getZ(), geometry, id -> operators
                .ownerOf(new AssetRef(AssetRef.Kind.DEPOT, dim, id)).map(o -> OperatorColours.rgb(o.id())).orElse(OperatorColours.UNASSIGNED));
        if (Arrays.equals(next, map)) return;
        map = next;
        level.sendBlockUpdated(pos, state, state, 2);
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        tag.putIntArray("map", map);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    @Override
    public void onDataPacket(Connection connection, ClientboundBlockEntityDataPacket packet) {
        if (packet.getTag() != null) handleUpdateTag(packet.getTag());
    }

    @Override
    public void handleUpdateTag(CompoundTag tag) { map = tag.getIntArray("map"); }
}
