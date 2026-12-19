// Adapted from BorderLink block.ConsoleBlock at 0ade85ad.
package io.github.alexpitcher.railwaylink.block;

import io.github.alexpitcher.railwaylink.console.ConsoleLayout;
import io.github.alexpitcher.railwaylink.console.ConsoleLayout.Part;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class ConsoleBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);

    public ConsoleBlock(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(PART, Part.DC));
    }
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, PART); }
    public BlockState rotate(BlockState state, Rotation r) { return state.setValue(FACING, r.rotate(state.getValue(FACING))); }
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(PART) == Part.DC ? new ConsoleDesk(pos, state) : null;
    }
    public static ConsoleLayout layout(BlockPos pos, BlockState state) {
        Direction f = state.getValue(FACING);
        return new ConsoleLayout(state.getValue(PART).offset(pos, f, -1), f);
    }
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(PART)) {
            case CH -> box(1, 0, 7, 15, 8, 16);
            case ML, MC, MR -> box(0, 0, 0, 16, 9, 16);
            default -> box(0, 0, 0, 16, 12.4, 16);
        };
    }
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        var layout = new ConsoleLayout(ctx.getClickedPos(), ctx.getHorizontalDirection());
        Level level = ctx.getLevel();
        for (Part part : Part.values()) {
            BlockPos pos = layout.at(part);
            if (!level.isLoaded(pos) || !level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.getBlockState(pos).canBeReplaced(ctx)
                    || !level.isUnobstructed(defaultBlockState().setValue(PART, part), pos, CollisionContext.empty())) return null;
        }
        return defaultBlockState().setValue(FACING, layout.facing());
    }
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity owner, ItemStack stack) {
        if (level.isClientSide || state.getValue(PART) != Part.DC) return;
        ConsoleLayout layout = layout(pos, state);
        for (Part p : Part.values()) {
            if (p == Part.DC) continue;
            BlockPos at = layout.at(p);
            if (!level.getBlockState(at).canBeReplaced() || !level.setBlock(at, state.setValue(PART, p), 3)) {
                level.removeBlock(pos, false);
                return;
            }
        }
        if (owner instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof ConsoleDesk desk) desk.configure(player);
    }
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        BlockPos anchor = layout(pos, state).anchor();
        if (player instanceof ServerPlayer sp && level.isLoaded(anchor) && level.getBlockEntity(anchor) instanceof ConsoleDesk desk) {
            if (player.isShiftKeyDown() && player.getMainHandItem().isEmpty() || desk.scope().isEmpty())
                io.github.alexpitcher.railwaylink.console.ConsoleSettings.open(sp, desk);
            else desk.sit(sp);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!level.isClientSide && !next.is(this)) {
            var layout = layout(pos, state);
            if (state.getValue(PART) != Part.DC) {
                if (level.isLoaded(layout.anchor()) && level.getBlockState(layout.anchor()) == state.setValue(PART, Part.DC))
                    level.removeBlock(layout.anchor(), false);
            } else {
                if (level.getBlockEntity(pos) instanceof ConsoleDesk desk) desk.release();
                for (Part p : Part.values()) {
                    BlockPos at = layout.at(p);
                    if (p != Part.DC && level.isLoaded(at) && level.getBlockState(at) == state.setValue(PART, p)) level.removeBlock(at, false);
                }
            }
        }
        super.onRemove(state, level, pos, next, moved);
    }
}
