package io.github.alexpitcher.railwaylink.client.studio;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.mtr.core.data.TransportMode;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mod.client.CustomResourceLoader;
import org.mtr.mod.resource.OptimizedModelWrapper;
import org.mtr.mod.resource.PartCondition;
import org.mtr.mod.resource.RailResource;
import org.mtr.mod.resource.VehicleResource;
import org.mtr.mod.resource.VehicleResourceCache;

/**
 * Read-only 3D viewer for installed MTR stock. Draws the vehicles with MTR's own optimized model renderer on MTR's default
 * 3D rail, with a camera that orbits, zooms and can show several cars. It never spawns, changes or saves anything, and Esc
 * returns to the screen it was opened from.
 */
public final class StudioScreen extends Screen {
    private static final Logger LOG = LogManager.getLogger("RailwayLinkStudio");
    private static final float FOV = (float) Math.toRadians(40);
    private static final int MAX_CARS = 12;
    private static final float MIN_DISTANCE = 3, MAX_DISTANCE = 600;
    private static final long PAUSE_NANOS = 4_000_000_000L;
    /** Car states that describe a parked car with its doors shut; on-route and door-open variants are left out. */
    private static final Set<PartCondition> PARKED = EnumSet.of(PartCondition.NORMAL, PartCondition.AT_DEPOT, PartCondition.DOORS_CLOSED);

    private final Screen previous;
    private final List<VehicleResource> vehicles = new ArrayList<>();
    private int index, cars = 1;
    private float yaw = 0.6F, pitch = 0.25F, distance = 20;
    private boolean dragging, autoOrbit = true;
    private long lastNanos, pausedUntil;
    private String renderError = "";
    private Button autoButton;

    public StudioScreen(Screen previous, TransportMode mode) {
        super(Component.literal("Rolling Stock Studio"));
        this.previous = previous;
        CustomResourceLoader.iterateVehicles(mode, vehicles::add);
        vehicles.sort(Comparator.comparing(v -> v.getName().getString()));
        frame();
    }

