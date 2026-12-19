package io.github.alexpitcher.railwaylink.block;

import io.github.alexpitcher.railwaylink.Content;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** A control-room workstation is bound to one operator; what it can show and do is that operator's, whoever stands at it. */
public final class WorkstationBlockEntity extends BlockEntity {
    private String operator;

    public WorkstationBlockEntity(BlockPos pos, BlockState state) { super(Content.WORKSTATION_ENTITY.get(), pos, state); }

    /** The operator this workstation is bound to, or null when unbound. */
    public String operator() { return operator; }

    public void bind(String operatorId) {
        this.operator = operatorId;
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (operator != null) tag.putString("operator", operator);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        operator = tag.contains("operator") ? tag.getString("operator") : null;
    }
}
