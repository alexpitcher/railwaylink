package io.github.alexpitcher.railwaylink.client;

// Adapted from BorderLink render.RenderConsole at 0ade85ad: same page/hit-target builder, same surfaces; the pages are railway ones.

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.alexpitcher.railwaylink.block.ConsoleDesk;
import io.github.alexpitcher.railwaylink.console.ConsoleLayout;
import io.github.alexpitcher.railwaylink.console.ConsoleScreens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Layout and click targets are built together, once per changed private snapshot. */
public final class RenderConsole implements BlockEntityRenderer<ConsoleDesk> {
    private static final int INK = 0xff0c1821, BAND = 0xff162a37, LINE = 0xff2c414e, WHITE = 0xffeef6fa,
            FAINT = 0xffa4b8c6, GREEN = 0xff65dfab, CYAN = 0xff67dcea, RED = 0xffff8072, AMBER = 0xffffbe61;
    private static final int LIGHT = LightTexture.FULL_BRIGHT;
    private static final RenderType PIXEL = RenderType.text(DisplayPlane.PIXEL);
    private static final ConsoleScreens<CompoundTag, Page> SCREENS = new ConsoleScreens<>();
    private static final int ROWS = 7;
    static {
        SCREENS.register('0', RenderConsole::departures);
        SCREENS.register('1', RenderConsole::movements);
        SCREENS.register('2', RenderConsole::dispatch);
        SCREENS.register('3', RenderConsole::network);
        SCREENS.register('4', RenderConsole::map);
        SCREENS.register('5', RenderConsole::detail);
    }

    public record Action(int x, int y, int w, int h, String op, String arg) {
        public boolean contains(double px, double py) { return px >= x && px < x + w && py >= y && py < y + h; }
    }
    private record Rect(int x, int y, int w, int h, int color) {}
    private record Text(float x, float y, float scale, FormattedCharSequence value, int color) {}
    public record Pages(List<Page> monitors, List<Action> pads, boolean alarm, boolean muted, String title) {}

    public static final class Page {
        final List<Rect> rects = new ArrayList<>();
        final List<Text> text = new ArrayList<>();
        final List<Action> actions = new ArrayList<>();
        final String prev, next;
        public List<Action> actions() { return actions; }
        public String prev() { return prev; }
        public String next() { return next; }

        Page(String title, String extra, int color, String prev, String next) {
            this.prev = prev;
            this.next = next;
            rect(0, 0, 640, 400, INK);
            rect(0, 0, 640, 58, BAND);
            label(20, 29, 324, title, 3, WHITE);
            label(350, 29, 270, extra, 2, color);
        }
        void rect(int x, int y, int w, int h, int color) { rects.add(new Rect(x, y, w, h, color)); }
        void label(int x, int y, int w, String value, float scale, int color) {
            var font = Minecraft.getInstance().font;
            scale = Math.min(scale, (float) w / Math.max(1, font.width(DisplayPlane.signage(value))));
            scale = Math.max(scale, 1.35F);
            text.add(new Text(x, y - 4 * scale, scale, DisplayPlane.fit(font, value, (int) (w / scale)), color));
        }
        void button(int x, int y, int w, String label, String op, String arg, int color) {
            rect(x, y, w, 41, color);
            label(x + 13, y + 20, w - 23, label, 2.05F, op.isEmpty() ? FAINT : color == BAND ? WHITE : INK);
            if (!op.isEmpty()) actions.add(new Action(x, y, w, 41, op, arg));
        }
    }

    public RenderConsole(BlockEntityRendererProvider.Context ctx) {}

