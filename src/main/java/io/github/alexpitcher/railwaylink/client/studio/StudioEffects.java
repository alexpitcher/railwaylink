package io.github.alexpitcher.railwaylink.client.studio;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.alexpitcher.railwaylink.RailwayLink;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL30;

/**
 * The Studio's own picture effects (shader packs only run on the world, never on a screen). Copies what the stage drew,
 * with its depth, and draws it back through {@code studio_fx}.
 */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
final class StudioEffects {
    /**
     * How the stage was drawn: blocks to depth-buffer units (orthographic only), screen pixels per block, and the line the
     * train stands on, in pixels from the bottom left.
     */
    record View(boolean perspective, float depthPerBlock, float pixelsPerBlock, float fromX, float fromY, float toX, float toY) {}

    private static ShaderInstance shader;

    private RenderTarget scene, glow;

    @SubscribeEvent
    static void register(RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), new ResourceLocation(RailwayLink.MOD_ID, "studio_fx"),
                    DefaultVertexFormat.POSITION_TEX), loaded -> shader = loaded);
        } catch (java.io.IOException | RuntimeException e) {
            // The Studio works without effects; a failure here must not stop the game loading.
            com.mojang.logging.LogUtils.getLogger().error("Rolling Stock Studio effects are unavailable", e);
        }
    }

    static boolean available() {
        return shader != null;
    }

    /** Call with the stage drawn over the sky in the main target and its depth still there. */
    void apply(View view, float night) {
        if (shader == null) return;
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        int w = main.width, h = main.height;
        if (scene == null || scene.width != w || scene.height != h) {
            close();
            scene = new TextureTarget(w, h, true, Minecraft.ON_OSX);
            // Depth can only be copied between matching formats, and other mods switch the main target to depth+stencil.
            if (main.isStencilEnabled()) scene.enableStencil();
            glow = new TextureTarget(Math.max(1, w / 4), Math.max(1, h / 4), false, Minecraft.ON_OSX);
            glow.setFilterMode(GL30.GL_LINEAR);
        }
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, scene.frameBufferId);
        GlStateManager._glBlitFrameBuffer(0, 0, w, h, 0, 0, w, h, GL30.GL_COLOR_BUFFER_BIT | GL30.GL_DEPTH_BUFFER_BIT, GL30.GL_NEAREST);

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableBlend();
        shader.safeGetUniform("Night").set(night);
        shader.safeGetUniform("Perspective").set(view.perspective() ? 1F : 0F);
        shader.safeGetUniform("DepthPerBlock").set(view.depthPerBlock());
        shader.safeGetUniform("PixelsPerBlock").set(view.pixelsPerBlock());
        shader.safeGetUniform("Axis").set(view.fromX(), view.fromY(), view.toX(), view.toY());
        shader.safeGetUniform("Texel").set(1F / w, 1F / h);

        glow.bindWrite(true);
        draw(0);
        main.bindWrite(true);
        draw(1);

        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    private void draw(int stage) {
        shader.safeGetUniform("Stage").set(stage);
        shader.setSampler("Scene", scene.getColorTextureId());
        shader.setSampler("Depth", scene.getDepthTextureId());
        // Stage 0 writes the glow target, so it must not be reading it.
        shader.setSampler("Glow", stage == 0 ? scene.getColorTextureId() : glow.getColorTextureId());
        RenderSystem.setShader(() -> shader);
        BufferBuilder quad = Tesselator.getInstance().getBuilder();
        quad.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        quad.vertex(-1, -1, 0).uv(0, 0).endVertex();
        quad.vertex(1, -1, 0).uv(1, 0).endVertex();
        quad.vertex(1, 1, 0).uv(1, 1).endVertex();
        quad.vertex(-1, 1, 0).uv(0, 1).endVertex();
        BufferUploader.drawWithShader(quad.end());
    }

    void close() {
        if (scene != null) scene.destroyBuffers();
        if (glow != null) glow.destroyBuffers();
        scene = glow = null;
    }
}
