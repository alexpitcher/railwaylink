// Adapted from BorderLink io.github.alexpitcher.console.ConsoleSeat at 0ade85ad.
package io.github.alexpitcher.railwaylink.console;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkHooks;

/** Transient mount. Only the anchor is public, never the operator's subscription. */
public final class ConsoleSeat extends Entity {
    private static final EntityDataAccessor<BlockPos> ANCHOR = SynchedEntityData.defineId(ConsoleSeat.class, EntityDataSerializers.BLOCK_POS);

    public ConsoleSeat(EntityType<? extends ConsoleSeat> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
        setInvisible(true);
    }
    protected void defineSynchedData() { entityData.define(ANCHOR, BlockPos.ZERO); }
    public BlockPos anchor() { return entityData.get(ANCHOR); }
    public void anchor(BlockPos pos) { entityData.set(ANCHOR, pos.immutable()); }
    public double getPassengersRidingOffset() { return 0; }
    protected void readAdditionalSaveData(CompoundTag tag) {}
    protected void addAdditionalSaveData(CompoundTag tag) {}
    public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }

    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        if (!(getFirstPassenger() instanceof ServerPlayer player) || !player.isAlive() || !level().isLoaded(anchor())
                || !(level().getBlockEntity(anchor()) instanceof ConsoleProvider.Station desk) || !desk.owns(player)) {
            discard();
            return;
        }
        desk.update(player);
    }
}