    private static String pretty(String value) {
        return value.isEmpty() ? "-" : value.substring(0, 1).toUpperCase(Locale.ROOT) + value.substring(1).replace('_', ' ').replace('-', ' ').toLowerCase(Locale.ROOT);
    }
    private static String in(long seconds) { return seconds < 0 ? "-" : seconds < 90 ? seconds + " s" : seconds < 5400 ? Math.round(seconds / 60.0) + " min" : Math.round(seconds / 3600.0) + " h"; }
    private static String stateWord(String s) { return s.equals("scheduled") ? "On time" : s.equals("cancelled") ? "Cancelled" : s.equals("hold-held") ? "Held" : s.equals("hold-pending") ? "Hold pending" : s.equals("hold-released") ? "Released" : pretty(s); }
    private static int stateColour(String s) { return s.equals("cancelled") ? RED : s.startsWith("hold") ? AMBER : GREEN; }
    private static void pager(Page p, String prev, String next, int page, int total) {
        p.label(554, 82, 64, "<     >", 2, CYAN);
        p.actions.add(new Action(540, 60, 43, 44, prev, ""));
        p.actions.add(new Action(584, 60, 55, 44, next, ""));
        p.label(20, 82, 400, "Page " + (page + 1) + " of " + Math.max(1, (total + ROWS - 1) / ROWS), 2, FAINT);
    }

    private static Page departures(CompoundTag v) {
        var rows = v.getList("deps", Tag.TAG_COMPOUND);
        int held = v.getInt("holds"), cancelled = v.getInt("cancelled");
        var p = new Page("Departures", held + " held   /   " + cancelled + " cancelled", cancelled > 0 ? RED : held > 0 ? AMBER : FAINT, "dep-", "dep+");
        pager(p, "dep-", "dep+", v.getInt("depPage"), rows.size());
        if (rows.isEmpty()) p.label(22, 150, 580, v.getBoolean("mtr") ? "No upcoming departures" : "MTR has no data for this dimension yet", 2.4F, FAINT);
        String sel = selected(v, 'd');
        for (int i = 0; i < ROWS && v.getInt("depPage") * ROWS + i < rows.size(); i++) {
            var row = rows.getCompound(v.getInt("depPage") * ROWS + i);
            int y = 106 + i * 40;
            boolean chosen = row.getString("key").equals(sel);
            p.rect(0, y, 640, 39, chosen ? 0xff1f4a5c : (i % 2 == 0 ? BAND : INK));
            p.label(20, y + 19, 110, "in " + in(row.getLong("in")), 2.1F, WHITE);
            p.label(140, y + 19, 250, row.getString("depot"), 2, FAINT);
            p.rect(405, y + 15, 9, 9, stateColour(row.getString("state")));
            p.label(425, y + 19, 200, stateWord(row.getString("state")), 2.1F, stateColour(row.getString("state")));
            if (row.getBoolean("visiting")) p.label(300, y + 19, 100, "visiting", 1.6F, CYAN);
            p.actions.add(new Action(0, y, 640, 40, "select", "d:" + row.getString("key")));
        }
        return p;
    }

    private static Page movements(CompoundTag v) {
        var rows = v.getList("trains", Tag.TAG_COMPOUND);
        var p = new Page("Movements", rows.size() + " running", rows.isEmpty() ? FAINT : GREEN, "trn-", "trn+");
        pager(p, "trn-", "trn+", v.getInt("trainPage"), rows.size());
        if (rows.isEmpty()) p.label(22, 150, 580, "No trains on the line", 2.4F, FAINT);
        String ask = v.getString("confirmTrain");
        for (int i = 0; i < ROWS && v.getInt("trainPage") * ROWS + i < rows.size(); i++) {
            var row = rows.getCompound(v.getInt("trainPage") * ROWS + i);
            int y = 106 + i * 40;
            boolean asking = row.getString("key").equals(ask);
            p.rect(0, y, 640, 39, asking ? 0xff41262b : (i % 2 == 0 ? BAND : INK));
            p.rect(20, y + 15, 9, 9, row.getString("state").equals("running") ? GREEN : AMBER);
            boolean leaving = row.getString("route").isEmpty();
            p.label(40, y + 19, 190, leaving ? "Leaving depot" : row.getString("route"), 2.1F, leaving ? FAINT : WHITE);
            if (!leaving) p.label(240, y + 19, 250, row.getString("at") + "  >  " + row.getString("next"), 1.9F, FAINT);
            p.rect(500, y + 4, 130, 31, asking ? RED : LINE);
            p.label(510, y + 19, 112, asking ? "Confirm" : "Withdraw", 1.9F, asking ? INK : WHITE);
            p.actions.add(new Action(500, y + 4, 130, 31, asking ? "withdraw" : "wdask", row.getString("key")));
        }
        return p;
    }

