package io.github.alexpitcher.railwaylink.mixin;

import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import org.mtr.core.simulation.Simulator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** MTR does not expose its per-dimension simulators; remember each one the first time it ticks. */
@Mixin(value = Simulator.class, remap = false)
public abstract class SimulatorMixin {
    @Inject(method = "tick()V", at = @At("HEAD"), remap = false)
    private void railwaylink$capture(CallbackInfo ci) {
        MtrNetwork.capture((Simulator) (Object) this);
    }
}
