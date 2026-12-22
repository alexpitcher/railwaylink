package io.github.alexpitcher.railwaylink.mixin;

import java.util.Map;
import org.mtr.mod.render.DynamicVehicleModel;
import org.mtr.mod.resource.CachedResource;
import org.mtr.mod.resource.OptimizedModelWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * MTR drops a vehicle's uploaded models after a minute unused and builds new ones next time, but never closes the old
 * ones, so graphics memory only grows (#230). Close them as they are dropped. Client only.
 */
@Mixin(value = CachedResource.class, remap = false)
public abstract class CachedResourceMixin {
    @Shadow
    private Object data;

    @Inject(method = "lambda$tick$0", at = @At(value = "FIELD", target = "Lorg/mtr/mod/resource/CachedResource;data:Ljava/lang/Object;", opcode = org.objectweb.asm.Opcodes.PUTFIELD))
    private static void railwaylink$closeExpiredModels(long now, CachedResource<?> resource, CallbackInfo info) {
        Object expired = ((CachedResourceMixin) (Object) resource).data;
        // Both kinds are built for one cache entry and shared with no other: the whole-car maps, and a model's door parts.
        if (expired instanceof Map<?, ?> models) {
            models.values().forEach(CachedResourceMixin::railwaylink$close);
        } else if (expired instanceof DynamicVehicleModel model) {
            model.modelProperties.iterateParts(part -> {
                for (Object details : ((ModelPropertiesPartAccessor) (Object) part).railwaylink$parts()) {
                    railwaylink$close(((PartDetailsAccessor) details).railwaylink$doorModel());
                }
            });
        }
    }

    @Unique
    private static void railwaylink$close(Object model) {
        if (model instanceof OptimizedModelWrapper wrapper) {
            var optimized = ((OptimizedModelWrapperAccessor) (Object) wrapper).railwaylink$optimizedModel();
            if (optimized != null) optimized.close();
        }
    }
}
