package io.github.alexpitcher.railwaylink.client.studio;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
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
import org.mtr.core.data.Siding;
import org.mtr.core.data.VehicleCar;
import org.mtr.mod.client.CustomResourceLoader;
import org.mtr.mod.resource.VehicleResource;

/**
 * Rolling Stock Studio: a showroom for the installed stock of one siding. The train stands on a model-railway diorama (a
 * Ponder scene) under a golden-hour sky. Browsing changes only a draft; nothing is sent to the server until Save, which
 * goes through MTR's own siding update.
 */
public final class StudioScreen extends Screen {
    private static final Logger LOG = LogManager.getLogger("RailwayLinkStudio");
    private static final int MAX_CARS = 24, SEARCH_ROWS = 7;
    private static final float HOME_YAW = 38, HOME_PITCH = -27;
    private static final long PAUSE_NANOS = 5_000_000_000L, ARRIVAL_NANOS = 900_000_000L;

    private static final int CREAM = 0xFFFFF3DF, MUTED = 0xFFD8C2C0, AMBER = 0xFFF4B860, CORAL = 0xFFFF9D8A, INK = 0xFF1E1730,
            DOCK = 0xE61E1730, DOCK_EDGE = 0x33FFF3DF;

    /** Anything clickable: a round icon button, a text button or a search result. */
    private record Control(int x, int y, int w, int h, Runnable action) {
        boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private final Screen previous;
    private final Siding siding;
    private final Runnable listPicker;
    private final List<StudioNames.Group<VehicleResource>> families = new ArrayList<>();
    private final Map<String, VehicleResource> vehiclesById = new HashMap<>();
    private final Map<String, Integer> familyById = new HashMap<>();
    private final StudioPaint paint = new StudioPaint();
    private final List<Control> controls = new ArrayList<>();
    private final Map<String, Float> hover = new HashMap<>();

    private List<VehicleResource> draft = new ArrayList<>();
    private List<String> saved;
    private boolean changed, confirmingDiscard, missing;
    private StudioSave pending;
    private String notice = "";
    private int noticeColour = MUTED;

    private boolean searching;
    private String query = "";
    private final List<Integer> results = new ArrayList<>();
    private int highlighted, firstRow;

    private StudioStage stage;
    private final StudioSound sound = new StudioSound();
    private boolean night, moving, inside;
    private boolean effectsOn = true;
    private final StudioEffects effects = new StudioEffects();
    private float nightAmount, speed, lookYaw, lookPitch;
    private double travelled, along;
    private final StudioBrand brand = new StudioBrand();
    private int index, cars = 3;
    private float yaw = HOME_YAW, pitch = HOME_PITCH, zoom = 1, panX, panY;
    private float shownYaw = HOME_YAW, shownPitch = HOME_PITCH, shownZoom = 1;
    private int dragButton = -1;
    private boolean autoOrbit = true;
    private long lastNanos, pausedUntil, arrivedAt;
    private String renderError = "";

    /** @param listPicker opens MTR's own vehicle picker for this siding, for trains the Studio can't build car by car. */
    public StudioScreen(Screen previous, Siding siding, Runnable listPicker) {
        super(Component.literal("Rolling Stock Studio"));
        this.previous = previous;
        this.siding = siding;
        this.listPicker = listPicker;
        List<VehicleResource> vehicles = new ArrayList<>();
        CustomResourceLoader.iterateVehicles(siding.getTransportMode(), vehicles::add);
        Map<String, StudioNames.Group<VehicleResource>> byName = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (VehicleResource vehicle : vehicles) {
            StudioNames.Car car = StudioNames.parse(vehicle.getName().getString());
            byName.computeIfAbsent(car.family(), f -> new StudioNames.Group<>(f, car.title(), car.variant(), new EnumMap<>(StudioNames.Role.class)))
                    .cars().putIfAbsent(car.role(), vehicle);
            vehiclesById.put(vehicle.getId(), vehicle);
        }
        families.addAll(StudioNames.shareTrailers(new ArrayList<>(byName.values())));
        for (int i = 0; i < families.size(); i++) {
            for (VehicleResource vehicle : families.get(i).cars().values()) familyById.putIfAbsent(vehicle.getId(), i);
        }
        loadSaved();
    }

    /** Puts the siding's own train on the stage, car for car; an empty siding starts with a suggestion. */
    private void loadSaved() {
        saved = StudioSave.ids(siding.getVehicleCars());
        changed = false;
        List<VehicleResource> actual = new ArrayList<>();
        for (String id : saved) {
            VehicleResource vehicle = vehiclesById.get(id);
            if (vehicle != null) actual.add(vehicle);
        }
        if (!actual.isEmpty()) {
            draft = actual;
            cars = actual.size();
            index = familyById.getOrDefault(actual.get(0).getId(), 0);
        } else {
            // Nothing to show from the siding: suggest a train, no longer than the siding can take.
            cars = 3;
            draft = formation();
            while (cars > 1 && !fits()) {
                cars--;
                draft = formation();
            }
        }
        missing = actual.size() != saved.size();
    }

