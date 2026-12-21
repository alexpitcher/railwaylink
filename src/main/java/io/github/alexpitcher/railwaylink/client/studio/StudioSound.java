package io.github.alexpitcher.railwaylink.client.studio;

import net.minecraft.client.Minecraft;
import org.apache.logging.log4j.LogManager;
import org.mtr.mapping.holder.BlockPos;
import org.mtr.mod.resource.VehicleResource;
import org.mtr.mod.sound.VehicleSoundBase;

/**
 * The motor and rolling sound of the train on the stage, from the train's own MTR sound set, played where the player
 * stands. A train without sounds is simply silent; nothing is substituted.
 */
final class StudioSound {
    private VehicleSoundBase sound;
    private float lastSpeed;
    private boolean failed;

    /** @param speed blocks per second, 0 when the train is standing. */
    void play(VehicleResource car, float speed) {
        var player = Minecraft.getInstance().player;
        if (player == null || failed || speed <= 0.01F && lastSpeed <= 0.01F) {
            if (speed <= 0.01F) stop();
            return;
        }
        try {
            if (sound == null) sound = car.createVehicleSoundBase.get();
            // MTR measures speed in blocks per millisecond.
            float now = speed / 1000, change = (speed - lastSpeed) / 1000;
            float acceleration = change > 0 ? 0.000004F : change < 0 ? -0.000004F : 0;
            sound.playMotorSound(new BlockPos(player.blockPosition()), now, change, acceleration, true);
            lastSpeed = speed;
        } catch (RuntimeException | LinkageError e) {
            failed = true;
            LogManager.getLogger("RailwayLinkStudio").warn("Rolling Stock Studio: no motor sound for {}", car.getId(), e);
        }
    }

    void stop() {
        if (sound != null) sound.dispose();
        sound = null;
        lastSpeed = 0;
        failed = false;
    }
}