    private static Page dispatch(CompoundTag v) {
        var rows = v.getList("deps", Tag.TAG_COMPOUND);
        CompoundTag chosen = null;
        for (int i = 0; i < rows.size(); i++) if (rows.getCompound(i).getString("key").equals(selected(v, 'd'))) chosen = rows.getCompound(i);
        var p = new Page("Dispatch", chosen == null ? "Select a departure" : chosen.getString("depot"), chosen == null ? FAINT : CYAN, "", "");
        if (chosen == null) p.label(22, 100, 596, "Select a departure on the Departures screen.", 2.2F, FAINT);
        else {
            String st = chosen.getString("state");
            p.label(22, 96, 400, "Departs in " + in(chosen.getLong("in")), 3, WHITE);
            p.label(430, 96, 190, stateWord(st), 2.6F, stateColour(st));
            boolean held = st.equals("hold-held") || st.equals("hold-pending"), cancelled = st.equals("cancelled");
            p.button(22, 124, 287, "Hold", held || cancelled ? "" : "hold", "", BAND);
            p.button(323, 124, 295, "Release", held ? "release" : "", "", BAND);
            p.button(22, 172, 287, "Cancel", cancelled ? "" : "cancel", "", BAND);
            p.button(323, 172, 295, "Reinstate", cancelled ? "reinstate" : "", "", BAND);
            String hex = chosen.getString("hex");
            p.button(22, 220, 287, "Regenerate depot", "generate", hex, BAND);
            p.button(323, 220, 295, "Deploy depot", "deploy", hex, BAND);
        }
        String notice = v.getString("notice");
        p.rect(22, 272, 596, 1, LINE);
        if (!notice.isEmpty()) p.label(22, 292, 596, notice, 2, AMBER);
        var ev = v.getList("events", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(3, ev.size()); i++) {
            var e = ev.getCompound(i);
            p.label(22, 322 + i * 28, 596, pretty(e.getString("type")) + (e.getString("detail").isEmpty() ? "" : "  /  " + e.getString("detail")), 1.9F, i == 0 ? WHITE : FAINT);
        }
        if (ev.isEmpty()) p.label(22, 322, 596, "No recent events", 1.9F, FAINT);
        return p;
    }

    private static Page network(CompoundTag v) {
        var p = new Page("Network", v.getString("authority"), CYAN, "", "");
        p.label(22, 92, 190, v.getInt("nStations") + " stations", 2.6F, WHITE);
        p.label(220, 92, 190, v.getInt("nRoutes") + " routes", 2.6F, WHITE);
        p.label(420, 92, 200, v.getList("depots", Tag.TAG_COMPOUND).size() + " depots", 2.6F, WHITE);
        p.rect(22, 112, 596, 1, LINE);
        var st = v.getList("stations", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(4, st.size()); i++) { var s = st.getCompound(i); p.label(22, 140 + i * 30, 400, s.getString("name"), 2, WHITE); p.label(430, 140 + i * 30, 190, s.getInt("platforms") + " platform" + (s.getInt("platforms") == 1 ? "" : "s"), 1.9F, FAINT); }
        if (st.isEmpty()) p.label(22, 140, 596, "This company owns no stations yet", 2, FAINT);
        p.rect(22, 262, 596, 1, LINE);
        var dp = v.getList("depots", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(3, dp.size()); i++) {
            var d = dp.getCompound(i);
            boolean ok = d.getString("generation").equals("SUCCESSFUL");
            p.label(22, 292 + i * 30, 340, d.getString("name"), 2, WHITE);
            p.label(370, 292 + i * 30, 250, d.getInt("vehicles") + " vehicles   /   " + (ok ? "paths ready" : pretty(d.getString("generation"))), 1.9F, ok ? GREEN : AMBER);
        }
        if (dp.isEmpty()) p.label(22, 292, 596, "This company owns no depots yet", 2, FAINT);
        return p;
    }

    /** The key of the selection when it is of this kind, else empty. */
    private static String selected(CompoundTag v, char kind) {
        String s = v.getString("selected");
        return s.length() > 2 && s.charAt(0) == kind && s.charAt(1) == ':' ? s.substring(2) : "";
    }

    private static boolean ringed(String selected, String key) {
        if (selected.isEmpty()) return false;
        if (selected.equals(key)) return true;
        return selected.startsWith("d:") && key.startsWith("p:") && selected.substring(2).startsWith(key.substring(2) + ":");   // a departure is shown on its depot
    }

