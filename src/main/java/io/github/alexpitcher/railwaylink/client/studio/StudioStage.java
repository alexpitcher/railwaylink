package io.github.alexpitcher.railwaylink.client.studio;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;
import java.util.ArrayList;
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
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mod.client.CustomResourceLoader;
import org.mtr.mod.resource.OptimizedModelWrapper;
import org.mtr.mod.resource.PartCondition;
import org.mtr.mod.resource.VehicleResource;
import org.mtr.mod.resource.VehicleResourceCache;

/**
 * The display stage: a Ponder scene (its own block world, isometric camera and block rendering) holding a model-railway
 * diorama, plus one scene element that draws the real MTR cars and rail inside it with MTR's own renderer, and the
 * lineside lamps and planting, which roll past when the train is shown moving. Nothing here touches the player's world.
 */
final class StudioStage {
    private static final Set<PartCondition> PARKED = EnumSet.of(PartCondition.NORMAL, PartCondition.AT_DEPOT, PartCondition.DOORS_CLOSED);
    /** Parts a train shows out on the line: on many models this is where head and tail lamps live. */
    private static final Set<PartCondition> RUNNING = EnumSet.of(PartCondition.NORMAL, PartCondition.ON_ROUTE_FORWARDS, PartCondition.DOORS_CLOSED);
    private static final int END = 4, LAMP_SPACING = 9;
    private static final Vector3f LIGHT_0 = new Vector3f(-0.2F, 1.0F, 0.7F).normalize();
    private static final Vector3f LIGHT_1 = new Vector3f(0.2F, 1.0F, -0.7F).normalize();
    private static final Vector3f TRAIN_KEY_LIGHT = new Vector3f(-0.35F, -0.8F, 0.55F).normalize();
    private static final Vector3f TRAIN_FILL_LIGHT = new Vector3f(0.55F, -0.25F, 0.8F).normalize();

    /** A lineside block that rolls past: {@code x} along the track, {@code y} up, {@code z} across. */
    private record Scenery(double x, double y, int z, BlockState state, boolean lamp) {}

    private final List<VehicleResource> formation;
    private final List<Scenery> scenery = new ArrayList<>();
    private final List<float[]> lamps = new ArrayList<>();
    private float[] axis = {0, 0, 1, 0};
    private final double length, siding;
    private final double sidingStart, trainStart;
    private final int size;
    private final PonderScene scene;
    private boolean trainVisible = true, running;
    private float slide, night;
    private double travelled;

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
        plant();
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

    /** Where the lamps were on screen in the last frame, in gui units, for their night-time glow. */
    List<float[]> lamps() {
        return lamps;
    }