    @Override
    protected void init() {
        int y = height - 26;
        addButton("< Prev", 10, y, 56, () -> step(-1));
        addButton("Next >", 70, y, 56, () -> step(1));
        addButton("Cars -", 134, y, 56, () -> setCars(cars - 1));
        addButton("Cars +", 194, y, 56, () -> setCars(cars + 1));
        addButton("Reset view", 258, y, 80, this::resetView);
        autoButton = addButton(autoLabel(), 342, y, 90, this::toggleAuto);
        addButton("Done", width - 66, y, 56, this::onClose);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0 : Math.min(0.1F, (now - lastNanos) / 1e9F);
        lastNanos = now;
        if (autoOrbit && !dragging && now > pausedUntil) yaw += dt * 0.3F;
        g.fill(0, 0, width, height, 0xFF10151C);
        if (!vehicles.isEmpty() && renderError.isEmpty()) drawScene(g);
        super.render(g, mouseX, mouseY, partialTick);
        drawLabels(g);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button != 0) return false;
        dragging = true;
        touch();
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        touch();
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button != 0) return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        yaw -= (float) dragX * 0.01F;
        pitch = Math.max(-1.2F, Math.min(1.2F, pitch + (float) dragY * 0.01F));
        touch();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        distance = (float) Math.max(MIN_DISTANCE, Math.min(MAX_DISTANCE, distance * (1 - delta * 0.1)));
        touch();
        return true;
    }

    /** The world keeps running behind the viewer; Minecraft would otherwise pause and save the single-player server. */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(previous);
    }

    /** Harness hook: the vehicle names in the order the viewer lists them. */
    public List<String> vehicleNames() {
        List<String> names = new ArrayList<>();
        vehicles.forEach(v -> names.add(v.getName().getString()));
        return names;
    }

    /** Harness hook: shows the first vehicle whose name contains {@code text}. Returns false when none does. */
    public boolean selectMatching(String text) {
        for (int i = 0; i < vehicles.size(); i++) {
            if (vehicles.get(i).getName().getString().contains(text)) {
                index = i;
                frame();
                return true;
            }
        }
        return false;
    }

    /** Harness hook: the failure the 3D preview reported, or an empty string. */
    public String renderError() {
        return renderError;
    }

    /** Harness hook: shows a formation of {@code count} cars of the selected vehicle. */
    public void showCars(int count) {
        setCars(count);
    }

    private Button addButton(String label, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label), b -> action.run()).bounds(x, y, w, 20).build());
    }

    private void step(int delta) {
        if (vehicles.isEmpty()) return;
        index = Math.floorMod(index + delta, vehicles.size());
        frame();
    }

    private void setCars(int count) {
        cars = Math.max(1, Math.min(MAX_CARS, count));
        frame();
    }

    private void resetView() {
        yaw = 0.6F;
        pitch = 0.25F;
        frame();
    }

    private void toggleAuto() {
        autoOrbit = !autoOrbit;
        autoButton.setMessage(Component.literal(autoLabel()));
        touch();
    }

    private String autoLabel() {
        return autoOrbit ? "Auto-orbit: on" : "Auto-orbit: off";
    }

    private void touch() {
        pausedUntil = System.nanoTime() + PAUSE_NANOS;
    }

    /** Pulls the camera back far enough for the whole formation. */
    private void frame() {
        if (vehicles.isEmpty()) return;
        double span = cars * spacing(vehicles.get(index));
        distance = (float) StudioLayout.cameraDistance(span, FOV);
    }

    private static double spacing(VehicleResource vehicle) {
        return vehicle.getLength() + vehicle.getCouplingPadding1() + vehicle.getCouplingPadding2();
    }

    private void drawScene(GuiGraphics g) {
        VehicleResource vehicle = vehicles.get(index);
        RenderSystem.backupProjectionMatrix();
        try {
            Matrix4f projection = new Matrix4f().perspective(FOV, (float) width / Math.max(1, height), 0.1F, 4000F);
            RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            RenderSystem.enableDepthTest();
            GraphicsHolder.createInstanceSafe(g, holder -> {
                holder.push();
                holder.translate(0, 0, -distance);
                holder.rotateXRadians(pitch);
                holder.rotateYRadians(yaw);
                holder.scale(-1, -1, 1);
                drawRail(holder, vehicle);
                drawFormation(holder, vehicle);
                holder.pop();
            });
            CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER.render(false);
        } catch (RuntimeException | LinkageError e) {
            renderError = e.toString();
            LOG.error("Rolling Stock Studio could not draw {}", vehicle.getId(), e);
        } finally {
            RenderSystem.disableDepthTest();
            RenderSystem.restoreProjectionMatrix();
        }
    }

    private void drawRail(GraphicsHolder holder, VehicleResource vehicle) {
        double half = cars * spacing(vehicle) / 2 + 6;
        CustomResourceLoader.getRailById(CustomResourceLoader.DEFAULT_RAIL_3D_ID, rail -> {
            OptimizedModelWrapper model = rail.getOptimizedModel();
            if (model == null) return;
            double step = Math.max(rail.getRepeatInterval(), 0.5);
            for (double z = -half; z <= half; z += step) {
                holder.push();
                holder.translate(0, 0, z);
                CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER.queue(model, holder, GraphicsHolder.getDefaultLight());
                holder.pop();
            }
        });
    }

    private void drawFormation(GraphicsHolder holder, VehicleResource vehicle) {
        double gap = spacing(vehicle);
        for (int i = 0; i < cars; i++) {
            VehicleResourceCache cache = vehicle.getCachedVehicleResource(i, cars, false);
            if (cache == null) continue;
            holder.push();
            holder.translate(0, 0, StudioLayout.carZ(i, cars, gap));
            queueParts(cache.optimizedModelsDoorsClosed, holder);
            holder.push();
            holder.translate(0, 0, vehicle.getBogie1Position());
            queueParts(cache.optimizedModelsBogie1, holder);
            holder.pop();
            holder.push();
            holder.translate(0, 0, vehicle.getBogie2Position());
            queueParts(cache.optimizedModelsBogie2, holder);
            holder.pop();
            holder.pop();
        }
    }

    private static void queueParts(Map<PartCondition, OptimizedModelWrapper> models, GraphicsHolder holder) {
        if (models == null) return;
        int light = GraphicsHolder.getDefaultLight();
        models.forEach((condition, model) -> {
            if (model != null && PARKED.contains(condition)) CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER.queue(model, holder, light);
        });
    }

    private void drawLabels(GuiGraphics g) {
        g.drawString(font, title, 10, 10, 0xFFFFFF);
        if (vehicles.isEmpty()) {
            g.drawString(font, "No vehicles of this type are installed.", 10, 26, 0xFFB080);
            return;
        }
        VehicleResource vehicle = vehicles.get(index);
        g.drawString(font, vehicle.getName().getString() + "  (" + (index + 1) + " of " + vehicles.size() + ")", 10, 26, 0xFFFFFF);
        g.drawString(font, cars + " car(s), formation length " + String.format("%.1f", cars * spacing(vehicle)) + " blocks", 10, 38, 0xB0B8C4);
        if (!renderError.isEmpty()) g.drawString(font, "Preview unavailable: " + renderError, 10, 50, 0xFF6060);
    }
}