    private static void ring(Page p, int cx, int cy, int r, int color) {
        p.rect(cx - r, cy - r, 2 * r + 1, 2, color); p.rect(cx - r, cy + r - 1, 2 * r + 1, 2, color);
        p.rect(cx - r, cy - r, 2, 2 * r + 1, color); p.rect(cx + r - 1, cy - r, 2, 2 * r + 1, color);
    }

    /** Text on a dark tag so it stays readable over lines and markers. */
    private static int[] tag(Page p, int x, int y, String text, float scale, int color, int bg) {
        var font = Minecraft.getInstance().font;
        int w = (int) (font.width(DisplayPlane.signage(text)) * scale) + 8;
        p.rect(x, y - (int) (7 * scale), w, (int) (14 * scale) + 2, bg);
        p.label(x + 4, y, w, text, scale, color);
        return new int[] {x, y - (int) (7 * scale), w, (int) (14 * scale) + 2};   // the box drawn, so a place's name can be clicked as well as its marker
    }

    private static void button(Page p, int x, int y, int w, String label, String op, String arg, boolean on) {
        p.rect(x, y, w, 28, on ? BAND : LINE);
        p.rect(x, y, w, 2, on ? CYAN : LINE);
        p.label(x + 8, y + 15, w - 12, label, 1.8F, on ? WHITE : FAINT);
        if (on) p.actions.add(new Action(x, y, w, 28, op, arg));
    }

