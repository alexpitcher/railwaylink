package io.github.alexpitcher.railwaylink.mixin;

import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.mtr.mod.resource.ModelPropertiesPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ModelPropertiesPart.class, remap = false)
public interface ModelPropertiesPartAccessor {
    @Accessor("partDetailsList")
    ObjectArrayList<?> railwaylink$parts();
}
