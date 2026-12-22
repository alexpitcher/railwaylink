package io.github.alexpitcher.railwaylink.mixin;

import org.mtr.mapping.render.model.Mesh;
import org.mtr.mapping.render.object.IndexBuffer;
import org.mtr.mapping.render.object.VertexArray;
import org.mtr.mapping.render.object.VertexBuffer;
import org.mtr.mapping.render.vertex.VertexAttributeMapping;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * MTR's {@code VertexArray.close} frees the array object but not the vertex and index buffers behind it, which is where
 * the memory is, and keeps no reference to the vertex buffer at all. Keep one and free both. Client only.
 */
@Mixin(value = VertexArray.class, remap = false)
public abstract class VertexArrayMixin {
    @Shadow
    @Final
    public IndexBuffer indexBuffer;

    @Unique
    private VertexBuffer railwaylink$vertexBuffer;

    @Inject(method = "<init>(Lorg/mtr/mapping/render/model/Mesh;Lorg/mtr/mapping/render/vertex/VertexAttributeMapping;)V", at = @At("RETURN"))
    private void railwaylink$keepVertexBuffer(Mesh mesh, VertexAttributeMapping mapping, CallbackInfo info) {
        railwaylink$vertexBuffer = mesh.vertexBuffer;
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void railwaylink$closeBuffers(CallbackInfo info) {
        // Null for MTR's copies that share another array's buffers; those are not ours to free.
        if (railwaylink$vertexBuffer == null) return;
        railwaylink$vertexBuffer.close();
        indexBuffer.close();
        railwaylink$vertexBuffer = null;
    }
}
