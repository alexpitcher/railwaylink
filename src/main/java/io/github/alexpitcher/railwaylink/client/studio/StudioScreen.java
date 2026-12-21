package io.github.alexpitcher.railwaylink.client.studio;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.mtr.core.data.TransportMode;
import org.mtr.mod.client.CustomResourceLoader;
import org.mtr.mod.resource.VehicleResource;

/**
 * Rolling Stock Studio: a read-only showroom for installed stock. A formation stands on a model-railway diorama (a Ponder
 * scene) under a golden-hour sky; drag to orbit, right-drag to pan, scroll to zoom, browse train families and change the
 * number of cars. It never spawns, changes or saves anything, and Esc returns to the screen it was opened from.
 */
public final class StudioScreen extends Screen {
    private static final Logger LOG = LogManager.getLogger("RailwayLinkStudio");
    private static final int MAX_CARS = 12;
    private static final float HOME_YAW = 38, HOME_PITCH = -27;
    private static final long PAUSE_NANOS = 5_000_000_000L, ARRIVAL_NANOS = 900_000_000L;

    private static final int CREAM = 0xFFFFF3DF, MUTED = 0xFFD8C2C0, AMBER = 0xFFF4B860, DOCK = 0xE61E1730, DOCK_EDGE = 0x33FFF3DF;

    private record Control(int x, int y, int size, Runnable action) {
        boolean contains(double px, double py) {
            return Math.hypot(px - x - size / 2.0, py - y - size / 2.0) <= size / 2.0;
        }
    }

    private final Screen previous;
    private final List<StudioNames.Group<VehicleResource>> families = new ArrayList<>();
    private final StudioPaint paint = new StudioPaint();
    private final List<Control> controls = new ArrayList<>();
    private final Map<StudioPaint.Icon, Float> hover = new EnumMap<>(StudioPaint.Icon.class);

    private StudioStage stage;
    private int index, cars = 3;
    private float yaw = HOME_YAW, pitch = HOME_PITCH, zoom = 1, panX, panY;
    private float shownYaw = HOME_YAW, shownPitch = HOME_PITCH, shownZoom = 1;
    private int dragButton = -1;
    private boolean autoOrbit = true;
    private long lastNanos, pausedUntil, arrivedAt;
    private String renderError = "";

    public StudioScreen(Screen previous, TransportMode mode, List<String> currentCars) {
        super(Component.literal("Rolling Stock Studio"));
        this.previous = previous;
        List<VehicleResource> vehicles = new ArrayList<>();
        CustomResourceLoader.iterateVehicles(mode, vehicles::add);
        Map<String, StudioNames.Group<VehicleResource>> byName = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        String current = null;
        for (VehicleResource vehicle : vehicles) {
            StudioNames.Car car = StudioNames.parse(vehicle.getName().getString());
            byName.computeIfAbsent(car.family(), f -> new StudioNames.Group<>(f, car.title(), car.variant(), new EnumMap<>(StudioNames.Role.class)))
                    .cars().putIfAbsent(car.role(), vehicle);
            if (!currentCars.isEmpty() && vehicle.getId().equals(currentCars.get(0))) current = car.family();
        }
        families.addAll(StudioNames.shareTrailers(new ArrayList<>(byName.values())));
        if (current != null) {
            cars = Math.min(MAX_CARS, currentCars.size());
            for (int i = 0; i < families.size(); i++) if (families.get(i).family().equals(current)) index = i;
        }
    }

    @Override
    protected void init() {
        if (stage == null) rebuild(true);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(previous);
    }

    @Override
    public void removed() {
        paint.close();
        stage = null;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0 : Math.min(0.1F, (now - lastNanos) / 1e9F);
        lastNanos = now;
        if (autoOrbit && dragButton < 0 && now > pausedUntil) yaw += dt * 4;
        float follow = 1 - (float) Math.exp(-dt * 14);
        shownYaw += (yaw - shownYaw) * follow;
        shownPitch += (pitch - shownPitch) * follow;
        shownZoom += (zoom - shownZoom) * follow;
        float arrival = Math.min(1, (now - arrivedAt) / (float) ARRIVAL_NANOS);
        float eased = 1 - (float) Math.pow(1 - arrival, 4);

        var window = Minecraft.getInstance().getWindow();
        float unit = 1F / (float) window.getGuiScale();
        int w = window.getWidth(), h = window.getHeight();
        float u = Math.max(0.72F, h / 1080F);

        g.pose().pushPose();
        g.pose().scale(unit, unit, 1);
        drawSky(g, w, h);
        g.pose().popPose();
        g.flush();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);

        if (stage != null && renderError.isEmpty()) drawStage(g, eased, partialTick);