    private static Page map(CompoundTag v) {
        var m = v.getCompound("map");
        var pins = m.getList("pins", Tag.TAG_COMPOUND);
        var live = m.getList("trains", Tag.TAG_COMPOUND);
        String sel = v.getString("selected");
        var p = new Page("Live map", pins.isEmpty() ? "Nothing assigned yet" : live.size() + " on the line", live.isEmpty() ? FAINT : GREEN, "", "");
        final int x0 = 10, y0 = 64, mw = 620, mh = 326;   // the whole screen below the title is the map
        p.rect(x0 - 2, y0 - 2, mw + 4, mh + 4, LINE);
        p.rect(x0, y0, mw, mh, 0xff091219);
        if (pins.isEmpty()) { p.label(22, 200, 596, "Assign stations or depots to this company to see them here.", 2, FAINT); return p; }
        for (int g = 1; g < 6; g++) p.rect(x0 + g * mw / 6, y0, 1, mh, 0xff0f1b25);   // a faint grid to read distance by
        for (int g = 1; g < 4; g++) p.rect(x0, y0 + g * mh / 4, mw, 1, 0xff0f1b25);
        int budget = 2600;
        for (var t : m.getList("lines", Tag.TAG_COMPOUND)) {
            var c = (CompoundTag) t;
            int rgb = 0xff000000 | c.getInt("rgb"), pts[] = c.getIntArray("p");
            for (int i = 0; i + 3 < pts.length && budget > 0; i += 4) {
                double ax = x0 + pts[i] * mw / 1000.0, ay = y0 + pts[i + 1] * mh / 1000.0, bx = x0 + pts[i + 2] * mw / 1000.0, by = y0 + pts[i + 3] * mh / 1000.0;
                int steps = (int) Math.max(1, Math.min(160, Math.hypot(bx - ax, by - ay) / 2));
                for (int k = 0; k <= steps && budget-- > 0; k++) p.rect((int) (ax + (bx - ax) * k / steps) - 1, (int) (ay + (by - ay) * k / steps) - 1, 4, 4, rgb);
            }
        }
        for (var t : pins) {
            var pin = (CompoundTag) t;
            int px = x0 + pin.getInt("x") * mw / 1000, py = y0 + pin.getInt("y") * mh / 1000;
            boolean depot = pin.getBoolean("depot"), chosen = ringed(sel, pin.getString("key"));
            p.rect(px - 8, py - 8, 17, 17, INK);
            p.rect(px - 6, py - 6, 13, 13, depot ? AMBER : WHITE);
            if (depot) p.rect(px - 2, py - 2, 5, 5, INK);   // a depot is a hollow marker, a station a solid one
            if (chosen) ring(p, px, py, 13, CYAN);
            int[] box = tag(p, Math.min(px + 14, x0 + mw - 150), py, pin.getString("name"), 1.5F, chosen ? CYAN : depot ? AMBER : WHITE, 0xcc091219);
            p.actions.add(new Action(px - 12, py - 12, 25, 25, "select", pin.getString("key")));
            // a train standing at a stop covers the marker, which is the normal case: the name beside it is a second, larger way to pick the place
            p.actions.add(new Action(box[0], box[1], box[2], box[3], "select", pin.getString("key")));
        }
        for (var t : live) {   // MTR's own position of each running train, redrawn every update; nothing is interpolated or invented
            var tr = (CompoundTag) t;
            int tx = x0 + tr.getInt("x") * mw / 1000, ty = y0 + tr.getInt("y") * mh / 1000;
            boolean chosen = tr.getString("key").equals(sel), run = tr.getString("state").equals("running");
            p.rect(tx - 7, ty - 7, 15, 15, INK);
            p.rect(tx - 5, ty - 5, 11, 11, run ? GREEN : AMBER);
            if (chosen) {
                ring(p, tx, ty, 12, CYAN);
                String what = (tr.getString("route").isEmpty() ? "Train" : tr.getString("route")) + (tr.getString("next").isEmpty() ? "" : "  >  " + tr.getString("next"));
                tag(p, Math.min(tx + 14, x0 + mw - 200), ty - 18, what, 1.5F, WHITE, 0xee162a37);
            }
            p.actions.add(new Action(tx - 12, ty - 12, 25, 25, "select", tr.getString("key")));
        }
        // controls over the top-left of the map; the window stays where the operator puts it across updates, and the selection is unaffected
        int zm = m.getInt("zoom"), bx = x0 + 6, by = y0 + 6;
        button(p, bx, by, 34, "+", "mzoom+", "", zm < 3);
        button(p, bx + 38, by, 34, "-", "mzoom-", "", zm > 0);
        button(p, bx + 76, by, 34, "<", "mpan", "l", zm > 0);
        button(p, bx + 114, by, 34, "^", "mpan", "u", zm > 0);
        button(p, bx + 152, by, 34, "v", "mpan", "d", zm > 0);
        button(p, bx + 190, by, 34, ">", "mpan", "r", zm > 0);
        button(p, bx + 228, by, 56, "Fit", "mfit", "", zm > 0);
        // key and scale along the bottom edge
        int ky = y0 + mh - 14;
        p.rect(x0 + 8, ky - 6, 11, 11, WHITE); p.label(x0 + 24, ky, 70, "station", 1.4F, FAINT);
        p.rect(x0 + 90, ky - 6, 11, 11, AMBER); p.rect(x0 + 94, ky - 2, 3, 3, INK); p.label(x0 + 106, ky, 56, "depot", 1.4F, FAINT);
        p.rect(x0 + 160, ky - 6, 11, 11, GREEN); p.label(x0 + 176, ky, 70, "moving", 1.4F, FAINT);
        p.rect(x0 + 236, ky - 6, 11, 11, AMBER); p.label(x0 + 252, ky, 90, "at a stop", 1.4F, FAINT);
        if (m.getInt("span") > 0) p.label(x0 + mw - 170, ky, 160, "view " + m.getInt("span") + " blocks wide", 1.4F, FAINT);
        // the first target under the cursor wins: a train standing on a depot or station is picked before the place under it, and the buttons before both
        p.actions.sort(java.util.Comparator.comparingInt(x -> x.op().startsWith("m") ? 0 : x.arg().startsWith("t:") ? 1 : 2));
        return p;
    }

