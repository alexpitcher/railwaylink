package io.github.alexpitcher.railwaylink.mixin;

import io.github.alexpitcher.railwaylink.mtr.DeployGuard;
import org.mtr.core.operation.DepotOperationByIds;
import org.mtr.core.simulation.Simulator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * MTR's instant deploy puts vehicles on the line as if they were already running, without the scheduled-start check, so it needs its own
 * track-access gate. Every route into it (the dashboard, commands, scheduled deploys and MTR's own packet) ends here. Only whole
 * calls are cancelled or re-issued for the permitted depots; no vehicle is ever moved by this mod.
 */
@Mixin(value = DepotOperationByIds.class, remap = false)
public abstract class InstantDeployMixin {
    @Inject(method = "instantDeploy", at = @At("HEAD"), cancellable = true, remap = false)
    private void railwaylink$gate(Simulator simulator, CallbackInfo ci) {
        if (DeployGuard.intercept((DepotOperationByIds) (Object) this, simulator)) ci.cancel();
    }
}
