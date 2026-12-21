package io.github.alexpitcher.railwaylink.block;

import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.ServerState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * A passenger departure board bound to one station ({@code /railwaylink board bind}). It holds no railway data of its own.
 * Its text comes from MTR's own arrival predictions ({@link StationBoardBlockEntity}).
 */
public final class StationBoardBlock extends BaseEntityBlock {
    private static final VoxelShape NS = net.minecraft.world.level.block.Block.box(0, 2, 6, 16, 14, 10), EW = net.minecraft.world.level.block.Block.box(6, 2, 0, 10, 14, 16);

    public StationBoardBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
        builder.add(HorizontalDirectionalBlock.FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) {
        Direction d = s.getValue(HorizontalDirectionalBlock.FACING);
        return d == Direction.NORTH || d == Direction.SOUTH ? NS : EW;
    }

    @Override
    @SuppressWarnings("deprecation")
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new StationBoardBlockEntity(pos, state); }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, Content.STATION_BOARD_ENTITY.get(), StationBoardBlockEntity::tick);
    }

    @Override
    @SuppressWarnings("deprecation")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!level.isClientSide && player instanceof net.minecraft.server.level.ServerPlayer sp && level.getBlockEntity(pos) instanceof StationBoardBlockEntity board) {
            // Unbound, or sneak with an empty hand: the setup screen.
            if (!board.bound() || (player.isShiftKeyDown() && player.getMainHandItem().isEmpty()))
                io.github.alexpitcher.railwaylink.network.BindNet.offer(sp, pos, io.github.alexpitcher.railwaylink.network.BindNet.Kind.BOARD);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
