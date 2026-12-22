package io.github.alexpitcher.railwaylink.mixin;

import io.github.alexpitcher.railwaylink.client.studio.StudioShaders;
import org.mtr.mapping.render.tool.GlStateTracker;
import org.mtr.mapping.render.tool.Utilities;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Client only. See {@link StudioShaders}. */
@Mixin(value = Utilities.class, remap = false)
public abstract class StudioShaderMixin {
    @Inject(method = "canUseCustomShader", at = @At("HEAD"), cancellable = true)
    private static void railwaylink$ownShaderInStudio(CallbackInfoReturnable<Boolean> info) {
        if (StudioShaders.drawing() && !GlStateTracker.isGl4ES()) info.setReturnValue(true);
    }
}
