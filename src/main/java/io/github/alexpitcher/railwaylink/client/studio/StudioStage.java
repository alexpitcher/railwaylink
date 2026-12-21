package io.github.alexpitcher.railwaylink.client.studio;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.createmod.catnip.render.DefaultSuperRenderTypeBuffer;
import net.createmod.catnip.render.SuperRenderTypeBuffer;
import net.createmod.ponder.api.element.PonderSceneElement;
import net.createmod.ponder.api.element.WorldSectionElement;
import net.createmod.ponder.api.level.PonderLevel;
import net.createmod.ponder.foundation.PonderScene;
import net.createmod.ponder.foundation.registration.PonderLocalization;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mod.client.CustomResourceLoader;
import org.mtr.mod.resource.OptimizedModelWrapper;
import org.mtr.mod.resource.PartCondition;
import org.mtr.mod.resource.VehicleResource;
import org.mtr.mod.resource.VehicleResourceCache;

/**
 * The display stage: a Ponder scene (its own block world, isometric camera and block rendering) holding a model-railway
 * diorama, plus one scene element that draws the real MTR cars and rail inside it with MTR's own renderer. Nothing here
 * touches the player's world.
 */
final class StudioStage {
    private static final Set<PartCondition> PARKED = EnumSet.of(PartCondition.NORMAL, PartCondition.AT_DEPOT, PartCondition.DOORS_CLOSED);
    private static final int END = 4;
    private static final Vector3f LIGHT_0 = new Vector3f(-0.2F, 1.0F, 0.7F).normalize();
    private static final Vector3f LIGHT_1 = new Vector3f(0.2F, 1.0F, -0.7F).normalize();
    private static final Vector3f TRAIN_KEY_LIGHT = new Vector3f(-0.35F, -0.8F, 0.55F).normalize();
    private static final Vector3f TRAIN_FILL_LIGHT = new Vector3f(0.55F, -0.25F, 0.8F).normalize();

    private final List<VehicleResource> formation;
    private final double length, siding;
    private final double sidingStart, trainStart;
    private final int size;
    private final PonderScene scene;
    private boolean trainVisible = true;
    private float slide;

    /** @param sidingLength the siding's usable length in blocks, or 0 when there is none to show. */
    StudioStage(List<VehicleResource> formation, double sidingLength) {
        this.formation = formation;
        double total = 0;
        for (VehicleResource car : formation) total += spacing(car);
        length = total;
        siding = sidingLength;
        // Room for the train, and for the end of the siding when it is close enough to matter.
        double room = Math.max(total, Math.min(sidingLength, total + 24));
        size = (int) Math.ceil(room) + END * 2;
        sidingStart = END;
        boolean fits = sidingLength <= 0 || total <= sidingLength;
        trainStart = fits ? (size - total) / 2 : sidingStart;
        PonderLevel level = new PonderLevel(BlockPos.ZERO, Minecraft.getInstance().level);
        build(level);
        level.createBackup();
        scene = new PonderScene(level, new PonderLocalization(), "railwaylink", new ResourceLocation("railwaylink", "studio"), List.of(), List.of());
        scene.begin();
        WorldSectionElement blocks = scene.getBaseWorldSection();
        blocks.set(scene.getSceneBuildingUtil().select().everywhere());
        blocks.setVisible(true);
        blocks.setFade(1);
        scene.addElement(new Train());
    }

    double formationLength() {
        return length;
    }

    /** Blocks along the diorama, which the camera has to fit on screen. */
    int size() {
        return size;
    }

    void trainVisible(boolean visible) {
        trainVisible = visible;
    }