    @Override
    protected void init() {
        if (stage == null) rebuild(true);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Leaving with an unsaved train asks first. */
    @Override
    public void onClose() {
        if (pending != null) return;
        if (dirty()) {
            confirmingDiscard = true;
            searching = false;
            return;
        }
        Minecraft.getInstance().setScreen(previous);
    }

    @Override
    public void removed() {
        sound.stop();
        paint.close();
        effects.close();
        stage = null;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0 : Math.min(0.1F, (now - lastNanos) / 1e9F);
        lastNanos = now;
        pollSave();
        if (autoOrbit && dragButton < 0 && now > pausedUntil) yaw += dt * 4;
        float follow = 1 - (float) Math.exp(-dt * 14);
        shownYaw += (yaw - shownYaw) * follow;
        shownPitch += (pitch - shownPitch) * follow;
        shownZoom += (zoom - shownZoom) * follow;
        float arrival = Math.min(1, (now - arrivedAt) / (float) ARRIVAL_NANOS);
        float eased = 1 - (float) Math.pow(1 - arrival, 4);
        nightAmount += ((night ? 1 : 0) - nightAmount) * (1 - (float) Math.exp(-dt * 4));
        // The train eases up to speed and back down, so the sound has something to follow.
        speed += Math.max(-6 * dt, Math.min(4 * dt, (moving ? 14 : 0) - speed));
        travelled += speed * dt;
        if (!draft.isEmpty()) sound.play(draft.get(0), speed);

        var window = Minecraft.getInstance().getWindow();
        float unit = 1F / (float) window.getGuiScale();
        int w = window.getWidth(), h = window.getHeight();
        float u = Math.max(0.72F, h / 1080F);
        double px = mouseX / unit, py = mouseY / unit;

        g.pose().pushPose();
        g.pose().scale(unit, unit, 1);
        drawSky(g, w, h);
        g.pose().popPose();
        g.flush();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);

        if (stage != null && renderError.isEmpty() && inside) {
            drawInside(g, (float) w / h);
        } else if (stage != null && renderError.isEmpty()) {
            drawStage(g, eased, partialTick);
            if (nightAmount > 0.01F) {
                g.pose().pushPose();
                g.pose().scale(unit, unit, 1);
                for (float[] lamp : stage.lamps()) {
                    int reach = Math.round(46 * u * Math.min(2.5F, Math.max(0.6F, shownZoom)));
                    paint.glow(g, Math.round(lamp[0] / unit), Math.round(lamp[1] / unit), reach, reach, ((int) (150 * nightAmount) << 24) | 0xFFC873);
                }
                g.pose().popPose();
                g.flush();
            }
        }

        g.pose().pushPose();
        g.pose().scale(unit, unit, 1);
        controls.clear();
        drawTitle(g, w, u, eased);
        drawTopButtons(g, w, u, px, py, dt);
        if (confirmingDiscard) drawConfirm(g, w, h, u, px, py, dt);
        else {
            drawDock(g, w, h, u, px, py, dt);
            if (!inside) drawSaveBar(g, w, h, u, px, py, dt);
        }
        if (searching) drawSearch(g, w, h, u, px, py);
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double scale = Minecraft.getInstance().getWindow().getGuiScale();
        if (button == 0) {
            // Last drawn is on top, so look from the end.
            for (int i = controls.size() - 1; i >= 0; i--) {
                Control control = controls.get(i);
                if (control.contains(mouseX * scale, mouseY * scale)) {
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
                    control.action().run();
                    return true;
                }
            }
        }
        if (searching) {
            searching = false;
            return true;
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
        if (dragButton == 0 && inside) {
            lookYaw += (float) dragX * 0.5F;
            lookPitch = Math.max(-75, Math.min(75, lookPitch + (float) dragY * 0.4F));
        } else if (dragButton == 0) {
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
        if (searching) {
            firstRow = Math.max(0, Math.min(results.size() - SEARCH_ROWS, firstRow - (int) Math.signum(delta)));
            return true;
        }
        if (inside) {
            walk(delta);
            return true;
        }
        zoom = (float) Math.max(0.5, Math.min(8, zoom * Math.pow(1.12, delta)));
        touch();
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (searching) {
            switch (key) {
                case GLFW.GLFW_KEY_ESCAPE -> searching = false;
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> choose();
                case GLFW.GLFW_KEY_UP -> highlight(highlighted - 1);
                case GLFW.GLFW_KEY_DOWN -> highlight(highlighted + 1);
                case GLFW.GLFW_KEY_BACKSPACE -> {
                    if (!query.isEmpty()) search(query.substring(0, query.length() - 1));
                }
                default -> {}
            }
            return true;
        }
        if (confirmingDiscard) {
            if (key == GLFW.GLFW_KEY_ESCAPE) confirmingDiscard = false;
            return true;
        }
        if (key == GLFW.GLFW_KEY_F && hasControlDown()) {
            openSearch();
            return true;
        }
        if (inside && key == GLFW.GLFW_KEY_ESCAPE) {
            inside = false;
            return true;
        }
        switch (key) {
            case GLFW.GLFW_KEY_I -> toggleInside();
            // Ahead is towards where you are looking, along the train.
            case GLFW.GLFW_KEY_W, GLFW.GLFW_KEY_UP -> walk(1);
            case GLFW.GLFW_KEY_S, GLFW.GLFW_KEY_DOWN -> walk(-1);
            case GLFW.GLFW_KEY_LEFT -> step(-1);
            case GLFW.GLFW_KEY_RIGHT -> step(1);
            case GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT -> setCars(cars - 1);
            case GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> setCars(cars + 1);
            case GLFW.GLFW_KEY_SPACE -> toggleOrbit();
            case GLFW.GLFW_KEY_R -> resetView();
            case GLFW.GLFW_KEY_N -> night = !night;
            case GLFW.GLFW_KEY_M -> moving = !moving;
            case GLFW.GLFW_KEY_X -> effectsOn = !effectsOn;
            default -> {
                return super.keyPressed(key, scan, modifiers);
            }
        }
        return true;
    }

    @Override
    public boolean charTyped(char typed, int modifiers) {
        if (searching) {
            if (typed >= ' ' && query.length() < 40) search(query + typed);
            return true;
        }
        if (typed == '/' && !confirmingDiscard) {
            openSearch();
            return true;
        }
        return super.charTyped(typed, modifiers);
    }

    /** Harness hook: the train families in browsing order. */
    public List<String> familyNames() {
        return families.stream().map(StudioNames.Group::family).toList();
    }

    /** Harness hook: shows the first family whose name contains {@code text}. Returns false when none does. */
    public boolean selectMatching(String text) {
        for (int i = 0; i < families.size(); i++) {
            if (families.get(i).family().contains(text)) {
                select(i);
                return true;
            }
        }
        return false;
    }

    /** Harness hook: shows family number {@code i}. */
    public void selectIndex(int i) {
        select(i);
    }

    /** Harness hook: one tab-separated line about the train on the stage, for the all-stock sweep. */
    public String describe() {
        if (draft.isEmpty()) return "(no stock)";
        var family = families.get(index);
        return family.family() + "\t" + family.cars().keySet() + "\t" + draft.stream().map(VehicleResource::getId).toList()
                + "\t" + String.format(java.util.Locale.ROOT, "%.1f", length()) + "\t" + draft.get(0).getWidth();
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

    /** Harness hook: the line under the title that reports saving. */
    public String notice() {
        return notice;
    }

    /** Harness hook: true when the draft differs from the siding. */
    public boolean dirty() {
        return changed && !draft.stream().map(VehicleResource::getId).toList().equals(saved);
    }

    /** Harness hook: presses Save. */
    public void save() {
        if (pending != null || !dirty() || !fits()) return;
        pending = StudioSave.send(siding, draft);
        notice = pending == null ? "Not saved. MTR would drop some of these cars." : "Saving";
        noticeColour = pending == null ? CORAL : MUTED;
    }

    private void pollSave() {
        if (pending == null) return;
        switch (pending.poll()) {
            case SAVED -> {
                saved = draft.stream().map(VehicleResource::getId).toList();
                changed = false;
                pending = null;
                notice = "Saved";
                noticeColour = AMBER;
            }
            case REFUSED -> {
                pending = null;
                notice = "Not saved. The server didn't accept it; you may not own this depot.";
                noticeColour = CORAL;
            }
            default -> {}
        }
    }

    private void cancel() {
        loadSaved();
        notice = "";
        rebuild(true);
    }

    private double length() {
        return Siding.getTotalVehicleLength(StudioSave.cars(draft));
    }

    private int carLimit() {
        return Math.min(MAX_CARS, siding.getTransportMode().maxLength);
    }

    private boolean fits() {
        return length() <= siding.getRailLength() && draft.size() <= siding.getTransportMode().maxLength;
    }

    private List<VehicleResource> formation() {
        List<VehicleResource> formation = new ArrayList<>();
        if (families.isEmpty()) return formation;
        Map<StudioNames.Role, VehicleResource> roles = families.get(index).cars();
        for (int i = 0; i < cars; i++) formation.add(StudioNames.pick(roles, i, cars));
        return formation;
    }

    private void select(int family) {
        if (pending != null) return;
        index = family;
        cars = Math.max(1, Math.min(carLimit(), cars));
        edit(true);
    }

    private void step(int delta) {
        if (!families.isEmpty()) select(Math.floorMod(index + delta, families.size()));
    }

    private void setCars(int count) {
        int next = Math.max(1, Math.min(carLimit(), count));
        if (next == cars || pending != null) return;
        cars = next;
        edit(false);
    }

    private void edit(boolean arriving) {
        draft = formation();
        changed = true;
        notice = "";
        rebuild(arriving);
    }

    private void openSearch() {
        searching = true;
        search("");
    }

    private void search(String text) {
        query = text;
        results.clear();
        Map<Integer, Integer> rank = new HashMap<>();
        for (int i = 0; i < families.size(); i++) {
            int match = StudioNames.match(families.get(i).family(), query);
            if (match >= 0) {
                results.add(i);
                rank.put(i, match);
            }
        }
        results.sort(Comparator.comparingInt(rank::get));
        highlighted = firstRow = 0;
    }

    private void highlight(int row) {
        if (results.isEmpty()) return;
        highlighted = Math.floorMod(row, results.size());
        firstRow = Math.max(highlighted - SEARCH_ROWS + 1, Math.min(firstRow, highlighted));
    }

    private void choose() {
        if (highlighted < results.size()) select(results.get(highlighted));
        searching = false;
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
        if (draft.isEmpty() || Minecraft.getInstance().level == null) return;
        try {
            stage = new StudioStage(List.copyOf(draft), siding.getRailLength());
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
        float fit = Math.min(width * 0.98F / (30 * (blocks * 0.79F + 4)), height * 0.56F / (30 * (blocks * 0.30F + 8)));
        try {
            stage.render(g, width, height, width / 2F + panX, height * 0.52F + panY, fit * shownZoom, shownYaw, shownPitch,
                    (1 - eased) * blocks * 0.7F, nightAmount, travelled, speed > 0.5F, partialTick, this::applyEffects);
        } catch (RuntimeException | LinkageError e) {
            renderError = e.toString();
            LOG.error("Rolling Stock Studio could not draw {}", families.get(index).family(), e);
        }
    }

    private void drawSky(GuiGraphics g, int w, int h) {
        int horizon = (int) (h * 0.58F);
        int top = blend(0xFF3A6FB0, 0xFF050716, nightAmount), middle = blend(0xFF8FBDE3, 0xFF0E1838, nightAmount),
                bottom = blend(0xFFF2DFC0, 0xFF27365F, nightAmount);
        g.fillGradient(0, 0, w, horizon, top, middle);
        g.fillGradient(0, horizon, w, h, middle, bottom);
        float day = 1 - nightAmount;
        paint.glow(g, (int) (w * 0.70F), (int) (h * 0.60F), (int) (w * 0.45F), (int) (h * 0.42F), ((int) (0x80 * day) << 24) | 0xFFE9B8);
        if (nightAmount > 0.01F) {
            int star = Math.max(2, h / 360);
            for (int i = 0; i < 90; i++) {
                int x = Math.floorMod(i * 7919, w), y = Math.floorMod(i * 104729, (int) (h * 0.6F));
                int alpha = (int) (nightAmount * (60 + i * 37 % 170));
                paint.pill(g, x, y, star, star, star / 2, (alpha << 24) | 0xE8EEFF);
            }
            paint.glow(g, (int) (w * 0.82F), (int) (h * 0.24F), h / 8, h / 8, ((int) (0x70 * nightAmount) << 24) | 0xBFD0FF);
            int moon = h / 22;
            paint.pill(g, (int) (w * 0.82F) - moon / 2, (int) (h * 0.24F) - moon / 2, moon, moon, moon / 2, ((int) (255 * nightAmount) << 24) | 0xF3F0DF);
        }
        // Keeps the titles readable on the pale day sky.
        g.fillGradient(0, 0, w, h / 3, ((int) (0x70 * day) << 24) | 0x081226, 0x00081226);
        paint.glow(g, w / 2, (int) (h * 0.66F), (int) (w * 0.46F), (int) (h * 0.17F), 0x77120E24);
    }

    private static int blend(int from, int to, float amount) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int a = from >>> shift & 255, b = to >>> shift & 255;
            out |= Math.round(a + (b - a) * amount) << shift;
        }
        return out;
    }

    private void drawTitle(GuiGraphics g, int w, float u, float eased) {
        int margin = Math.round(48 * u);
        if (draft.isEmpty()) {
            StudioPaint.text(g, font, StudioPaint.display("No stock installed"), margin, margin, 2F * u, CREAM);
            return;
        }
        var family = families.get(index);
        var operator = StudioOperators.of(family.family()).orElse(null);
        if (inside) {
            drawInsideTitle(g, family.title(), operator, u);
            return;
        }
        int left = margin;
        if (operator != null) {
            int badge = Math.round(92 * u);
            drawBadge(g, operator, margin, margin, badge);
            left += badge + Math.round(22 * u);
        }
        Component title = StudioPaint.display(family.title());
        float scale = Math.min(2.2F * u, (w - left - margin - 290 * u) / Math.max(1, font.width(title)));
        int alpha = Math.max(8, (int) (eased * 255)) << 24;
        float rise = (1 - eased) * 14 * u;
        StudioPaint.text(g, font, title, left, margin + rise, scale, (CREAM & 0xFFFFFF) | alpha);

        double length = length(), room = siding.getRailLength();
        String detail = (operator == null ? "" : operator.name() + "   \u00b7   ") + (family.variant().isEmpty() ? "" : family.variant() + "   \u00b7   ")
                + draft.size() + (draft.size() == 1 ? " car" : " cars");
        float y = margin + rise + 30 * scale;
        StudioPaint.text(g, font, StudioPaint.body(detail), left + 2, y, 2.6F * u, (MUTED & 0xFFFFFF) | alpha);
        String fit = draft.size() > siding.getTransportMode().maxLength ? "Too many cars for this siding"
                : length <= room ? Math.round(length) + " m on a " + Math.round(room) + " m siding"
                : "Too long by " + (long) Math.ceil(length - room) + " m for this " + Math.round(room) + " m siding";
        StudioPaint.text(g, font, StudioPaint.body(fit), left + 2, y + 30 * u, 2.6F * u, ((fits() ? MUTED : CORAL) & 0xFFFFFF) | alpha);

        String status = !renderError.isEmpty() ? "This train can't be shown: " + renderError : !notice.isEmpty() ? notice : editing();
        int colour = !renderError.isEmpty() ? CORAL : !notice.isEmpty() ? noticeColour : AMBER;
        StudioPaint.text(g, font, StudioPaint.body(status), left + 2, y + 66 * u, 2.4F * u, colour);
        drawAbout(g, w, left + 2, y + 108 * u, u);
    }

    /** Inside, only the train's name stays, on a small plate, so nothing covers what is being judged. */
    private void drawInsideTitle(GuiGraphics g, String name, StudioOperators.Operator operator, float u) {
        int edge = Math.round(32 * u), height = Math.round(52 * u), pad = Math.round(22 * u);
        Component text = StudioPaint.body(operator == null ? name : name + "   \u00b7   " + operator.name());
        float scale = 2.4F * u;
        paint.pill(g, edge, edge, Math.round(font.width(text) * scale) + pad * 2, height, height / 2, DOCK);
        StudioPaint.text(g, font, text, edge + pad, edge + height / 2F - 4 * scale, scale, CREAM);
    }

    /** The operator's own logo when an installed sign pack has one; otherwise its initials on the train's colour. */
    private void drawBadge(GuiGraphics g, StudioOperators.Operator operator, int x, int y, int size) {
        StudioBrand.Logo logo = brand.logo(operator);
        if (logo != null) {
            paint.pill(g, x, y, size, size, size / 5, 0xFFF7F3EA);
            float fit = Math.min((size * 0.8F) / logo.width(), (size * 0.8F) / logo.height());
            int lw = Math.max(1, Math.round(logo.width() * fit)), lh = Math.max(1, Math.round(logo.height() * fit));
            RenderSystem.enableBlend();
            g.blit(logo.texture(), x + (size - lw) / 2, y + (size - lh) / 2, lw, lh, 0, 0, logo.width(), logo.height(), logo.width(), logo.height());
            return;
        }
        int colour = 0xFF000000 | draft.get(0).getColor();
        paint.pill(g, x - 2, y - 2, size + 4, size + 4, size / 5 + 2, 0x88FFF3DF);
        paint.pill(g, x, y, size, size, size / 5, colour);
        StringBuilder initials = new StringBuilder();
        for (String word : operator.name().split("[ -]+")) if (initials.length() < 4 && !word.isEmpty()) initials.append(Character.toUpperCase(word.charAt(0)));
        Component text = StudioPaint.display(initials.toString());
        float scale = Math.min(size * 0.72F / Math.max(1, font.width(text)), size / 40F);
        int luminance = ((colour >> 16 & 255) * 3 + (colour >> 8 & 255) * 6 + (colour & 255)) / 10;
        StudioPaint.text(g, font, text, x + (size - font.width(text) * scale) / 2, y + size / 2F - 13 * scale, scale, luminance > 150 ? INK : CREAM);
    }

    /** A few lines about the train, from the article MTR links for it. */
    private void drawAbout(GuiGraphics g, int w, float x, float y, float u) {
        String about = StudioBrand.about(draft.get(0));
        if (about.isEmpty() || !StudioNames.describesSameClass(families.get(index).title(), about)) return;
        float scale = 2.0F * u;
        var lines = font.split(StudioPaint.body(about), (int) (Math.min(w * 0.36F, 560 * u) / scale));
        for (int i = 0; i < Math.min(4, lines.size()); i++) {
            g.pose().pushPose();
            g.pose().translate(x, y + i * 12.5F * scale, 0);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, lines.get(i), 0, 0, CREAM, true);
            g.pose().popPose();
        }
    }

    private void drawInside(GuiGraphics g, float aspect) {
        try {
            var walkway = stage.walkway();
            along = Math.max(walkway.from(), Math.min(walkway.to(), along));
            stage.renderInside(g, aspect, along, lookYaw, lookPitch, nightAmount, travelled, speed > 0.5F, this::applyEffects);
        } catch (RuntimeException | LinkageError e) {
            renderError = e.toString();
            LOG.error("Rolling Stock Studio could not draw the inside of {}", families.get(index).family(), e);
        }
    }

    private void toggleInside() {
        if (stage == null) return;
        inside = !inside;
        if (inside) {
            // Start just inside the front, looking back down the train.
            along = stage.walkway().from() + 1;
            lookYaw = 180;
            lookPitch = 4;
        }
    }

    private void walk(double steps) {
        along -= Math.cos(Math.toRadians(lookYaw)) * steps * 1.2;
    }

    /** What is on the stage: the train the siding has now, or a change that has not been saved. */
    private String editing() {
        String depot = siding.area == null ? "" : ", " + siding.area.getName().split("\\|\\|")[0];
        String where = "siding " + siding.getName() + depot;
        if (dirty()) return "Editing " + where + ". Not saved yet.";
        String subject = where.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + where.substring(1);
        if (saved.isEmpty()) return subject + " has no train yet. This is a suggestion.";
        if (missing) return subject + " has cars that aren't installed here. This is not its train.";
        return "Current train on " + where;
    }

    private void drawTopButtons(GuiGraphics g, int w, float u, double mouseX, double mouseY, float dt) {
        if (inside) {
            int size = Math.round(52 * u), edge = Math.round(32 * u);
            paint.pill(g, w - size - edge, edge, size, size, size / 2, DOCK);
            round(g, "close", w - size - edge, edge, size, StudioPaint.Icon.CLOSE, this::onClose, mouseX, mouseY, dt, false);
            return;
        }
        int size = Math.round(52 * u), edge = Math.round(32 * u);
        paint.pill(g, w - size - edge, edge, size, size, size / 2, DOCK);
        round(g, "close", w - size - edge, edge, size, StudioPaint.Icon.CLOSE, this::onClose, mouseX, mouseY, dt, false);
        paint.pill(g, w - size * 2 - edge - Math.round(12 * u), edge, size, size, size / 2, DOCK);
        round(g, "search", w - size * 2 - edge - Math.round(12 * u), edge, size, StudioPaint.Icon.SEARCH, this::openSearch, mouseX, mouseY, dt, false);
        int listWidth = Math.round(96 * u);
        textButton(g, "list", "List", w - size * 2 - edge - Math.round(24 * u) - listWidth, edge, listWidth, size, DOCK, CREAM, () -> {
            // MTR's picker edits the siding itself, so it only opens with nothing unsaved here.
            if (dirty()) confirmingDiscard = true;
            else if (pending == null) listPicker.run();
        }, mouseX, mouseY, dt, u);
    }

    private void drawDock(GuiGraphics g, int w, int h, float u, double mouseX, double mouseY, float dt) {
        int button = Math.round(52 * u), pad = Math.round(8 * u), gap = Math.round(18 * u);
        int familyLabel = Math.round(150 * u), carLabel = Math.round(112 * u);
        int[] groups = {button * 2 + familyLabel + pad * 2, inside ? -gap : button * 2 + carLabel + pad * 2,
                inside ? button * 4 + pad * 5 : button * 6 + pad * 7};
        int height = button + pad * 2, y = h - height - Math.round(32 * u);
        int x = (w - groups[0] - groups[1] - groups[2] - gap * 2) / 2;

        dockGroup(g, x, y, groups[0], height);
        round(g, "previous", x + pad, y + pad, button, StudioPaint.Icon.PREVIOUS, () -> step(-1), mouseX, mouseY, dt, false);
        centred(g, families.isEmpty() ? "No trains" : (index + 1) + " of " + families.size(), x + pad + button + familyLabel / 2, y + height / 2, u, CREAM);
        // The counter is also a way into search.
        controls.add(new Control(x + pad + button, y, familyLabel, height, this::openSearch));
        round(g, "next", x + pad + button + familyLabel, y + pad, button, StudioPaint.Icon.NEXT, () -> step(1), mouseX, mouseY, dt, false);
        x += groups[0] + gap;

        if (inside) {
            dockGroup(g, x, y, groups[2], height);
            round(g, "night", x + pad, y + pad, button, night ? StudioPaint.Icon.SUN : StudioPaint.Icon.MOON, () -> night = !night, mouseX, mouseY, dt, false);
            round(g, "move", x + pad * 2 + button, y + pad, button, moving ? StudioPaint.Icon.STOP : StudioPaint.Icon.PLAY, () -> moving = !moving, mouseX, mouseY, dt, moving);
            round(g, "inside", x + pad * 3 + button * 2, y + pad, button, StudioPaint.Icon.OUTSIDE, this::toggleInside, mouseX, mouseY, dt, true);
            effectsButton(g, x + pad * 4 + button * 3, y + pad, button, mouseX, mouseY, dt);
            return;
        }

        dockGroup(g, x, y, groups[1], height);
        round(g, "minus", x + pad, y + pad, button, StudioPaint.Icon.MINUS, () -> setCars(cars - 1), mouseX, mouseY, dt, false);
        centred(g, draft.size() + (draft.size() == 1 ? " car" : " cars"), x + pad + button + carLabel / 2, y + height / 2, u, CREAM);
        round(g, "plus", x + pad + button + carLabel, y + pad, button, StudioPaint.Icon.PLUS, () -> setCars(cars + 1), mouseX, mouseY, dt, false);
        x += groups[1] + gap;

        dockGroup(g, x, y, groups[2], height);
        // Each toggle shows what pressing it gets you.
        round(g, "night", x + pad, y + pad, button, night ? StudioPaint.Icon.SUN : StudioPaint.Icon.MOON, () -> night = !night, mouseX, mouseY, dt, false);
        round(g, "move", x + pad * 2 + button, y + pad, button, moving ? StudioPaint.Icon.STOP : StudioPaint.Icon.PLAY, () -> moving = !moving, mouseX, mouseY, dt, moving);
        round(g, "orbit", x + pad * 3 + button * 2, y + pad, button, StudioPaint.Icon.ORBIT, this::toggleOrbit, mouseX, mouseY, dt, autoOrbit);
        round(g, "reset", x + pad * 4 + button * 3, y + pad, button, StudioPaint.Icon.RESET, this::resetView, mouseX, mouseY, dt, false);
        round(g, "inside", x + pad * 5 + button * 4, y + pad, button, StudioPaint.Icon.INSIDE, this::toggleInside, mouseX, mouseY, dt, false);
        effectsButton(g, x + pad * 6 + button * 5, y + pad, button, mouseX, mouseY, dt);
    }

    /** Lit while the picture effects are on; off shows the textures exactly as the pack made them. */
    private void effectsButton(GuiGraphics g, int x, int y, int size, double mouseX, double mouseY, float dt) {
        round(g, "effects", x, y, size, StudioPaint.Icon.EFFECTS, () -> effectsOn = !effectsOn, mouseX, mouseY, dt, effectsOn && StudioEffects.available());
    }

    private void applyEffects(StudioEffects.View view) {
        if (effectsOn) effects.apply(view, nightAmount);
    }

    private void drawSaveBar(GuiGraphics g, int w, int h, float u, double mouseX, double mouseY, float dt) {
        if (!dirty()) return;
        int bw = Math.round(150 * u), bh = Math.round(52 * u), gap = Math.round(12 * u);
        int y = h - bh - Math.round(120 * u), x = w / 2 - bw - gap / 2;
        textButton(g, "cancel", "Cancel", x, y, bw, bh, DOCK, CREAM, this::cancel, mouseX, mouseY, dt, u);
        boolean ready = pending == null && fits();
        textButton(g, "save", "Save", x + bw + gap, y, bw, bh, ready ? AMBER : 0x99463C50, ready ? INK : MUTED, this::save, mouseX, mouseY, dt, u);
    }

    private void drawConfirm(GuiGraphics g, int w, int h, float u, double mouseX, double mouseY, float dt) {
        int bw = Math.round(190 * u), bh = Math.round(52 * u), gap = Math.round(12 * u);
        int y = h - bh - Math.round(44 * u), x = w / 2 - bw - gap / 2;
        centred(g, "Discard your changes?", w / 2, y - Math.round(34 * u), u, CREAM);
        textButton(g, "discard", "Discard", x, y, bw, bh, DOCK, CORAL, () -> Minecraft.getInstance().setScreen(previous), mouseX, mouseY, dt, u);
        textButton(g, "keep", "Keep editing", x + bw + gap, y, bw, bh, AMBER, INK, () -> confirmingDiscard = false, mouseX, mouseY, dt, u);
    }

    private void drawSearch(GuiGraphics g, int w, int h, float u, double mouseX, double mouseY) {
        controls.clear();
        g.fill(0, 0, w, h, 0x99100B1C);
        int pw = Math.min(w - Math.round(64 * u), Math.round(720 * u)), row = Math.round(46 * u);
        int x = (w - pw) / 2, y = Math.round(h * 0.12F), ph = Math.round(76 * u) + row * SEARCH_ROWS + Math.round(14 * u);
        paint.pill(g, x, y, pw, ph, Math.round(26 * u), 0xF51E1730);
        // Clicks on the panel itself must not close it.
        controls.add(new Control(x, y, pw, ph, () -> {}));
        int pad = Math.round(26 * u);
        paint.icon(g, StudioPaint.Icon.SEARCH, x + pad + Math.round(12 * u), y + Math.round(38 * u), Math.round(34 * u), MUTED);
        String typed = query.isEmpty() ? "Search trains" : query + "_";
        StudioPaint.text(g, font, StudioPaint.body(typed), x + pad + 40 * u, y + 26 * u, 2.6F * u, query.isEmpty() ? MUTED : CREAM);
        g.fill(x + pad, y + Math.round(68 * u), x + pw - pad, y + Math.round(68 * u) + 1, DOCK_EDGE);
        int top = y + Math.round(76 * u);
        if (results.isEmpty()) centred(g, "No train matches \u201c" + query + "\u201d", w / 2, top + row, u, MUTED);
        for (int i = 0; i < SEARCH_ROWS && firstRow + i < results.size(); i++) {
            int at = firstRow + i, rowY = top + row * i;
            Control control = new Control(x + pad / 2, rowY, pw - pad, row, () -> {
                highlighted = at;
                choose();
            });
            controls.add(control);
            if (control.contains(mouseX, mouseY)) paint.pill(g, control.x(), rowY, control.w(), row, row / 2, 0x22FFF3DF);
            if (at == highlighted) paint.pill(g, control.x(), rowY, control.w(), row, row / 2, 0x40F4B860);
            String name = font.plainSubstrByWidth(families.get(results.get(at)).family(), (int) ((pw - pad * 2) / (2.3F * u)));
            StudioPaint.text(g, font, StudioPaint.body(name), x + pad, rowY + row / 2F - 11 * u, 2.3F * u, CREAM);
        }
    }

    private void dockGroup(GuiGraphics g, int x, int y, int w, int h) {
        paint.pill(g, x - 1, y - 1, w + 2, h + 2, h / 2 + 1, DOCK_EDGE);
        paint.pill(g, x, y, w, h, h / 2, DOCK);
    }

    private void centred(GuiGraphics g, String label, int cx, int cy, float u, int colour) {
        Component text = StudioPaint.body(label);
        float scale = 2.3F * u;
        StudioPaint.text(g, font, text, cx - font.width(text) * scale / 2, cy - 5 * scale, scale, colour);
    }

    private float hovered(String key, Control control, double mouseX, double mouseY, float dt) {
        float amount = hover.getOrDefault(key, 0F);
        amount += ((control.contains(mouseX, mouseY) ? 1 : 0) - amount) * (1 - (float) Math.exp(-dt * 18));
        hover.put(key, amount);
        return amount;
    }

    private void round(GuiGraphics g, String key, int x, int y, int size, StudioPaint.Icon icon, Runnable action, double mouseX, double mouseY,
            float dt, boolean on) {
        Control control = new Control(x, y, size, size, action);
        controls.add(control);
        float amount = hovered(key, control, mouseX, mouseY, dt);
        if (on) paint.pill(g, x, y, size, size, size / 2, AMBER);
        if (amount > 0.01F) paint.pill(g, x, y, size, size, size / 2, ((int) (amount * 60) << 24) | 0xFFF3DF);
        paint.icon(g, icon, x + size / 2, y + size / 2, size * 3 / 5, on ? INK : CREAM);
    }

    private void textButton(GuiGraphics g, String key, String label, int x, int y, int w, int h, int fill, int ink, Runnable action,
            double mouseX, double mouseY, float dt, float u) {
        Control control = new Control(x, y, w, h, action);
        controls.add(control);
        float amount = hovered(key, control, mouseX, mouseY, dt);
        paint.pill(g, x, y, w, h, h / 2, fill);
        if (amount > 0.01F) paint.pill(g, x, y, w, h, h / 2, ((int) (amount * 40) << 24) | 0xFFF3DF);
        centred(g, label, x + w / 2, y + h / 2, u, ink);
    }
}