        g.pose().pushPose();
        g.pose().scale(unit, unit, 1);
        drawTitle(g, w, u, eased);
        drawDock(g, w, h, u, mouseX / unit, mouseY / unit, dt);
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double scale = Minecraft.getInstance().getWindow().getGuiScale();
        if (button == 0) {
            for (Control control : controls) {
                if (control.contains(mouseX * scale, mouseY * scale)) {
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
                    control.action().run();
                    return true;
                }
            }
        }
        if (button > 1) return false;
        dragButton = button;
        touch();
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragButton = -1;
        touch();
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragButton == 0) {
            yaw += (float) dragX * 0.45F;
            pitch = Math.max(-62, Math.min(-6, pitch - (float) dragY * 0.25F));
        } else if (dragButton == 1) {
            panX += (float) dragX;
            panY += (float) dragY;
        }
        touch();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        zoom = (float) Math.max(0.5, Math.min(8, zoom * Math.pow(1.12, delta)));
        touch();
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        switch (key) {
            case GLFW.GLFW_KEY_LEFT -> step(-1);
            case GLFW.GLFW_KEY_RIGHT -> step(1);
            case GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT -> setCars(cars - 1);
            case GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> setCars(cars + 1);
            case GLFW.GLFW_KEY_SPACE -> toggleOrbit();
            case GLFW.GLFW_KEY_R -> resetView();
            default -> {
                return super.keyPressed(key, scan, modifiers);
            }
        }
        return true;
    }

    /** Harness hook: the train families in browsing order. */
    public List<String> familyNames() {
        List<String> names = new ArrayList<>();
        families.forEach(f -> names.add(f.family()));
        return names;
    }

    /** Harness hook: shows the first family whose name contains {@code text}. Returns false when none does. */
    public boolean selectMatching(String text) {
        for (int i = 0; i < families.size(); i++) {
            if (families.get(i).family().contains(text)) {
                index = i;
                rebuild(true);
                return true;
            }
        }
        return false;
    }

    /** Harness hook. */
    public void showCars(int count) {
        setCars(count);
    }

    /** Harness hook: holds the camera still and hides or shows the train, so a test can prove the train is what is drawn. */
    public void holdStill(boolean trainVisible) {
        autoOrbit = false;
        arrivedAt = 0;
        if (stage != null) stage.trainVisible(trainVisible);
    }

    /** Harness hook: the failure the preview reported, or an empty string. */
    public String renderError() {
        return renderError;
    }

    private void step(int delta) {
        if (families.isEmpty()) return;
        index = Math.floorMod(index + delta, families.size());
        rebuild(true);
    }

    private void setCars(int count) {
        int next = Math.max(1, Math.min(MAX_CARS, count));
        if (next == cars) return;
        cars = next;
        rebuild(false);
    }

    private void toggleOrbit() {
        autoOrbit = !autoOrbit;
        pausedUntil = 0;
    }

    private void resetView() {
        // Turn back the short way round, however far the orbit has wound.
        yaw = shownYaw + Math.floorMod((int) (HOME_YAW - shownYaw) + 180, 360) - 180;
        pitch = HOME_PITCH;
        zoom = 1;
        panX = panY = 0;
    }

    private void touch() {
        pausedUntil = System.nanoTime() + PAUSE_NANOS;
    }

    private void rebuild(boolean arriving) {
        if (families.isEmpty() || Minecraft.getInstance().level == null) return;
        Map<StudioNames.Role, VehicleResource> roles = families.get(index).cars();
        List<VehicleResource> formation = new ArrayList<>();
        for (int i = 0; i < cars; i++) formation.add(StudioNames.pick(roles, i, cars));
        try {
            stage = new StudioStage(Collections.unmodifiableList(formation));
            renderError = "";
        } catch (RuntimeException | LinkageError e) {
            stage = null;
            renderError = e.toString();
            LOG.error("Rolling Stock Studio could not build a stage for {}", families.get(index).family(), e);
        }
        if (arriving) arrivedAt = System.nanoTime();
    }

    private void drawStage(GuiGraphics g, float eased, float partialTick) {
        int blocks = stage.size();
        // Ponder draws 30 pixels per block; fit the whole diorama at this camera angle.
        float fit = Math.min(width * 0.98F / (30 * (blocks * 0.79F + 4)), height * 0.60F / (30 * (blocks * 0.30F + 8)));
        try {
            stage.render(g, width, height, width / 2F + panX, height * 0.53F + panY, fit * shownZoom, shownYaw, shownPitch,
                    (1 - eased) * blocks * 0.7F, partialTick);
        } catch (RuntimeException | LinkageError e) {
            renderError = e.toString();
            LOG.error("Rolling Stock Studio could not draw {}", families.get(index).family(), e);
        }
    }

    private void drawSky(GuiGraphics g, int w, int h) {
        int horizon = (int) (h * 0.58F);
        g.fillGradient(0, 0, w, horizon, 0xFF17132A, 0xFF6A4565);
        g.fillGradient(0, horizon, w, h, 0xFF6A4565, 0xFFE2A071);
        paint.glow(g, (int) (w * 0.70F), (int) (h * 0.60F), (int) (w * 0.45F), (int) (h * 0.42F), 0x99FFC27A);
        paint.glow(g, w / 2, (int) (h * 0.66F), (int) (w * 0.46F), (int) (h * 0.17F), 0x99150D20);
    }

    private void drawTitle(GuiGraphics g, int w, float u, float eased) {
        int margin = Math.round(48 * u);
        if (families.isEmpty()) {
            StudioPaint.text(g, font, StudioPaint.display("No stock installed"), margin, margin, 2F * u, CREAM);
            return;
        }
        var family = families.get(index);
        Component title = StudioPaint.display(family.title());
        float scale = Math.min(2.2F * u, (w - margin * 2 - 80 * u) / Math.max(1, font.width(title)));
        int alpha = Math.max(8, (int) (eased * 255)) << 24;
        float rise = (1 - eased) * 14 * u;
        StudioPaint.text(g, font, title, margin, margin + rise, scale, (CREAM & 0xFFFFFF) | alpha);
        String detail = (family.variant().isEmpty() ? "" : family.variant() + "   \u00b7   ") + cars + (cars == 1 ? " car" : " cars")
                + (stage == null ? "" : "   \u00b7   " + Math.round(stage.formationLength()) + " m");
        StudioPaint.text(g, font, StudioPaint.body(detail), margin + 2, margin + rise + 30 * scale, 2.6F * u, (MUTED & 0xFFFFFF) | alpha);
        if (!renderError.isEmpty()) {
            StudioPaint.text(g, font, StudioPaint.body("This train can't be shown: " + renderError), margin, margin + 120 * u, 1.6F * u, 0xFFFFB4A8);
        }
    }

    private void drawDock(GuiGraphics g, int w, int h, float u, double mouseX, double mouseY, float dt) {
        controls.clear();
        int button = Math.round(52 * u), pad = Math.round(8 * u), gap = Math.round(18 * u);
        int familyLabel = Math.round(150 * u), carLabel = Math.round(112 * u);
        int[] groups = {button * 2 + familyLabel + pad * 2, button * 2 + carLabel + pad * 2, button * 2 + pad * 3};
        int height = button + pad * 2, y = h - height - Math.round(32 * u);
        int x = (w - groups[0] - groups[1] - groups[2] - gap * 2) / 2;

        dockGroup(g, x, y, groups[0], height);
        control(g, x + pad, y + pad, button, StudioPaint.Icon.PREVIOUS, () -> step(-1), mouseX, mouseY, dt, false);
        dockLabel(g, x + pad + button + familyLabel / 2, y + height / 2, families.isEmpty() ? "No trains" : (index + 1) + " of " + families.size(), u);
        control(g, x + pad + button + familyLabel, y + pad, button, StudioPaint.Icon.NEXT, () -> step(1), mouseX, mouseY, dt, false);
        x += groups[0] + gap;

        dockGroup(g, x, y, groups[1], height);
        control(g, x + pad, y + pad, button, StudioPaint.Icon.MINUS, () -> setCars(cars - 1), mouseX, mouseY, dt, false);
        dockLabel(g, x + pad + button + carLabel / 2, y + height / 2, cars + (cars == 1 ? " car" : " cars"), u);
        control(g, x + pad + button + carLabel, y + pad, button, StudioPaint.Icon.PLUS, () -> setCars(cars + 1), mouseX, mouseY, dt, false);
        x += groups[1] + gap;

        dockGroup(g, x, y, groups[2], height);
        control(g, x + pad, y + pad, button, StudioPaint.Icon.ORBIT, this::toggleOrbit, mouseX, mouseY, dt, autoOrbit);
        control(g, x + pad * 2 + button, y + pad, button, StudioPaint.Icon.RESET, this::resetView, mouseX, mouseY, dt, false);

        int close = Math.round(52 * u), edge = Math.round(32 * u);
        paint.pill(g, w - close - edge, edge, close, close, close / 2, DOCK);
        control(g, w - close - edge, edge, close, StudioPaint.Icon.CLOSE, this::onClose, mouseX, mouseY, dt, false);
    }

    private void dockGroup(GuiGraphics g, int x, int y, int w, int h) {
        paint.pill(g, x - 1, y - 1, w + 2, h + 2, h / 2 + 1, DOCK_EDGE);
        paint.pill(g, x, y, w, h, h / 2, DOCK);
    }

    private void dockLabel(GuiGraphics g, int cx, int cy, String label, float u) {
        Component text = StudioPaint.body(label);
        float scale = 2.3F * u;
        StudioPaint.text(g, font, text, cx - font.width(text) * scale / 2, cy - 5 * scale, scale, CREAM);
    }

    private void control(GuiGraphics g, int x, int y, int size, StudioPaint.Icon icon, Runnable action, double mouseX, double mouseY, float dt, boolean on) {
        Control control = new Control(x, y, size, action);
        controls.add(control);
        float target = control.contains(mouseX, mouseY) ? 1 : 0;
        float amount = hover.getOrDefault(icon, 0F);
        amount += (target - amount) * (1 - (float) Math.exp(-dt * 18));
        hover.put(icon, amount);
        if (on) paint.pill(g, x, y, size, size, size / 2, AMBER);
        if (amount > 0.01F) paint.pill(g, x, y, size, size, size / 2, ((int) (amount * 60) << 24) | 0xFFF3DF);
        paint.icon(g, icon, x + size / 2, y + size / 2, size * 3 / 5, on ? 0xFF1E1730 : CREAM);
    }
}
