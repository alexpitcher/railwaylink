package io.github.alexpitcher.railwaylink.mixin;

import org.mtr.mod.resource.OptimizedModelWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "org.mtr.mod.resource.ModelPropertiesPart$PartDetails", remap = false)
public interface PartDetailsAccessor {
    @Accessor("optimizedModelDoor")
    OptimizedModelWrapper railwaylink$doorModel();
}
