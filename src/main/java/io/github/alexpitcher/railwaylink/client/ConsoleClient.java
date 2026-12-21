package io.github.alexpitcher.railwaylink.client;
// Adapted from BorderLink client.ConsoleClient at 0ade85ad: same seat, focus, camera and pointer; the payload is the railway snapshot.

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.block.ConsoleDesk;
import io.github.alexpitcher.railwaylink.console.ConsoleFocus;
import io.github.alexpitcher.railwaylink.console.ConsoleLayout;
import io.github.alexpitcher.railwaylink.console.ConsoleSeat;
import io.github.alexpitcher.railwaylink.network.DashboardNet;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID, value = Dist.CLIENT)
public final class ConsoleClient {
    private static final Minecraft MC = Minecraft.getInstance();
    private static ConsoleSeat seat;
    private static CameraType original;
    private static CompoundTag data;
    private static RenderConsole.Pages pages;
    private static final ConsoleFocus FOCUS = new ConsoleFocus();

    private ConsoleClient() {}

    public static RenderConsole.Pages pages(ConsoleDesk desk) {
        return seat != null && MC.player != null && MC.player.getVehicle() == seat && seat.anchor().equals(desk.getBlockPos()) && MC.level == desk.getLevel() ? pages : null;
    }

    public static void receive(DashboardNet.ConsoleView view) {
        if (view.mount() == -1 && MC.player != null && view.body() != null) { MC.setScreen(new ConsoleSetupScreen(view.body())); return; }
        if (MC.player == null || !(MC.player.getVehicle() instanceof ConsoleSeat current) || current.getId() != view.mount() || view.body() == null) return;
        if (current != seat) enter(current);
        CompoundTag next = view.body();
        if (!next.getBoolean("muted") && data != null && next.getInt("cancelled") > data.getInt("cancelled"))
            MC.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.2F, .35F));
        data = next;
        pages = RenderConsole.layout(data);
    }

    private static void enter(ConsoleSeat current) {
        leave();
        seat = current;
        original = MC.options.getCameraType();
        MC.options.setCameraType(CameraType.FIRST_PERSON);
        if (MC.level.getBlockEntity(seat.anchor()) instanceof ConsoleDesk desk) {
            MC.player.setYRot(desk.layout().facing().toYRot());
            MC.player.setXRot(9.5F);
        }
    }

    private static void leave() {
        if (MC.screen instanceof Pointer) MC.setScreen(null);
        if (original != null) MC.options.setCameraType(original);
        seat = null; data = null; pages = null; original = null;
        FOCUS.clear();
    }

    @SubscribeEvent public static void disconnect(ClientPlayerNetworkEvent.LoggingOut event) { leave(); }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        if (MC.player != null && MC.player.isAlive() && MC.player.getVehicle() instanceof ConsoleSeat current && !current.isRemoved() && MC.level.getBlockEntity(current.anchor()) instanceof ConsoleDesk) {
            if (seat != current) enter(current);
        } else if (seat != null) leave();
    }

    @SubscribeEvent
    public static void use(InputEvent.InteractionKeyMappingTriggered e) {
        if (!e.isUseItem() || seat == null || MC.player == null || MC.screen != null) return;
        e.setCanceled(true);
        e.setSwingHand(false);
        if (e.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) interact();
    }

    /** Showcase hook: the same focus a right-click on monitor {@code i} starts. */
    public static void showcaseFocus(int i) { if (seat == null) return; FOCUS.begin(i, AnimationClock.now(MC.getFrameTime())); MC.setScreen(new Pointer()); }

    public static void showcaseUnfocus() { MC.setScreen(null); }

    /**
     * Showcase/test seam: aims the real mouse at a marker on the focused screen. Sweeps every pixel of the window through the same ray-to-page mapping a real click
     * uses, counts the pixels where that marker (not something drawn over it) would be the click's first match, then clicks the middle of them with the real handler.
     * Returns "px WxH" of the clickable area on the real screen, or a reason it could not be clicked.
     */
    public static String showcaseClickMarker(String op, String arg) {
        if (seat == null || pages == null || FOCUS.index() < 0 || !(MC.screen instanceof Pointer p)
                || !(MC.level.getBlockEntity(seat.anchor()) instanceof ConsoleDesk desk)) return "not focused";
        var actions = pages.monitors().get(FOCUS.index()).actions();
        int n = 0, x0 = Integer.MAX_VALUE, x1 = -1, y0 = Integer.MAX_VALUE, y1 = -1;
        long sx = 0, sy = 0;
        var hits = new java.util.ArrayList<int[]>();
        var cam = MC.gameRenderer.getMainCamera().getPosition();
        for (int y = 0; y < p.height; y++) for (int x = 0; x < p.width; x++) {
            var hit = FOCUS.cursor(desk.layout(), cam, x, y, p.width, p.height);
            if (hit == null) continue;
            for (var a : actions) {
                if (!a.contains(hit.x() * 640, hit.y() * 400)) continue;
                if (a.op().equals(op) && a.arg().equals(arg)) { n++; sx += x; sy += y; hits.add(new int[] {x, y}); x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y); }
                break;
            }
        }
        if (n == 0) return "no clickable pixel";
        // the hit area can be in pieces (a marker and its name), so click the real hit pixel nearest the middle, never the average, which may fall between them
        double mx = sx / (double) n, my = sy / (double) n;
        int[] best = hits.get(0);
        for (var h : hits) if (Math.hypot(h[0] - mx, h[1] - my) < Math.hypot(best[0] - mx, best[1] - my)) best = h;
        p.mouseClicked(best[0], best[1], 0);
        return n + " px, " + (x1 - x0 + 1) + "x" + (y1 - y0 + 1) + " gui px";
    }

    public static boolean interact() {
        if (seat == null || pages == null || !(MC.level.getBlockEntity(seat.anchor()) instanceof ConsoleDesk desk)) return false;
        int i = desk.layout().target(MC.player.getEyePosition(), MC.player.getLookAngle());
        if (i < 0) return false;
        if (i >= 3) {
            var button = pages.pads().get(i - 3);
            send(button.op(), button.arg());
        } else {
            FOCUS.begin(i, AnimationClock.now(MC.getFrameTime()));
            MC.setScreen(new Pointer());
        }
        return true;
    }

    private static void send(String op, String arg) {
        if (seat == null || op.isEmpty()) return;
        DashboardNet.CHANNEL.sendToServer(new DashboardNet.ConsoleAction(seat.getId(), op, arg == null ? "" : arg));
        MC.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.get(), 1.3F, .23F));
    }

    @SubscribeEvent
    public static void angles(ViewportEvent.ComputeCameraAngles e) {
        if (FOCUS.index() < 0 || seat == null || MC.level == null || !(MC.level.getBlockEntity(seat.anchor()) instanceof ConsoleDesk desk)) return;
        Vec3 aim = desk.layout().world(ConsoleLayout.SURFACES.get(FOCUS.index()).point(.5, .5)).subtract(e.getCamera().getPosition());
        FOCUS.aim(AnimationClock.now((float) e.getPartialTick()), e.getYaw(), e.getPitch(), aim);
        e.setYaw(FOCUS.yaw());
        e.setPitch(FOCUS.pitch());
    }

    @SubscribeEvent
    public static void zoom(ViewportEvent.ComputeFov e) {
        if (FOCUS.index() < 0 || seat == null || !e.usedConfiguredFov()) return;
        double aspect = (double) MC.getWindow().getWidth() / MC.getWindow().getHeight();
        e.setFOV(FOCUS.zoom(e.getFOV(), aspect));
    }

    /** Owns the mouse only. No menu, background, widgets or screen content are rendered here. */
    private static final class Pointer extends Screen {
        Pointer() { super(Component.empty()); }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void render(GuiGraphics g, int x, int y, float partial) {}
        @Override public void removed() { FOCUS.exit(AnimationClock.now(MC.getFrameTime())); }
        @Override public boolean mouseClicked(double x, double y, int button) {
            if (button == 1) { onClose(); return true; }
            if (button != 0 || seat == null || pages == null || !(MC.level.getBlockEntity(seat.anchor()) instanceof ConsoleDesk desk)) return false;
            var hit = FOCUS.cursor(desk.layout(), MC.gameRenderer.getMainCamera().getPosition(), x, y, width, height);
            if (hit == null) return false;
            for (var action : pages.monitors().get(FOCUS.index()).actions()) {
                if (action.contains(hit.x() * 640, hit.y() * 400)) { send(action.op(), action.arg()); return true; }
            }
            return false;
        }
        @Override public boolean mouseScrolled(double x, double y, double delta) {
            if (pages == null || FOCUS.index() < 0 || delta == 0) return false;
            var page = pages.monitors().get(FOCUS.index());
            send(delta < 0 ? page.next() : page.prev(), null);
            return true;
        }
    }
}