    private static Page detail(CompoundTag v) {
        var sel = v.getCompound("sel");
        String kind = sel.getString("kind");
        var p = new Page("Selection", sel.isEmpty() ? "" : sel.getString("title"), CYAN, "", "");
        String notice = v.getString("notice");
        if (kind.isEmpty() || sel.getBoolean("gone")) {
            p.label(22, 100, 596, kind.isEmpty() ? "Nothing selected." : kind.equals("d") ? "That departure has left." : kind.equals("t") ? "That train has left the line." : "That is no longer there.", 2.6F, WHITE);
            p.label(22, 140, 596, "Click a departure on the left, or a train, station or", 2, FAINT);
            p.label(22, 166, 596, "depot on the map, to see it here and act on it.", 2, FAINT);
        } else if (kind.equals("d")) {
            String st = sel.getString("state");
            boolean stale = sel.getBoolean("stale");
            p.label(22, 96, 400, "Departs in " + in(sel.getLong("in")), 3, WHITE);
            p.label(430, 96, 190, stale ? "Has run" : stateWord(st), 2.6F, stale ? FAINT : stateColour(st));
            String line = sel.getString("route").isEmpty() ? "" : sel.getString("route") + (sel.getString("to").isEmpty() ? "" : "  to  " + sel.getString("to"));
            p.label(22, 122, 596, line.isEmpty() ? (sel.getBoolean("visiting") ? "Visiting service (held by agreement)" : "Route not certain for this depot") : line, 1.9F, FAINT);
            boolean held = st.equals("hold-held") || st.equals("hold-pending"), cancelled = st.equals("cancelled"), live = !stale;
            p.button(22, 148, 287, "Hold", live && !held && !cancelled ? "hold" : "", "", BAND);
            p.button(323, 148, 295, "Release", live && held ? "release" : "", "", BAND);
            p.button(22, 196, 287, "Cancel", live && !cancelled ? "cancel" : "", "", BAND);
            p.button(323, 196, 295, "Reinstate", live && cancelled ? "reinstate" : "", "", BAND);
            if (stale) p.label(22, 252, 596, "This run has gone. Select the next departure.", 2, AMBER);
        } else if (kind.equals("t")) {
            boolean leaving = sel.getString("title").startsWith("Train leaving");
            p.label(22, 96, 596, sel.getString("depot"), 2.4F, WHITE);
            p.label(22, 128, 596, leaving ? "Leaving the depot" : sel.getString("at") + "  >  " + sel.getString("next"), 2.1F, FAINT);
            p.label(22, 158, 596, sel.getString("state").equals("running") ? "Running" : "Stopped", 2.1F, sel.getString("state").equals("running") ? GREEN : AMBER);
            boolean asking = selected(v, 't').equals(v.getString("confirmTrain"));
            p.button(22, 196, 596, asking ? "Press again to take this train out of service" : "Withdraw this train", asking ? "withdraw" : "wdask", selected(v, 't'), asking ? RED : BAND);
        } else if (kind.equals("p")) {
            boolean ok = sel.getString("generation").equals("SUCCESSFUL");
            p.label(22, 96, 596, sel.getInt("vehicles") + " vehicles   /   " + (ok ? "paths ready" : pretty(sel.getString("generation"))), 2.4F, ok ? GREEN : AMBER);
            if (sel.getBoolean("visiting")) p.label(22, 128, 596, "Another company's depot (visiting)", 1.9F, FAINT);
            else {
                p.button(22, 148, 287, "Regenerate depot", "generate", sel.getString("hex"), BAND);
                p.button(323, 148, 295, "Deploy depot", "deploy", sel.getString("hex"), BAND);
            }
        } else if (kind.equals("s")) {
            p.label(22, 96, 596, "Station", 2.4F, WHITE);
            p.label(22, 128, 596, sel.getInt("bound") + " listed departure" + (sel.getInt("bound") == 1 ? "" : "s") + " end here", 1.9F, FAINT);
            var here = sel.getList("here", Tag.TAG_STRING);
            for (int i = 0; i < here.size(); i++) p.label(22, 160 + i * 26, 596, here.getString(i), 1.9F, WHITE);
            if (here.isEmpty()) p.label(22, 160, 596, "No train of yours is here or arriving.", 1.9F, FAINT);
            p.label(22, 268, 596, "Dwell time and platforms are set in the Railway Administration screen.", 1.5F, FAINT);
        }
        p.rect(22, 292, 596, 1, LINE);
        if (!notice.isEmpty()) p.label(22, 314, 596, notice, 2, AMBER);
        var ev = v.getList("events", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(2, ev.size()); i++) {
            var e = ev.getCompound(i);
            p.label(22, 344 + i * 26, 596, pretty(e.getString("type")) + (e.getString("detail").isEmpty() ? "" : "  /  " + e.getString("detail")), 1.9F, i == 0 ? WHITE : FAINT);
        }
        if (ev.isEmpty() && notice.isEmpty()) p.label(22, 314, 596, "No recent events", 1.9F, FAINT);
        return p;
    }