    /**
     * Draws the diorama centred on ({@code cx}, {@code cy}). {@code zoom} scales Ponder's 30 pixels per block; {@code slide}
     * moves the train along its rail for the arrival animation; {@code night} runs from 0 (day) to 1; {@code travelled} is
     * how far a moving train has gone, in blocks.
     */
    void render(GuiGraphics g, int screenWidth, int screenHeight, float cx, float cy, float zoom, float yaw, float pitch, float slide,
            float night, double travelled, boolean running, float partialTick, java.util.function.Consumer<StudioEffects.View> effects) {
        this.slide = slide;
        this.night = night;
        this.travelled = travelled;
        this.running = running;
        lamps.clear();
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
        moonlight();
        scene.renderScene(buffer, g, partialTick);
        buffer.draw();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        pose.popPose();
        RenderSystem.restoreProjectionMatrix();
        float guiScale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        // The diorama is 30 gui units to the block; the ortho projection turns that into depth-buffer units.
        effects.accept(new StudioEffects.View(false, 30 * zoom * Math.abs(projection.m22()) / 2, 30 * zoom * guiScale,
                axis[0] * guiScale, (screenHeight - axis[1]) * guiScale, axis[2] * guiScale, (screenHeight - axis[3]) * guiScale));
        // Leave no diorama depth behind, or the dock and titles would be hidden behind the train.
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /** Where a camera can stand inside the train: the stretch of floor along the track, and its height above the rail. */
    record Walkway(double from, double to, double floor) {}

    Walkway walkway() {
        double x = trainStart, from = Double.MAX_VALUE, to = -Double.MAX_VALUE, floor = 0;
        int boxes = 0;
        for (int i = 0; i < formation.size(); i++) {
            VehicleResource car = formation.get(i);
            double span = spacing(car);
            VehicleResourceCache cache = car.getCachedVehicleResource(i, formation.size(), true);
            if (cache != null) {
                for (var box : cache.floors) {
                    from = Math.min(from, x + span / 2 + box.getMinZMapped());
                    to = Math.max(to, x + span / 2 + box.getMaxZMapped());
                    floor += box.getMaxYMapped();
                    boxes++;
                }
            }
            x += span;
        }
        // A car that declares no floor still gets a viewpoint, at the usual floor height.
        return boxes == 0 ? new Walkway(trainStart + 1, trainStart + length - 1, 1) : new Walkway(from + 0.4, Math.max(from + 0.4, to - 0.4), floor / boxes);
    }

    /**
     * The view from inside: a perspective camera at standing height {@code along} the walkway, looking {@code yaw} degrees
     * from straight ahead. The cars, rail and passing lineside are drawn around it.
     */
    void renderInside(GuiGraphics g, float aspect, double along, float yaw, float pitch, float night, double travelled, boolean running,
            java.util.function.Consumer<StudioEffects.View> effects) {
        this.night = night;
        this.travelled = travelled;
        this.running = running;
        slide = 0;
        Minecraft minecraft = Minecraft.getInstance();
        g.flush();
        double eye = 1.02 + walkway().floor() + 1.62;
        RenderSystem.backupProjectionMatrix();
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f().perspective((float) Math.toRadians(70), aspect, 0.05F, 600F), VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.enableDepthTest();
        PoseStack camera = new PoseStack();
        camera.mulPose(Axis.XP.rotationDegrees(pitch));
        // At rest the camera looks towards the front of the train, which is -x.
        camera.mulPose(Axis.YP.rotationDegrees(yaw - 90));
        Vector3f up = camera.last().normal().transform(new Vector3f(0.2F, 1, 0.3F).normalize());
        Vector3f side = camera.last().normal().transform(new Vector3f(-0.6F, 0.5F, -0.4F).normalize());
        camera.translate(-along, -eye, -(size / 2 + 0.5));
        MultiBufferSource.BufferSource buffer = minecraft.renderBuffers().bufferSource();
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(Float.MAX_VALUE);
        RenderSystem.setShaderFogEnd(Float.MAX_VALUE);
        try {
            moonlight();
            drawLineside(camera, buffer);
            buffer.endBatch();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setShaderLights(up, side);
            Train train = new Train();
            PoseStack pose = new PoseStack();
            pose.mulPoseMatrix(camera.last().pose());
            pose.last().normal().set(camera.last().normal());
            GraphicsHolder.createInstanceSafe(pose, buffer, holder -> {
                train.drawRail(holder);
                if (trainVisible) train.drawCars(holder);
            });
            StudioShaders.withOwnShader(() -> CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER.render(false));
            buffer.endBatch();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            effects.accept(new StudioEffects.View(true, 1, 1, 0, 0, 1, 0));
        } finally {
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
            RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
        }
    }

    /** What is seen through the windows: ballast, platform, lawn, lamps and planting. */
    private void drawLineside(PoseStack pose, MultiBufferSource buffer) {
        var blocks = Minecraft.getInstance().getBlockRenderer();
        int mid = size / 2;
        for (int x = -12; x < size + 12; x++) {
            for (int dz = -4; dz <= 4; dz++) {
                BlockState ground = Math.abs(dz) <= 1 ? Blocks.GRAVEL.defaultBlockState()
                        : dz < -1 ? Blocks.POLISHED_ANDESITE.defaultBlockState() : Blocks.MOSS_BLOCK.defaultBlockState();
                pose.pushPose();
                pose.translate(x, dz == -2 || dz == -3 ? 0.5 : 0, mid + dz);
                blocks.renderSingleBlock(ground, pose, buffer, GraphicsHolder.getDefaultLight(), OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
                pose.popPose();
            }
        }
        for (Scenery item : scenery) {
            pose.pushPose();
            pose.translate((item.x() + travelled) % size, item.y(), item.z());
            blocks.renderSingleBlock(item.state(), pose, buffer, GraphicsHolder.getDefaultLight(), OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
            pose.popPose();
        }
    }

    static double spacing(VehicleResource vehicle) {
        return vehicle.getLength() + vehicle.getCouplingPadding1() + vehicle.getCouplingPadding2();
    }

    /** The blue dimness of night over the diorama's blocks. */
    private void moonlight() {
        RenderSystem.setShaderColor(1 - 0.66F * night, 1 - 0.60F * night, 1 - 0.40F * night, 1);
    }

    /** The ground that stays put: ballast and rail bed along X, the platform behind, lawn in front. Centred on z = size / 2. */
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
            set(level, x, 1, mid - 4, Blocks.DARK_OAK_SLAB.defaultBlockState());
        }
        if (siding > 0) {
            sidingEnd(level, (int) sidingStart - 1, mid);
            int far = (int) Math.ceil(sidingStart + siding);
            if (far < size) sidingEnd(level, far, mid);
        }
    }

    /** Lamps and lineside planting, kept out of the block world so they can roll past. */
    private void plant() {
        int mid = size / 2;
        int count = Math.max(2, Math.round(size / (float) LAMP_SPACING));
        for (int i = 0; i < count; i++) {
            double x = (i + 0.5) * size / count - 0.5;
            for (int post = 0; post < 3; post++) scenery.add(new Scenery(x, 1.5 + post, mid - 4, Blocks.DARK_OAK_FENCE.defaultBlockState(), false));
            scenery.add(new Scenery(x, 4.5, mid - 4, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false), true));
        }
        for (int x = 0; x < size; x++) {
            // Scattered rather than marching: bushes only at the outer edge, low plants by the rail.
            for (int dz = 2; dz <= 4; dz++) {
                int roll = noise(x, dz + 40) % 100;
                BlockState plant = roll < 7 && dz > 2 ? Blocks.AZALEA_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true)
                        : roll < 9 && dz > 2 ? Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true)
                        : roll < 22 ? Blocks.GRASS.defaultBlockState()
                        : roll < 28 ? Blocks.FERN.defaultBlockState()
                        : roll < 31 ? Blocks.OXEYE_DAISY.defaultBlockState()
                        : roll < 33 ? Blocks.AZURE_BLUET.defaultBlockState()
                        : null;
                if (plant != null) scenery.add(new Scenery(x, 1, mid + dz, plant, false));
            }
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
            drawScenery(g, buffer);
            // MTR draws straight away with its own shader; its brightness comes from the light value, not the night tint.
            RenderSystem.setShaderColor(1, 1, 1, 1);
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
            StudioShaders.withOwnShader(() -> CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER.render(false));
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
            moonlight();
        }

        private void drawScenery(GuiGraphics g, MultiBufferSource buffer) {
            var blocks = Minecraft.getInstance().getBlockRenderer();
            PoseStack pose = g.pose();
            // Where the train's two ends are on screen, for the depth of field.
            Vector4f from = new Vector4f((float) trainStart, 2, size / 2 + 0.5F, 1).mul(pose.last().pose());
            Vector4f to = new Vector4f((float) (trainStart + length), 2, size / 2 + 0.5F, 1).mul(pose.last().pose());
            axis = new float[] {from.x, from.y, to.x, to.y};
            for (Scenery item : scenery) {
                // The train's front faces -x, so the lineside passes towards +x and comes round again.
                double x = (item.x() + travelled) % size;
                if (x > size - 1) continue;
                pose.pushPose();
                pose.translate(x, item.y(), item.z());
                blocks.renderSingleBlock(item.state(), pose, buffer, GraphicsHolder.getDefaultLight(), OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
                if (item.lamp()) {
                    Vector4f lamp = new Vector4f(0.5F, 0.3F, 0.5F, 1).mul(pose.last().pose());
                    lamps.add(new float[] {lamp.x, lamp.y});
                }
                pose.popPose();
            }
        }

        /** Full daylight by day; at night only a little, while a model's own lit parts stay bright. */
        private int light() {
            int block = Math.round(15 - 9 * night), sky = Math.round(15 * (1 - night));
            return block << 4 | sky << 20;
        }

        private void drawRail(GraphicsHolder holder) {
            CustomResourceLoader.getRailById(CustomResourceLoader.DEFAULT_RAIL_3D_ID, rail -> {
                OptimizedModelWrapper model = rail.getOptimizedModel();
                if (model == null) return;
                double step = Math.max(rail.getRepeatInterval(), 0.5);
                for (double x = step / 2 + travelled % step - (travelled > 0 ? step : 0); x < size; x += step) {
                    holder.push();
                    holder.translate(x, 1.02, size / 2 + 0.5);
                    holder.rotateYDegrees(90);
                    CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER.queue(model, holder, light());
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
            Set<PartCondition> shown = running ? RUNNING : PARKED;
            int light = light();
            models.forEach((condition, model) -> {
                if (model != null && shown.contains(condition)) CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER.queue(model, holder, light);
            });
        }
    }
}