    /**
     * Draws the diorama centred on ({@code cx}, {@code cy}). {@code zoom} scales Ponder's 30 pixels per block; {@code slide}
     * moves the train along its rail, for the arrival animation.
     */
    void render(GuiGraphics g, int screenWidth, int screenHeight, float cx, float cy, float zoom, float yaw, float pitch, float slide, float partialTick) {
        this.slide = slide;
        SuperRenderTypeBuffer buffer = DefaultSuperRenderTypeBuffer.getInstance();
        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.backupProjectionMatrix();
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix()).translate(0, 0, 800);
        RenderSystem.setProjectionMatrix(projection, VertexSorting.ORTHOGRAPHIC_Z);
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, cy, -800);
        pose.scale(zoom, zoom, zoom);
        pose.translate(-screenWidth / 2F, -screenHeight / 2F, 0);
        RenderSystem.setupLevelDiffuseLighting(LIGHT_0, LIGHT_1, pose.last().pose());
        var transform = scene.getTransform();
        transform.xRotation.startWithValue(pitch);
        transform.yRotation.startWithValue(yaw);
        transform.updateScreenParams(screenWidth, screenHeight, 0);
        transform.apply(pose, partialTick);
        transform.updateSceneRVE(partialTick);
        scene.renderScene(buffer, g, partialTick);
        buffer.draw();
        pose.popPose();
        RenderSystem.restoreProjectionMatrix();
        // Leave no diorama depth behind, or the dock and titles would be hidden behind the train.
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    static double spacing(VehicleResource vehicle) {
        return vehicle.getLength() + vehicle.getCouplingPadding1() + vehicle.getCouplingPadding2();
    }

    /** Ballast and rail bed along X, a lamp-lit platform behind, lineside planting in front. Centred on z = size / 2. */
    private void build(PonderLevel level) {
        int mid = size / 2;
        for (int x = 0; x < size; x++) {
            for (int dz = -4; dz <= 4; dz++) {
                BlockState ground = Math.abs(dz) <= 1 ? (noise(x, dz) % 6 == 0 ? Blocks.ANDESITE : Blocks.GRAVEL).defaultBlockState()
                        : dz < -1 ? Blocks.POLISHED_ANDESITE.defaultBlockState()
                        : Blocks.MOSS_BLOCK.defaultBlockState();
                // Track past the end of the siding is painted red: that part of the train has nowhere to stand.
                if (Math.abs(dz) <= 1 && pastSiding(x)) ground = Blocks.RED_CONCRETE.defaultBlockState();
                set(level, x, 0, mid + dz, ground);
                set(level, x, -1, mid + dz, (Math.abs(dz) == 4 || x == 0 || x == size - 1 ? Blocks.STRIPPED_DARK_OAK_WOOD : Blocks.DIRT).defaultBlockState());
            }
            set(level, x, 1, mid - 2, Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
            set(level, x, 1, mid - 3, Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
            if (x % 9 == 4) {
                set(level, x, 1, mid - 4, Blocks.DARK_OAK_FENCE.defaultBlockState());
                set(level, x, 2, mid - 4, Blocks.DARK_OAK_FENCE.defaultBlockState());
                set(level, x, 3, mid - 4, Blocks.DARK_OAK_FENCE.defaultBlockState());
                set(level, x, 4, mid - 4, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false));
            } else {
                set(level, x, 1, mid - 4, Blocks.DARK_OAK_SLAB.defaultBlockState());
            }
            // Lineside planting, scattered rather than marching: thicker at the outer edge, low by the rail.
            for (int dz = 2; dz <= 4; dz++) {
                int roll = noise(x, dz + 40) % 100;
                BlockState plant = roll < 7 && dz > 2 ? Blocks.AZALEA_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true)
                        : roll < 9 && dz > 2 ? Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true)
                        : roll < 22 ? Blocks.GRASS.defaultBlockState()
                        : roll < 28 ? Blocks.FERN.defaultBlockState()
                        : roll < 31 ? Blocks.OXEYE_DAISY.defaultBlockState()
                        : roll < 33 ? Blocks.AZURE_BLUET.defaultBlockState()
                        : null;
                if (plant != null) set(level, x, 1, mid + dz, plant);
            }
        }
        if (siding > 0) {
            sidingEnd(level, (int) sidingStart - 1, mid);
            int far = (int) Math.ceil(sidingStart + siding);
            if (far < size) sidingEnd(level, far, mid);
        }
    }

    private boolean pastSiding(int x) {
        return siding > 0 && length > siding && x >= sidingStart + siding;
    }

    /** A red post either side of the track where the siding stops. */
    private static void sidingEnd(PonderLevel level, int x, int mid) {
        for (int dz : new int[] {-2, 2}) {
            set(level, x, 1, mid + dz, Blocks.RED_CONCRETE.defaultBlockState());
            set(level, x, 2, mid + dz, Blocks.RED_CONCRETE.defaultBlockState());
        }
    }

    /** A fixed, well-mixed number per cell, so the planting looks natural and is the same every time. */
    private static int noise(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        return (h ^ (h >>> 16)) >>> 1;
    }

    private static void set(PonderLevel level, int x, int y, int z, BlockState state) {
        level.setBlock(new BlockPos(x, y, z), state, Block.UPDATE_CLIENTS);
    }

    private final class Train implements PonderSceneElement {
        private boolean visible = true;

        @Override
        public boolean isVisible() {
            return visible;
        }

        @Override
        public void setVisible(boolean value) {
            visible = value;
        }

        @Override
        public void renderFirst(PonderLevel world, MultiBufferSource buffer, GuiGraphics g, float partialTick) {}

        @Override
        public void renderLayer(PonderLevel world, MultiBufferSource buffer, RenderType type, GuiGraphics g, float partialTick) {}

        @Override
        public void renderLast(PonderLevel world, MultiBufferSource buffer, GuiGraphics g, float partialTick) {
            Minecraft minecraft = Minecraft.getInstance();
            minecraft.gameRenderer.lightTexture().turnOnLightLayer();
            // MTR's shader turns normals into screen space, where up is -y: light the train from above and in front there.
            RenderSystem.setShaderLights(TRAIN_KEY_LIGHT, TRAIN_FILL_LIGHT);
            float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
            RenderSystem.setShaderFogStart(Float.MAX_VALUE);
            RenderSystem.setShaderFogEnd(Float.MAX_VALUE);
            PoseStack pose = new PoseStack();
            pose.mulPoseMatrix(g.pose().last().pose());
            pose.last().normal().set(g.pose().last().normal());
            GraphicsHolder.createInstanceSafe(pose, buffer, holder -> {
                drawRail(holder);
                if (trainVisible) drawCars(holder);
            });
            CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER.render(false);
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
        }

        private void drawRail(GraphicsHolder holder) {
            CustomResourceLoader.getRailById(CustomResourceLoader.DEFAULT_RAIL_3D_ID, rail -> {
                OptimizedModelWrapper model = rail.getOptimizedModel();
                if (model == null) return;
                double step = Math.max(rail.getRepeatInterval(), 0.5);
                for (double x = step / 2; x < size; x += step) {
                    holder.push();
                    holder.translate(x, 1.02, size / 2 + 0.5);
                    holder.rotateYDegrees(90);
                    CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER.queue(model, holder, GraphicsHolder.getDefaultLight());
                    holder.pop();
                }
            });
        }

        private void drawCars(GraphicsHolder holder) {
            double x = trainStart + slide;
            for (int i = 0; i < formation.size(); i++) {
                VehicleResource car = formation.get(i);
                double span = spacing(car);
                // Force the load: MTR otherwise fills this cache one entry per tick and returns nothing until then.
                VehicleResourceCache cache = car.getCachedVehicleResource(i, formation.size(), true);
                if (cache != null) {
                    holder.push();
                    holder.translate(x + span / 2, 1.02, size / 2 + 0.5);
                    holder.rotateYDegrees(90);
                    holder.scale(-1, -1, 1);
                    queue(cache.optimizedModelsDoorsClosed, holder);
                    holder.push();
                    holder.translate(0, 0, car.getBogie1Position());
                    queue(cache.optimizedModelsBogie1, holder);
                    holder.pop();
                    holder.push();
                    holder.translate(0, 0, car.getBogie2Position());
                    queue(cache.optimizedModelsBogie2, holder);
                    holder.pop();
                    holder.pop();
                }
                x += span;
            }
        }

        private void queue(Map<PartCondition, OptimizedModelWrapper> models, GraphicsHolder holder) {
            if (models == null) return;
            models.forEach((condition, model) -> {
                if (model != null && PARKED.contains(condition)) CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER.queue(model, holder, GraphicsHolder.getDefaultLight());
            });
        }
    }
}