    public static Pages layout(CompoundTag v) {
        boolean alert = v.getInt("cancelled") > 0;
        return new Pages(SCREENS.render(v.getString("preset"), v),
                List.of(new Action(0, 0, 0, 0, "mute", ""), new Action(0, 0, 0, 0, "", "")),
                alert, v.getBoolean("muted"), v.getString("authority"));
    }

    @Override public boolean shouldRenderOffScreen(ConsoleDesk desk) { return true; }

    @Override
    public void render(ConsoleDesk desk, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Pages pages = ConsoleClient.pages(desk);
        if (pages == null) return;
        pose.pushPose();
        pose.translate(.5, 0, .5);
        pose.mulPose(Axis.YP.rotationDegrees(-desk.layout().yaw()));
        pose.scale(1 / 16F, 1 / 16F, 1 / 16F);
        pose.translate(-24, 0, -8);
        for (int i = 0; i < 5; i++) {
            var surface = ConsoleLayout.SURFACES.get(i);
            var o = surface.origin();
            pose.pushPose();
            pose.translate(o.x, o.y, o.z);
            if (i < 3) {
                pose.mulPose(Axis.YP.rotation((float) Math.atan2(-surface.right().z, surface.right().x)));
                pose.scale(.023F, -.023F, 1);
                draw(pages.monitors().get(i), pose.last().pose(), buffers);
            } else {
                pose.mulPose(Axis.XP.rotationDegrees(-90));
                pose.scale(.024F, -.024F, 1);
                boolean lit = i == 3 ? pages.muted() : pages.alarm();
                int color = i == 3 ? CYAN : AMBER;
                var m = pose.last().pose();
                var vc = buffers.getBuffer(PIXEL);
                DisplayPlane.rect(vc, m, 0, 0, 100, 100, 0, color, LIGHT);
                if (!lit) DisplayPlane.rect(vc, m, 4, 4, 96, 96, .005F, INK, LIGHT);
                text(m, buffers, new Text(12, 37, 3, DisplayPlane.seq(i == 3 ? "MUTE" : "ALERT"), lit ? INK : color));
            }
            pose.popPose();
        }
        var vc = buffers.getBuffer(PIXEL);
        DisplayPlane.rect(vc, pose.last().pose(), 29.3F, 13.17F, 29.78F, 13.4F, 4.51F, pages.alarm() ? RED : GREEN, LIGHT);
        if (!pages.title().isBlank()) {
            pose.translate(31.64, 14.12, 3.82);
            pose.mulPose(Axis.YP.rotationDegrees(-22.5F));
            pose.translate(.02, 0, .59);
            pose.scale(.023F, -.023F, 1);
            DisplayPlane.rect(vc, pose.last().pose(), 0, 0, 650, 72, 0, BAND, LIGHT);
            var label = DisplayPlane.fit(Minecraft.getInstance().font, pages.title().toUpperCase(Locale.ROOT), 148);
            text(pose.last().pose(), buffers, new Text(46, 17, 3.6F, label, FAINT));
        }
        pose.popPose();
    }

    private static void draw(Page page, Matrix4f m, MultiBufferSource buffers) {
        var vc = buffers.getBuffer(PIXEL);
        float z = 0;
        for (Rect r : page.rects) {
            DisplayPlane.rect(vc, m, r.x, r.y, r.x + r.w, r.y + r.h, z, r.color, LIGHT);
            z = Math.min(z + .0004F, .055F);   // later rectangles draw over earlier ones at equal depth; a busy screen (a map) must never climb above the text plane at .06
        }
        for (Text line : page.text) text(m, buffers, line);
    }

    private static void text(Matrix4f m, MultiBufferSource buffers, Text line) {
        Matrix4f matrix = new Matrix4f(m).translate(line.x, line.y, .06F).scale(line.scale, line.scale, 1);
        Minecraft.getInstance().font.drawInBatch(line.value, 0, 0, line.color, false, matrix, buffers, Font.DisplayMode.NORMAL, 0, LIGHT);
    }
}
