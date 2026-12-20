package io.github.alexpitcher.railwaylink.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.alexpitcher.railwaylink.core.map.MapView;
import io.github.alexpitcher.railwaylink.network.DashboardNet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Railway Administration, in the same family as BorderLink's Country Administration: a searchable list on the left, the real MTR network
 * on the map in the middle, an inspector on the right. Companies, staff and asset ownership are managed here; services of a selected
 * depot are operated from its inspector. It is a thin view: every list, state and permission comes from the server's snapshot and every
 * button sends a request the server checks again. Layout adapted from BorderLink's DashboardScreen (same author).
 */
public final class DashboardScreen extends Screen {
    private static final int REFRESH_TICKS = 40, ROW = 16, MARGIN = 6, TOP = 24, BOTTOM = 26;

    /** One line of a pane. */
    static final class Row {
        final String text; final int colour; final int swatch; final Runnable click; final boolean selected; final boolean header;
        final List<Button> buttons = new ArrayList<>();
        String right = "";   // dim, right-aligned (a count)
        int check;   // 1 = empty tick box, 2 = ticked
        Row check(boolean on) { check = on ? 2 : 1; return this; }
        int arrow, indentPx;   // 1 = collapsed (right triangle), 2 = expanded (down triangle); both drawn, never letters
        Row arrow(int a, int indent) { arrow = a; indentPx = indent; return this; }
        Runnable toggle;   // clicking the triangle only expands or collapses; clicking the rest of the row only selects
        Row toggle(Runnable t) { toggle = t; return this; }
        Row right(String t) { right = t; return this; }
        Row(String text, int colour, int swatch, Runnable click, boolean selected, boolean header) { this.text = text; this.colour = colour; this.swatch = swatch; this.click = click; this.selected = selected; this.header = header; }
    }

    /** A vertically scrollable column of rows. */
    private final class Pane {
        int x, y, w, h, scroll;
        final List<Row> rows = new ArrayList<>();
        void clamp() { scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() * ROW - h))); }
        void place() {
            clamp();
            for (int i = 0; i < rows.size(); i++) {
                int ry = y + i * ROW - scroll;
                boolean visible = ry >= y && ry + ROW <= y + h;
                int bx = x + w - 2;
                var bs = rows.get(i).buttons;
                if (this == insp && bs.size() == 1 && rows.get(i).text.isEmpty() && bs.get(0).getWidth() >= 54) bs.get(0).setWidth(Math.max(54, w - 4));   // a lone action fills the column, as in BorderLink
                for (int k = bs.size() - 1; k >= 0; k--) { var b = bs.get(k); bx -= b.getWidth(); b.setX(bx); b.setY(ry + 1); b.visible = visible; bx -= 2; }
            }
        }
        boolean contains(double mx, double my) { return mx >= x && mx < x + w + 4 && my >= y && my < y + h; }
        /** Left edge of a row's disclosure triangle; the drawing and the click test share it so they cannot drift apart. */
        int arrowX(Row r) { int tx = x + 3; if (r.swatch >= 0) tx += 12; if (r.check > 0) tx += 12; return tx + r.indentPx; }
        /** Row texts that do not fit on their row and would be drawn with an ellipsis: the same arithmetic as {@link #draw}. */
        List<String> clipped() {
            var out = new ArrayList<String>();
            for (Row r : rows) {
                if (r.text.isEmpty()) continue;
                int tx = x + 3;
                if (r.swatch >= 0) tx += 12;
                if (r.check > 0) tx += 12;
                if (r.arrow > 0) tx += r.indentPx + 11;
                int bw = 0; for (Button b : r.buttons) bw += b.getWidth() + 2;
                int rw = r.right.isEmpty() ? 0 : font.width(r.right) + 6;
                if (font.width(r.text) > Math.max(10, x + w - tx - bw - rw - 2)) out.add(r.text);
            }
            return out;
        }
        void draw(GuiGraphics g, int mx, int my) {
            g.fill(x - 2, y - 2, x + w + 4, y + h + 2, Palette.PANEL);
            g.renderOutline(x - 2, y - 2, w + 6, h + 4, Palette.PANEL_EDGE);
            g.enableScissor(x, y, x + w, y + h);
            for (int i = 0; i < rows.size(); i++) {
                int ry = y + i * ROW - scroll;
                if (ry + ROW < y || ry > y + h) continue;
                Row r = rows.get(i);
                boolean hover = r.click != null && contains(mx, my) && my >= ry && my < ry + ROW;
                if (r.selected) g.fill(x, ry, x + w, ry + ROW, Palette.ROW_SELECTED); else if (hover) g.fill(x, ry, x + w, ry + ROW, Palette.ROW_HOVER);
                int tx = x + 3;
                if (r.swatch >= 0) { g.fill(tx, ry + 4, tx + 8, ry + 12, Palette.opaque(r.swatch)); tx += 12; }
                if (r.check > 0) { drawCheckbox(g, tx, ry + 4, r.check == 2); tx += 12; }
                if (r.arrow > 0) { drawArrow(g, arrowX(r), ry + 4, r.arrow == 2, r.header ? Palette.TEXT_DIM : Palette.TEXT); tx += r.indentPx + 11; }
                int bw = 0; for (Button b : r.buttons) bw += b.getWidth() + 2;
                int rw = r.right.isEmpty() ? 0 : font.width(r.right) + 6;
                if (rw > 0) g.drawString(font, r.right, x + w - bw - rw + 3, ry + 4, Palette.TEXT_DIM);
                g.drawString(font, ellipsis(r.text, Math.max(10, x + w - tx - bw - rw - 2)), tx, ry + 4, r.header ? Palette.TEXT_DIM : r.colour);
            }
            g.disableScissor();
            int content = rows.size() * ROW;
            if (content > h) {
                int bar = Math.max(10, h * h / content), by = y + (int) ((long) (h - bar) * scroll / Math.max(1, content - h));
                g.fill(x + w + 1, by, x + w + 3, by + bar, 0xAAFFFFFF);
            }
        }
        Row at(double mx, double my) { int i = (int) ((my - y + scroll) / ROW); return i >= 0 && i < rows.size() ? rows.get(i) : null; }
    }

    private final BlockPos pos;
    private JsonObject snap = new JsonObject();
    private String message = "";
    private boolean messageOk = true;
    private long messageTick;                       // when the message arrived, for the success auto-clear
    private int ridSeq;
    /** What each in-flight action request was about, by request id, so its reply is shown against that target. */
    private final java.util.Map<String, String> pendingTargets = new java.util.HashMap<>();
    private final java.util.Map<String, JsonObject> previews = new java.util.HashMap<>();   // rid of a dry run -> the real request to send if the player confirms
    private static final int SUCCESS_MESSAGE_TICKS = 160;   // 8 s
    private static final int ERROR_MESSAGE_TICKS = 400;   // 20 s: long enough to read, short enough not to haunt an unrelated screen
    private String selKind = "", selId = "", curOperator;   // selKind: operator | depot | station
    private boolean unassignedOnly;
    private int tick;
    private boolean initialised, framed;
    private EditBox search;
    private final Pane list = new Pane(), insp = new Pane();
    private final MapView view = new MapView();
    private int mapX, mapY, mapW, mapH;
    private boolean panning; private double pressX, pressY; private boolean moved;
    private boolean autoExpanded;
    private final TerrainLayer terrain = new TerrainLayer();
    private boolean layersOpen, countryOpen;   // countryOpen only carries an open list across the rebuilds that replace its widget
    private Dropdown countryBox;
    private boolean showTerrain = true, showTracks = true, showGrid = true, showNames = true, showBorders = true;
    private boolean wide, showDetails;   // below 520 px the inspector takes the map's place instead of vanishing

    /** A chevron: dir -1 points left, +1 right (5x9). */
    private static void drawChevron(GuiGraphics g, int x, int y, int dir, int rgb) {
        for (int i = 0; i < 5; i++) { int cx = dir > 0 ? x + i : x + 4 - i; g.fill(cx, y + i, cx + 1, y + i + 1, rgb); g.fill(cx, y + 8 - i, cx + 1, y + 9 - i, rgb); }
    }

    /** A drawn tick box (8x8): outlined, with a tick when on. */
    private static void drawCheckbox(GuiGraphics g, int x, int y, boolean on) {
        g.fill(x, y, x + 8, y + 8, 0xFFFFFFFF); g.fill(x + 1, y + 1, x + 7, y + 7, 0xFF202830);
        if (on) { g.fill(x + 1, y + 4, x + 2, y + 5, 0xFF55FF55); g.fill(x + 2, y + 5, x + 3, y + 6, 0xFF55FF55); g.fill(x + 3, y + 4, x + 4, y + 5, 0xFF55FF55); g.fill(x + 4, y + 3, x + 5, y + 4, 0xFF55FF55); g.fill(x + 5, y + 2, x + 6, y + 3, 0xFF55FF55); g.fill(x + 6, y + 1, x + 7, y + 2, 0xFF55FF55); }
    }

    /** A small filled triangle, as BorderLink draws its expanders: pointing down when open, right when closed. */
    private static void drawArrow(GuiGraphics g, int x, int y, boolean down, int rgb) {
        // both are 7 px across their long side and centred on the same point (x + 4, y + 4), so opening a menu or a tree row swaps one for the other without it jumping or changing size
        if (down) { for (int i = 0; i < 4; i++) g.fill(x + i, y + 2 + i, x + 7 - i, y + 3 + i, rgb); }
        else { for (int i = 0; i < 4; i++) g.fill(x + 2 + i, y + 1 + i, x + 3 + i, y + 8 - i, rgb); }
    }
    private String ellipsis(String t, int w) { return font.width(t) <= w ? t : font.plainSubstrByWidth(t, Math.max(0, w - font.width("...")), false) + "..."; }

    public DashboardScreen(BlockPos pos) {
        super(Component.literal("Railway Administration"));
        this.pos = pos;
    }

    public BlockPos pos() { return pos; }

    // Hooks for the dev screenshot harness: they only do what a click would (select a row, open the form).
    JsonObject snapshot() { return snap; }
    boolean snapshotAdmin() { return admin(); }
    /** Showcase: pick an asset the way a click in the list or on the map does (unlike showcaseSelect, this runs the selection logic, e.g. choosing the other end of a walking link). */
    public void showcasePick(String kind, String id) { selectAsset(kind, id); }
    public void showcaseSelect(String kind, String id) { selKind = kind; selId = id; if (kind.equals("operator")) curOperator = id; insp.scroll = 0; if (!wide) showDetails = true; rebuild(); }
    public void showcaseExpandAll() { for (JsonElement e : arr(snap, "operators")) { String id = s(e.getAsJsonObject(), "id"); expanded.add("op:" + id); for (String k : new String[]{"station", "route", "depot"}) expanded.add("grp:" + id + ":" + k); } rebuild(); }
    /** Presses the inspector's Assign button for the selected asset, the same call the button makes. */
    public void showcaseAssign(String operatorId) { var co = operator(operatorId); if (co != null) assign("asset_assign", co); }
    /** Showcase (first run): how many times the panes say "found a company" in words, counting the list and the inspector. The button is a widget, not a row. */
    public int showcaseGuidanceCount(String phrase) {
        int n = 0; String p = phrase.toLowerCase();
        for (Pane pane : List.of(list, insp)) for (Row r : pane.rows) if (r.text != null && r.text.toLowerCase().contains(p)) n++;
        return n;
    }
    /** Showcase: every row of the list and the inspector whose words are cut short with an ellipsis. */
    /** Showcase: pairs of visible toolbar buttons whose rectangles overlap (a narrow window must wrap or shrink, never stack controls). */
    public void showcaseClearMessage() { message = ""; }
    public List<String> showcaseOverlappingControls() {
        var out = new ArrayList<String>();
        var bs = new ArrayList<Button>();
        for (var w : children()) if (w instanceof Button b && b.visible && b.getWidth() > 0) bs.add(b);
        for (int i = 0; i < bs.size(); i++) for (int j = i + 1; j < bs.size(); j++) {
            var p = bs.get(i); var q = bs.get(j);
            if (p.getX() < q.getX() + q.getWidth() && q.getX() < p.getX() + p.getWidth() && p.getY() < q.getY() + q.getHeight() && q.getY() < p.getY() + p.getHeight())
                out.add("'" + p.getMessage().getString() + "' overlaps '" + q.getMessage().getString() + "'");
        }
        return out;
    }
    public List<String> showcaseClippedRows() { var out = new ArrayList<String>(); out.addAll(list.clipped()); out.addAll(insp.clipped()); return out; }

    /** Showcase (input contract): drive the wheel and the pointer where the map would be, and read what changed. */
    public boolean showcaseMapShown() { return mapShown(); }
    public double showcaseMapScale() { return view.scale(); }
    public boolean showcaseScrollAtMapCentre(double delta) { return mouseScrolled(view.viewX() + view.viewWidth() * 0.6, view.viewY() + view.viewHeight() * 0.8, delta); }
    public boolean showcaseReleaseMapCentre() { return mouseReleased(view.viewX() + view.viewWidth() * 0.6, view.viewY() + view.viewHeight() * 0.8, 0); }
    public boolean showcaseWide() { return wide; }

    /** Showcase: the labels of the buttons in the inspector, in order, and a real mouse click on the first whose label starts with the given text. */
    public List<String> showcaseInspectorTexts() { var out = new ArrayList<String>(); for (Row r : insp.rows) if (r.text != null) out.add(r.text); return out; }
    public void showcaseUnassignedOnly(boolean on) { unassignedOnly = on; rebuild(); }
    /** Showcase: how many owned or taken assets can be hit by a click at their centre right now (with the Unassigned filter on, none should). */
    public int showcaseClickableOwnedAssets() {
        int n = 0;
        if (!snap.has("map")) return 0;
        for (JsonElement e : arr(snap.getAsJsonObject("map"), "assets")) {
            var a = e.getAsJsonObject();
            if (!hasBox(a) || !(a.has("owner") || a.has("taken"))) continue;
            double cx = view.toScreenX((ji(a, "minX") + ji(a, "maxX")) / 2.0), cy = view.toScreenY((ji(a, "minZ") + ji(a, "maxZ")) / 2.0);
            var hit = assetAt(cx, cy);
            if (hit != null && (hit.has("owner") || hit.has("taken"))) n++;
        }
        return n;
    }
    /** Showcase: presses the list pane's button whose label starts as given (the list is scrolled to the top first, as a person would). */
    public boolean showcaseClickListButton(String labelStart) {
        list.scroll = 0; list.place();
        for (Row r : list.rows) for (Button b : r.buttons) if (b.getMessage().getString().startsWith(labelStart) && b.visible) return mouseClicked(b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0, 0);
        return false;
    }

    public List<String> showcaseInspectorButtons() { var out = new ArrayList<String>(); for (Row r : insp.rows) for (Button b : r.buttons) out.add(b.getMessage().getString()); return out; }
    /** Showcase: a real click on the LAST visible inspector button whose label starts so (the buttons for several companies repeat a label; the last is the second company's). */
    public boolean showcaseClickLastInspectorButton(String labelStart) {
        Button hit = null;
        for (Row r : insp.rows) for (Button b : r.buttons) if (b.getMessage().getString().startsWith(labelStart) && b.visible) hit = b;
        return hit != null && mouseClicked(hit.getX() + hit.getWidth() / 2.0, hit.getY() + hit.getHeight() / 2.0, 0);
    }

    public boolean showcaseClickInspectorButton(String labelStart) {
        for (int i = 0; i < insp.rows.size(); i++) for (Button b : insp.rows.get(i).buttons) if (b.getMessage().getString().startsWith(labelStart)) {
            insp.scroll = Math.max(0, i * ROW - insp.h + 2 * ROW);   // as a person would scroll the column until the button is on screen
            insp.place();
            if (b.visible) return mouseClicked(b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0, 0);
        }
        return false;
    }

    /** Showcase (feedback): what the status line says now, and a way to feed it a reply as the network would. */
    public String showcaseMessage() { return message; }
    public boolean showcaseMessageOk() { return messageOk; }
    public String showcaseSelectionKey() { return selKind + ":" + selId; }
    public String showcaseSendTagged(JsonObject o) { send(o); return Jx.str(o, "rid"); }
    /** Showcase: how many track lines the map would draw now, under the current country scope. */
    public int showcaseVisibleLines() { return visibleLines().size(); }

    /** Showcase: for each departure row in the inspector, "state: Button, Button", read from what is actually drawn. */
    public List<String> showcaseDepartureActions() {
        var out = new ArrayList<String>();
        for (int i = 0; i + 1 < insp.rows.size(); i++) {
            Row r = insp.rows.get(i), nx = insp.rows.get(i + 1);
            for (int k = i + 2; r.text.startsWith("Siding ") && !nx.text.isEmpty() && !nx.text.startsWith("Siding ") && k < insp.rows.size(); k++) nx = insp.rows.get(k);   // a route line may sit between the departure and its buttons
            if (!r.text.startsWith("Siding ") || !nx.text.isEmpty() || nx.buttons.isEmpty()) continue;
            var names = new ArrayList<String>(); for (Button b : nx.buttons) names.add(b.getMessage().getString());
            out.add((r.text.contains("  ") ? r.text.substring(r.text.lastIndexOf("  ") + 2).trim() : "scheduled") + ": " + String.join(", ", names));   // the default state is not spelled out
        }
        return out;
    }
    /** Showcase: whether the country selector is on screen. */
    public boolean showcaseCountrySelectorShown() { return countryBox != null; }
    /** Showcase: sets Admin view as its button does. */
    public boolean showcaseAdminView(boolean on) { boolean was = adminView; if (was != on) { adminView = on; AdminViewPref.save(adminView); curOperator = null; selKind = ""; selId = ""; send(req("refresh")); } return was; }
    /** Showcase: the labels of every button on the staff rows of the open inspector, and whether a row is the viewer's own. */
    public List<String> showcaseStaffRows() {
        var out = new ArrayList<String>();
        for (int i = 0; i < insp.rows.size(); i++) {
            Row r = insp.rows.get(i);
            if (r.text == null || !r.text.contains("(administrator)") && !r.text.contains("(dispatcher)")) continue;
            var names = new ArrayList<String>();
            if (i + 1 < insp.rows.size() && insp.rows.get(i + 1).text != null && insp.rows.get(i + 1).text.isEmpty()) for (Button bt : insp.rows.get(i + 1).buttons) names.add(bt.getMessage().getString());
            out.add(r.text + " | " + String.join(", ", names));
        }
        return out;
    }
    public void showcaseClear() { selKind = ""; selId = ""; insp.scroll = 0; rebuild(); }
    public void showcaseLayers(boolean open) { layersOpen = open; rebuild(); }
    /** Showcase: on narrow screens the map and the details are alternate views; show the map (the Layers menu lives there). */
    /** Showcase: the real map/list click path for an asset. */
    public void showcaseClickAsset(String kind, String hex) { selectAsset(kind, hex); }
    /** Showcase: the snapshot as last received, so a test can feed back a damaged copy through {@link #update}. */
    public JsonObject showcaseSnapshot() { return snap; }

    /** Showcase: a real mouse click on a company row of the tree, on its triangle or on the rest of the row. Returns false when the row is not visible. */
    public boolean showcaseClickCompanyRow(String operatorId, boolean onTriangle) {
        var o = operator(operatorId);
        if (o == null) return false;
        list.scroll = 0; list.place();
        for (int i = 0; i < list.rows.size(); i++) {
            Row r = list.rows.get(i);
            if (r.arrow == 0 || r.indentPx != 0 || !r.text.equals(s(o, "name"))) continue;
            // bring the row into view first: a real user would scroll to it, and at small GUI scales an expanded company above pushes it below the fold
            list.scroll = Math.max(0, i * ROW - Math.max(0, list.h - ROW * 2)); list.clamp();
            double my = list.y + i * ROW + ROW / 2.0 - list.scroll;
            if (my < list.y || my >= list.y + list.h) return false;
            double mx = onTriangle ? list.arrowX(r) + 4 : list.x + list.w - 12;
            return mouseClicked(mx, my, 0);
        }
        return false;
    }
    /** Showcase: the tree's search box, its visible rows and its scroll range, for the large-network checks (#92). */
    public JsonObject showcaseLiveSnapshot() { return snap; }
    public void showcaseSearch(String q) { search.setValue(q); rebuild(); }
    public String showcaseSearchText() { return search == null ? "" : search.getValue(); }
    public java.util.List<String> showcaseListRows() { var out = new ArrayList<String>(); for (Row r : list.rows) out.add(r.text.trim()); return out; }
    public int showcaseListScrollMax() { return Math.max(0, list.rows.size() * ROW - list.h); }
    public int showcaseListScroll(int px) { list.scroll = px; list.clamp(); return list.scroll; }
    public boolean showcaseDetailsShown() { return showDetails; }
    public boolean showcaseLayersOpen() { return layersOpen; }
    public boolean showcaseClickMapCentre() { return mouseClicked(view.viewX() + view.viewWidth() * 0.6, view.viewY() + view.viewHeight() * 0.8, 0); }
    public boolean showcasePanning() { return panning; }
    public boolean showcaseCompanyExpanded(String operatorId) { return expanded.contains("op:" + operatorId); }
    /** Showcase: true when nothing is selected or the selection is visible under the current country scope. */
    public boolean showcaseSelectionInScope() {
        if (selKind.isEmpty() || selKind.equals("audit")) return true;
        if (selKind.equals("operator")) { var o = operator(selId); return o != null && inScope(o); }
        var a = asset(selKind, selId); return a != null && assetInScope(a);
    }
    public String showcaseSelection() { return selKind + ":" + selId; }
    public void showcaseMapView(boolean map) { showDetails = !map; rebuild(); }
    public void showcaseTab(String t) { tab = t; insp.scroll = 0; rebuild(); }
    public void showcaseCountryMenu(boolean open) { layersOpen = false; if (countryBox != null) countryBox.setOpen(open); countryOpen = open; rebuild(); }
    public boolean showcaseCountryMenuOpen() { return countryBox != null && countryBox.isOpen(); }
    public int showcaseCountryMenuItems() { return countryBox != null && countryBox.isOpen() ? countryBox.size() : 0; }
    /** Showcase: a real mouse click on the nth entry of the open country menu; false when there is no such entry. */
    public boolean showcaseClickCountryItem(int n) { return countryBox != null && countryBox.clickOption(n, height); }
    public String showcaseCountryScope() { return countryScope; }
    public boolean showcaseEscape() { return keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0); }
    /** Showcase (#148): the bottom edge of the country selector, or -1 when it is not shown, and the top edge of the company list. */
    public int showcaseSelectorBottom() { for (var w : children()) if (w instanceof Button b && b.getMessage().getString().startsWith("Country:")) return b.getY() + b.getHeight(); return -1; }
    public int showcaseListTop() { return list.y; }
    public void showcaseCountry(String c) { countryScope = c; reconcileSelection(); list.scroll = 0; rebuild(); }
    /** Showcase (#126): the company form's country dropdown, driven from outside the package. The form is whatever screen is open. */
    public static final class FormProbe {
        private final CompanyForm f;
        private FormProbe(CompanyForm f) { this.f = f; }
        public static FormProbe of(net.minecraft.client.gui.screens.Screen s) { return s instanceof CompanyForm f ? new FormProbe(f) : null; }
        public boolean hasBox() { return f.showcaseHasCountryBox(); }
        public void toggle() { f.showcaseToggleCountryBox(); }
        public boolean open() { return f.showcaseCountryBoxOpen(); }
        public int size() { return f.showcaseCountryBoxSize(); }
        public int choice() { return f.showcaseCountryBoxChoice(); }
        public boolean click(int n) { return f.showcaseClickCountryOption(n); }
        public boolean escape() { return f.showcaseEscapeKey(); }
        public void found(String name) { f.showcaseFound(name); }
    }
    /** The ids of the companies this viewer can see, so a new company's generated id can be made unique. */
    java.util.Set<String> companyIds() { var out = new java.util.HashSet<String>(); for (JsonElement e : arr(snap, "operators")) out.add(s(e.getAsJsonObject(), "id")); return out; }
    public void showcaseOpenCompanyForm() { minecraft.setScreen(new CompanyForm(this, null)); }

    private boolean frozen;   // showcase only: ignore the server's replies so a staged snapshot is not replaced under a test
    public void showcaseFreeze(boolean on) { frozen = on; }
    public void showcaseUpdate(JsonObject reply) { applyReply(reply); }
    public void update(JsonObject reply) { if (!frozen) applyReply(reply); }
    private void applyReply(JsonObject reply) {
        boolean firstSnapshot = !snap.has("operators");
        if (reply.has("error")) { message = Jx.str(reply, "error"); messageOk = false; messageTick = tick; if (reply.has("rid")) pendingTargets.remove(Jx.str(reply, "rid")); }
        if (reply.has("snapshot")) snap = reply.getAsJsonObject("snapshot");
        if (firstSnapshot && snap.has("operators") && arr(snap, "operators").size() == 0 && !wide) showDetails = true;   // the map is empty; the checklist is the thing to read
        if (selKind.isEmpty() && snap.has("scope")) { selKind = "operator"; selId = Jx.str(snap, "scope"); curOperator = selId; }
        if (reply.has("result")) {
            String text = Jx.str(reply.getAsJsonObject("result"), "message");
            String target = reply.has("rid") ? pendingTargets.remove(Jx.str(reply, "rid")) : null;
            if (reply.getAsJsonObject("result").has("connections")) {
                var plan = new java.util.ArrayList<String>();
                for (JsonElement ce : reply.getAsJsonObject("result").getAsJsonArray("connections")) plan.add(ce.getAsString());
                connectionPlans.put(Jx.str(reply.getAsJsonObject("result"), "station"), plan);
            }
            JsonObject realRequest = reply.has("rid") ? previews.remove(Jx.str(reply, "rid")) : null;
            if (realRequest != null && Jx.bool(reply.getAsJsonObject("result"), "ok")) {
                // the server says what the claim would do; the player decides with that in front of them
                String shown = text; JsonObject toSend = realRequest;
                confirm("Claim these?", shown, () -> send(toSend));
                text = null;   // asked, not reported
            }
            // a reply about something that is no longer selected says what it was about, instead of reading as if it concerned the current selection
            if (text != null && target != null && !target.isEmpty() && !target.startsWith(selKind + ":" + selId + "|")) text = target.substring(target.indexOf('|') + 1) + ": " + text;
            if (text != null) { message = text; messageOk = Jx.bool(reply.getAsJsonObject("result"), "ok"); messageTick = tick; }
        }
        if (!autoExpanded && snap.has("operators")) { autoExpanded = true; var os = arr(snap, "operators"); if (os.size() <= 3) for (JsonElement e : os) expanded.add("op:" + s(e.getAsJsonObject(), "id")); }
        if (initialised) rebuild();
    }

    void send(JsonObject o) {
        o.addProperty("adminView", adminView);
        if (!"refresh".equals(Jx.str(o, "type"))) {
            // remember what this action is about; the reply may arrive after the player has selected something else
            String rid = String.valueOf(++ridSeq);
            var t = o.has("hex") ? asset(Jx.str(o, "kind").isEmpty() ? selKind : Jx.str(o, "kind"), Jx.str(o, "hex")) : asset(selKind, selId);
            String name = t != null && t.has("name") ? Jx.str(t, "name") : "";
            pendingTargets.put(rid, selKind + ":" + selId + "|" + name);
            o.addProperty("rid", rid);
            if (pendingTargets.size() > 64) pendingTargets.keySet().remove(pendingTargets.keySet().iterator().next());
            if (!messageOk) { message = ""; }   // an error stays until the next action is tried
        }
        DashboardNet.CHANNEL.sendToServer(new DashboardNet.Msg(pos, o.toString()));
    }
    /** Sends a dry run of a bulk action; the server's answer (what would be claimed, what skipped) is shown in a confirmation, and only Yes sends the real request. */
    private void previewThenSend(JsonObject real) {
        var dry = real.deepCopy(); dry.addProperty("dryRun", true);
        send(dry);
        previews.put(Jx.str(dry, "rid"), real);
    }
    private JsonObject req(String type) { JsonObject o = new JsonObject(); o.addProperty("type", type); return o; }

    // ---- snapshot access ------------------------------------------------------------------------------------------------------------------

    private boolean admin() { return snap.has("canAdminister") && Jx.bool(snap, "canAdminister"); }
    private boolean canFound() { return snap.has("canCreate") && Jx.bool(snap, "canCreate"); }
    private boolean canClaim() { return snap.has("canClaim") && Jx.bool(snap, "canClaim"); }
    private boolean isServerAdmin() { return snap.has("serverAdmin") && Jx.bool(snap, "serverAdmin"); }
    /** A server admin sees only their own companies until they ask for every one; remembered between visits. */
    private static boolean adminView = AdminViewPref.load();
    private JsonArray arr(JsonObject o, String k) { return o != null && o.has(k) ? o.getAsJsonArray(k) : new JsonArray(); }
    private JsonObject operator(String id) { for (JsonElement e : arr(snap, "operators")) if (Jx.str(e.getAsJsonObject(), "id").equals(id)) return e.getAsJsonObject(); return null; }
    private int requestHours = 720;   // how long a platform-access request asks for; 0 = until withdrawn
    private static int nextAccessHours(int h) { return switch (h) { case 24 -> 168; case 168 -> 720; case 720 -> 2160; case 2160 -> 0; default -> 24; }; }
    private static String accessLength(int h) { return h == 0 ? "until revoked" : h < 168 ? "1 day" : h == 168 ? "7 days" : h == 720 ? "30 days" : "90 days"; }

    /** What the viewer's company already has at a station: an active agreement or a pending request, or null when it has neither. */
    private String accessNote(JsonObject company, String stationHex) {
        for (JsonElement e : arr(snap, "agreements")) {
            var g = e.getAsJsonObject();
            if (s(g, "grantee").equals(s(company, "id")) && s(g, "stationHex").equals(stationHex) && s(g, "state").equals("active")) {
                long left = g.has("leftMillis") ? g.get("leftMillis").getAsLong() : -1;
                return s(company, "name") + " can stop here" + (left < 0 ? "." : " (" + Math.max(1, left / 86_400_000L) + " days left).");
            }
        }
        for (JsonElement e : arr(company, "requestsOut")) if (s(e.getAsJsonObject(), "station").equals(stationHex)) return s(company, "name") + " has asked " + s(e.getAsJsonObject(), "who") + ". Waiting for an answer.";
        return null;
    }

    private JsonObject asset(String kind, String hex) {
        if (kind.equals("route")) { for (JsonElement e : arr(snap.has("map") ? snap.getAsJsonObject("map") : null, "routes")) if (s(e.getAsJsonObject(), "hex").equals(hex)) return e.getAsJsonObject(); return null; }
        for (JsonElement e : arr(snap.has("map") ? snap.getAsJsonObject("map") : null, "assets")) { var a = e.getAsJsonObject(); if (Jx.str(a, "kind").equals(kind) && Jx.str(a, "hex").equals(hex)) return a; } return null; }
    private JsonObject stationJson(String hex) {
        for (JsonElement oe : arr(snap, "operators")) for (JsonElement e : arr(oe.getAsJsonObject(), "stations")) if (s(e.getAsJsonObject(), "hex").equals(hex)) return e.getAsJsonObject();
        var un = snap.has("unassigned") ? snap.getAsJsonObject("unassigned") : new JsonObject();
        for (JsonElement e : arr(un, "stations")) if (s(e.getAsJsonObject(), "hex").equals(hex)) return e.getAsJsonObject();
        return null;
    }

    private JsonObject depotJson(String hex) {
        for (JsonElement o : arr(snap, "operators")) for (JsonElement d : arr(o.getAsJsonObject(), "depots")) if (Jx.str(d.getAsJsonObject(), "hex").equals(hex)) return d.getAsJsonObject();
        for (JsonElement d : arr(snap, "visiting")) if (Jx.str(d.getAsJsonObject(), "hex").equals(hex)) return d.getAsJsonObject();
        return null;
    }
    private static String nm(String raw) { return MtrNames.first(raw); }
    private static String s(JsonObject o, String k) { return Jx.str(o, k); }
    private boolean matches(String name) { String q = search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT); return q.isEmpty() || name.toLowerCase(Locale.ROOT).contains(q); }

    // ---- layout ---------------------------------------------------------------------------------------------------------------------------

    @Override protected void init() {
        initialised = true;
        wide = width >= 520;
        int sideW = Math.max(110, Math.min(180, width * 28 / 100));
        int rightW = wide ? Math.max(150, Math.min(220, width * 26 / 100)) : 0;
        search = new EditBox(font, MARGIN, TOP, sideW, 18, Component.literal("Search"));
        String hint = "Search companies, depots, stations";
        if (font.width(hint) > sideW - 12) hint = "Search companies, stations";
        if (font.width(hint) > sideW - 12) hint = "Search";
        search.setHint(Component.literal(hint).withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        search.setResponder(t -> { list.scroll = 0; rebuild(); });
        list.x = MARGIN + 2; list.w = sideW - 6;
        placeList();
        mapX = MARGIN + sideW + MARGIN;
        mapW = (wide ? width - MARGIN - rightW - MARGIN : width - MARGIN) - mapX;
        mapY = TOP; mapH = height - BOTTOM - 6 - TOP;
        view.setViewport(mapX, mapY, Math.max(40, mapW), mapH);
        insp.y = TOP + 2; insp.h = height - BOTTOM - 6 - TOP - 2;
        if (wide) { insp.x = width - MARGIN - rightW + 2; insp.w = Math.max(0, rightW - 8); }
        else { insp.x = mapX + 2; insp.w = Math.max(0, mapW - 8); }
        rebuild();
    }

    @Override public void tick() {
        if (++tick % REFRESH_TICKS == 0) send(req("refresh"));
        if (messageOk && !message.isEmpty() && tick - messageTick > SUCCESS_MESSAGE_TICKS) message = "";
        else if (!messageOk && !message.isEmpty() && tick - messageTick > ERROR_MESSAGE_TICKS) message = "";
        if (showTerrain && snap.has("dimension") && (wide || !showDetails)) terrain.tick(view, s(snap, "dimension"));
    }

    @Override public void removed() { terrain.close(); }
    @Override public boolean isPauseScreen() { return false; }

    private Button btn(Row r, String label, int w, Button.OnPress p) {
        Button b = Button.builder(Component.literal(label), p).bounds(0, 0, w, 14).build();
        r.buttons.add(b); addRenderableWidget(b); return b;
    }

    /** Icon-only button: a drawn cross (remove). Tooltip is the caller's job; the narration is the label. */
    private Button crossBtn(Row r, String narration, Button.OnPress p) {
        Button b = new Button(0, 0, 16, 14, Component.literal(narration), p, java.util.function.Supplier::get) {
            @Override protected void renderScrollingString(GuiGraphics g, net.minecraft.client.gui.Font f, int inset, int colour) {}
            @Override public void renderWidget(GuiGraphics g, int mx, int my, float pt) { super.renderWidget(g, mx, my, pt); int cx = getX() + 4, cy = getY() + 3; int c = isHoveredOrFocused() ? 0xFFFF5555 : 0xFFFFFFFF; for (int i = 0; i < 8; i++) { g.fill(cx + i, cy + i, cx + i + 1, cy + i + 1, c); g.fill(cx + 7 - i, cy + i, cx + 8 - i, cy + i + 1, c); } }
        };
        r.buttons.add(b); addRenderableWidget(b); return b;
    }

    private Row add(Pane p, String text, int colour) { Row r = new Row(text, colour, -1, null, false, false); p.rows.add(r); return r; }
    private Row head(Pane p, String text) { Row r = new Row(text.toUpperCase(Locale.ROOT), Palette.TEXT_DIM, -1, null, false, true); p.rows.add(r); return r; }

    /** The list starts below the country selector when there is one. The selector appears when a refresh brings a second country, long after init(), so this runs on every rebuild. */
    private void placeList() {
        int selector = scopes().size() > 1 ? 22 : 0;
        list.y = TOP + 24 + selector;
        list.h = Math.max(ROW, height - BOTTOM - 6 - list.y - 24);
    }

    private void rebuild() {
        placeList();
        clearWidgets();
        list.rows.clear(); insp.rows.clear();
        addRenderableWidget(search);
        if (scopes().size() > 1) {
            var sc = scopes();
            var names = new ArrayList<String>(); int cur = 0;
            for (int i = 0; i < sc.size(); i++) { names.add(sc.get(i)[1]); if (sc.get(i)[0].equals(countryScope)) cur = i; }
            if (countryBox != null && countryBox.isOpen()) countryOpen = true;
            countryBox = new Dropdown(MARGIN, TOP + 22, list.w + 4, 18, "Country: ", names, cur, i -> { countryScope = sc.get(i)[0]; countryOpen = false; reconcileSelection(); list.scroll = 0; rebuild(); });
            countryBox.setTooltip(Tooltip.create(Component.literal("Only countries you may administer are offered. Your own companies are always under My companies.")));
            addRenderableWidget(countryBox);
            if (countryOpen) countryBox.setOpen(true);
        } else { countryOpen = false; countryBox = null; }
        if (!snap.has("operators")) { layoutAll(); return; }
        buildList();
        if (wide || showDetails) buildInspector();
        // map controls
        if (!wide) { final boolean back = showDetails; var tog = new Button(width - MARGIN - 64, 3, 60, 16, Component.literal(back ? "Map" : "Details"), b -> { showDetails = !showDetails; rebuild(); }, java.util.function.Supplier::get) {
            @Override public void renderWidget(GuiGraphics g, int mx, int my, float pt) { super.renderWidget(g, mx, my, pt); if (back) drawChevron(g, getX() + 5, getY() + 4, -1, 0xFFFFFFFF); else drawChevron(g, getX() + getWidth() - 10, getY() + 4, 1, 0xFFFFFFFF); }
        }; addRenderableWidget(tog); }
        boolean showMap = wide || !showDetails, tight = mapW < 270;
        int uw = font.width("Unassigned") + 12, cw = 26;
        int lw = font.width("Layers") + 8 + 8 + 7 + 8;   // 8 px before the label, 8 between label and arrow, the 7 px arrow, 8 after: as wide as its content needs
        int ux = mapX + 4 + lw + 4;
        int bx = mapX + Math.max(40, mapW) - 20;
        if (showMap) addRenderableWidget(Button.builder(Component.literal("+"), b -> view.zoomAt(mapX + mapW / 2.0, mapY + mapH / 2.0, 1.5)).bounds(bx, mapY + 4, 16, 16).tooltip(Tooltip.create(Component.literal("Zoom in"))).build());
        if (showMap) addRenderableWidget(Button.builder(Component.literal("-"), b -> view.zoomAt(mapX + mapW / 2.0, mapY + mapH / 2.0, 1 / 1.5)).bounds(bx, mapY + 22, 16, 16).tooltip(Tooltip.create(Component.literal("Zoom out"))).build());
        if (showMap) addRenderableWidget(Button.builder(Component.literal("Me"), b -> centreMe()).bounds(bx - cw - 4, mapY + 4, cw, 16).tooltip(Tooltip.create(Component.literal("Centre the map on you"))).build());
        if (showMap) addRenderableWidget(Button.builder(Component.literal("Unassigned").withStyle(unassignedOnly ? net.minecraft.ChatFormatting.YELLOW : net.minecraft.ChatFormatting.WHITE), b -> { unassignedOnly = !unassignedOnly; rebuild(); }).bounds(ux, mapY + 4, uw, 16).tooltip(Tooltip.create(Component.literal("Show only depots and stations nobody owns yet"))).build());
        if (showMap) addRenderableWidget(Button.builder(Component.literal("Fit"), b -> fit()).bounds(ux + uw + 4, mapY + 4, 30, 16).tooltip(Tooltip.create(Component.literal("Zoom to show every depot and station"))).build());
        if (showMap) {
            var layersBtn = new Button(mapX + 4, mapY + 4, lw, 16, Component.literal("Layers"), b -> { layersOpen = !layersOpen; countryOpen = false; if (countryBox != null) countryBox.close(); rebuild(); }, java.util.function.Supplier::get) {
                // label left-aligned with padding, disclosure triangle right-aligned with its own gap: the two never touch
                @Override protected void renderScrollingString(GuiGraphics g, net.minecraft.client.gui.Font f, int inset, int colour) { g.drawString(f, getMessage(), getX() + 8, getY() + (getHeight() - 8) / 2, colour); }
                @Override public void renderWidget(GuiGraphics g, int mx, int my, float pt) { super.renderWidget(g, mx, my, pt); drawArrow(g, getX() + getWidth() - 15, getY() + (getHeight() - 8) / 2, layersOpen, 0xFFFFFFFF); }
            };
            layersBtn.setTooltip(Tooltip.create(Component.literal("Choose what the map shows")));
            addRenderableWidget(layersBtn);
            if (layersOpen) {
                int n = bl() ? 5 : 4;
                String[] names = {"Terrain", "Tracks", "Grid", "Names", "Borders"};
                String[] tips = {"The ground as your client has loaded it. Nothing is requested from the server.", "MTR's real route geometry", "Coordinate grid with axis labels", "Station and depot names", "BorderLink country borders"};
                boolean[] on = {showTerrain, showTracks, showGrid, showNames, showBorders};
                for (int i = 0; i < n; i++) {
                    final int k = i;
                    final boolean isOn = on[i];
                    var item = new Button(mapX + 4, mapY + 22 + i * 15, 84, 14, Component.literal(names[i]), b -> { switch (k) { case 0 -> showTerrain = !showTerrain; case 1 -> showTracks = !showTracks; case 2 -> showGrid = !showGrid; case 3 -> showNames = !showNames; default -> showBorders = !showBorders; } rebuild(); }, java.util.function.Supplier::get) {
                        @Override public void renderWidget(GuiGraphics g, int mx, int my, float pt) { super.renderWidget(g, mx, my, pt); drawCheckbox(g, getX() + 4, getY() + 3, isOn); }
                    };
                    item.setTooltip(Tooltip.create(Component.literal(tips[i])));
                    addRenderableWidget(item);
                }
            }
        }
        int bw = Math.max(54, Math.min(80, width / 8));
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose()).bounds(width - MARGIN - bw, height - BOTTOM, bw, 20).build());
        if (isServerAdmin() && snap.has("adminView")) addRenderableWidget(Button.builder(Component.literal(adminView ? "Admin view: on" : "Admin view: off").withStyle(adminView ? net.minecraft.ChatFormatting.YELLOW : net.minecraft.ChatFormatting.WHITE), b -> { adminView = !adminView; AdminViewPref.save(adminView); curOperator = null; selKind = ""; selId = ""; send(req("refresh")); }).bounds(width - MARGIN - bw - 4 - 110, height - BOTTOM, 110, 20).tooltip(Tooltip.create(Component.literal(adminView ? "Showing every company. Press to see only your own." : "Showing only your own companies. Press to see every company as a server admin."))).build());
        if (canFound()) addRenderableWidget(Button.builder(Component.literal("Found a company"), b -> minecraft.setScreen(new CompanyForm(this, null))).bounds(MARGIN, list.y + list.h + 4, list.w + 4, 20).build());
        if (!framed && snap.has("map")) { framed = true; fit(); }
        layoutAll();
    }

    private void layoutAll() { list.place(); insp.place(); }

    // ---- company and asset tree -----------------------------------------------------------------------------------------------------------
    // Expansion, scope and search live in fields, keyed by stable ids, so a server refresh rebuilds the rows without losing the player's place.

    private final java.util.Set<String> expanded = new java.util.HashSet<>();
    private String countryScope = "";   // "" all you may see, "@mine" operators you belong to, "@none" no country, "@intl" companies with an international route (only those routes), else a BorderLink country id

    private boolean searching() { return search != null && !search.getValue().trim().isEmpty(); }

    /** After the country scope changes, drop a selection the new scope hides, so the inspector, the list and the map never disagree about what is selected. */
    public void reconcileSelection() {
        if (selKind.isEmpty() || selKind.equals("audit")) return;
        boolean visible;
        if (selKind.equals("operator")) { var o = operator(selId); visible = o != null && inScope(o); }
        else { var a = asset(selKind, selId); visible = a != null && assetInScope(a); }
        if (!visible) { selKind = ""; selId = ""; insp.scroll = 0; }
    }

    private boolean inScope(JsonObject o) {
        return switch (countryScope) {
            case "" -> true;
            case "@mine" -> !s(o, "role").equals("SERVER_ADMIN");
            case "@none" -> s(o, "country").isEmpty();
            case "@intl" -> hasInternational(o);
            default -> s(o, "country").equals(countryScope);
        };
    }

    /** The country scope narrows the map as it does the list: foreign companies and, under a country, unowned assets are not drawn. */
    /** The one rule for what the map shows: drawing, clicking, labelling and Fit all use it, so what you can click is what you can see. */
    private boolean assetShown(JsonObject a) {
        if (!hasBox(a)) return false;
        if (unassignedOnly && (a.has("owner") || a.has("taken"))) return false;
        return assetInScope(a);
    }

    private boolean assetInScope(JsonObject a) {
        if (countryScope.isEmpty()) return true;
        if (!a.has("owner")) return countryScope.equals("@none");
        var o = operator(s(a, "owner"));
        return o != null && inScope(o);
    }

    /** The track lines the map draws: each is a route, and it follows the same country scope as the route it draws (a line with no route in the snapshot is not drawn under a country). */
    private List<JsonObject> visibleLines() {
        var out = new ArrayList<JsonObject>();
        if (!snap.has("map")) return out;
        var map = snap.getAsJsonObject("map");
        var routes = new java.util.HashMap<String, JsonObject>();
        for (JsonElement e : arr(map, "routes")) { var r = e.getAsJsonObject(); routes.put(s(r, "hex"), r); }
        for (JsonElement e : arr(map, "lines")) {
            var l = e.getAsJsonObject();
            if (countryScope.isEmpty()) { out.add(l); continue; }
            var r = routes.get(s(l, "route"));
            if (r == null || !assetInScope(r)) continue;
            if (countryScope.equals("@intl") && !s(r, "scope").equals("international")) continue;
            out.add(l);
        }
        return out;
    }

    private boolean hasInternational(JsonObject o) { for (JsonElement r : arr(o, "routes")) if (s(r.getAsJsonObject(), "scope").equals("international")) return true; return false; }

    private boolean bl() { return snap.has("borderlink") && Jx.bool(snap.getAsJsonObject("borderlink"), "available"); }

    /** Scope choices: everything, my own companies, each country the viewer may see, and standalone ones. Only offered when it would change anything. */
    private List<String[]> scopes() {
        List<String[]> out = new ArrayList<>();
        out.add(new String[]{"", "All"});
        if (!bl()) { countryScope = ""; return out; }   // countries come from BorderLink: without it there is nothing to choose between, so no selector is drawn
        boolean member = false, standalone = false;
        for (JsonElement e : arr(snap, "operators")) { var o = e.getAsJsonObject(); if (!s(o, "role").equals("SERVER_ADMIN")) member = true; if (s(o, "country").isEmpty()) standalone = true; }
        if (member) out.add(new String[]{"@mine", "My companies"});
        if (bl()) {
            for (JsonElement e : arr(snap.getAsJsonObject("borderlink"), "countries")) out.add(new String[]{s(e.getAsJsonObject(), "id"), s(e.getAsJsonObject(), "name")});
            if (standalone) out.add(new String[]{"@none", "No country"});
            for (JsonElement e : arr(snap, "operators")) if (hasInternational(e.getAsJsonObject())) { out.add(new String[]{"@intl", "International services"}); break; }
        }
        return out;
    }

    private String scopeLabel() { for (String[] sc : scopes()) if (sc[0].equals(countryScope)) return sc[1]; return "All"; }

    private void toggle(String key) { if (!expanded.remove(key)) expanded.add(key); rebuild(); }

    private Row branch(String key, String label, int swatch, Runnable select, boolean selected, int depth) {
        boolean open = expanded.contains(key) || searching();
        Row r = new Row(label, Palette.TEXT, swatch, () -> { if (select != null) select.run(); else toggle(key); }, selected, false);
        r.arrow(open ? 2 : 1, depth * 8);
        if (select != null) r.toggle(() -> toggle(key));
        list.rows.add(r);
        return r;
    }

    /** On narrow screens the map and the inspector take turns in the same space. Only a map that is on screen may take clicks, drags and the wheel. */
    private boolean mapShown() { return wide || !showDetails; }

    /** The companies the viewer may act for, the one they are currently working in first. Every ownership action offers each of these by name instead of silently using one. */
    private List<JsonObject> actingCompanies() {
        var out = new ArrayList<JsonObject>();
        for (JsonElement e : arr(snap, "operators")) { var o = e.getAsJsonObject(); if (Jx.bool(o, "canManage")) out.add(o); }
        out.sort((x, y) -> Boolean.compare(!s(y, "id").equals(curOperator), !s(x, "id").equals(curOperator)));
        return out;
    }

    private String forLabel(String verb, JsonObject co) { return ellipsis(verb + " for " + s(co, "name"), Math.min(insp.w - 6, 190) - 8); }

    private boolean mine(JsonObject o) { return !s(o, "role").equals("SERVER_ADMIN"); }

    private void buildList() {
        int shown = 0;
        String lastHead = "";
        if (isServerAdmin() && adminView) add(list, "Admin view: all", Palette.WARN);
        if (isServerAdmin() && snap.has("enforceApprovals")) {
            boolean on = Jx.bool(snap, "enforceApprovals");
            Row er = add(list, "", 0);
            tip(btn(er, on ? "Enforce approvals: on" : "Enforce approvals: off", Math.min(list.w - 6, 150), b -> { var q = req("enforce_approvals"); q.addProperty("on", !on); send(q); }),
                    "With BorderLink: international routes do not run until every country they pass through has approved them. Applies to depots that run that one route.");
        }
        if (isServerAdmin() && snap.has("publicAnnouncements")) {
            boolean on = Jx.bool(snap, "publicAnnouncements");
            Row ar = add(list, "", 0);
            tip(btn(ar, on ? "Public announcements: on" : "Public announcements: off", Math.min(list.w - 6, 150), b -> { var q = req("announce"); q.addProperty("on", !on); send(q); }),
                    "Tell every player in the dimension about confirmed cancellations, holds and late departures. Staff always get operational notices.");
        }
        var mineOps = new ArrayList<JsonObject>();
        for (JsonElement e : arr(snap, "operators")) if (mine(e.getAsJsonObject())) mineOps.add(e.getAsJsonObject());
        if (mineOps.size() > 1 && curOperator != null && operator(curOperator) != null && mine(operator(curOperator))) add(list, "Acting as " + s(operator(curOperator), "name"), Palette.TEXT_DIM);
        var ordered = new ArrayList<JsonObject>(mineOps);
        for (JsonElement e : arr(snap, "operators")) if (!mine(e.getAsJsonObject())) ordered.add(e.getAsJsonObject());
        for (var o : ordered) {
            if (!inScope(o)) continue;
            String id = s(o, "id"), name = s(o, "name"), opKey = "op:" + id;
            int colour = ji(o, "colour");
            boolean nameHit = matches(name) || matches(id);
            List<JsonObject>[] groups = groupsOf(o);
            boolean anyHit = false;
            for (var g : groups) for (var a : g) if (matches(s(a, "name"))) anyHit = true;
            if (searching() && !nameHit && !anyHit) continue;
            String h = mine(o) ? "My companies" : "Other companies";
            if (!h.equals(lastHead)) { head(list, h); lastHead = h; }
            shown++;
            boolean open = expanded.contains(opKey) || searching();
            Row r = new Row(name, Palette.TEXT, colour, () -> selectOperator(id, false), selKind.equals("operator") && selId.equals(id), false);
            r.arrow(open ? 2 : 1, 0).toggle(() -> toggle(opKey));
            list.rows.add(r);
            {
                int ns = groups[0].size(), nr = groups[1].size(), nd = groups[2].size();
                String st = ns + (ns == 1 ? " station" : " stations"), rt = nr + (nr == 1 ? " route" : " routes"), dp = nd + (nd == 1 ? " depot" : " depots");
                String ctry = o.has("countryName") ? "  |  " + s(o, "countryName") : "";
                String one = "   " + st + ", " + rt + ", " + dp + ctry;
                for (String ln : wrapLines(one, list.w - 14, "   ")) list.rows.add(new Row(ln, Palette.TEXT_DIM, -1, r.click, r.selected, false));   // as many lines as it takes; nothing is cut off
            }
            if (!open) continue;
            String[] kinds = {"station", "route", "depot"}, titles = {"Stations", "Routes", "Depots"};
            for (int k = 0; k < 3; k++) {
                var all = groups[k];
                if (all.isEmpty()) continue;
                var hits = all.stream().filter(a -> !searching() || nameHit || matches(s(a, "name"))).toList();
                if (hits.isEmpty()) continue;
                String gk = "grp:" + id + ":" + kinds[k];
                boolean gopen = expanded.contains(gk) || searching();
                branch(gk, titles[k], colour, null, false, 1).right((searching() && !nameHit ? hits.size() + "/" : "") + all.size());
                if (gopen) for (var a : hits) assetRow(kinds[k], a, colour, 2);
            }
        }
        if (admin() && snap.has("audit") && matches("Audit log")) {
            head(list, "Admin");
            list.rows.add(new Row("Audit log", Palette.TEXT, -1, () -> { selKind = "audit"; selId = "log"; insp.scroll = 0; if (!wide) showDetails = true; rebuild(); }, selKind.equals("audit"), false));
            shown++;
        }
        if (snap.has("unassigned") && (countryScope.isEmpty() || countryScope.equals("@none"))) {
            var un = snap.getAsJsonObject("unassigned");
            String[] kinds = {"station", "route", "depot"}, titles = {"Stations", "Routes", "Depots"}, keys = {"stations", "routes", "depots"};
            int total = 0; for (String k : keys) total += arr(un, k).size();
            boolean headed = false;
            for (int k = 0; k < 3; k++) {
                var all = arr(un, keys[k]);
                var hits = new ArrayList<JsonObject>();
                for (JsonElement a : all) if (matches(s(a.getAsJsonObject(), "name"))) hits.add(a.getAsJsonObject());
                if (hits.isEmpty()) continue;
                if (!headed) { head(list, "Unassigned").right(String.valueOf(total)); headed = true; }
                String gk = "un:" + kinds[k];
                boolean gopen = expanded.contains(gk) || searching();
                branch(gk, titles[k], -2 & 0xFFFFFF, null, false, 0).right((searching() ? hits.size() + "/" : "") + all.size());
                if (gopen) for (var a : hits) assetRow(kinds[k], a, -2, 1);
                shown += hits.size();
            }
        }
        if (list.rows.isEmpty()) add(list, searching() ? "No matches." : admin() ? "Nothing yet." : "No companies yet.", Palette.TEXT_DIM);
    }

    @SuppressWarnings("unchecked")
    private List<JsonObject>[] groupsOf(JsonObject o) {
        List<JsonObject>[] g = new List[3];
        String[] keys = {"stations", "routes", "depots"};
        for (int i = 0; i < 3; i++) { g[i] = new ArrayList<>(); for (JsonElement e : arr(o, keys[i])) { var j = e.getAsJsonObject(); if (countryScope.equals("@intl") && !(i == 1 && s(j, "scope").equals("international"))) continue; g[i].add(j); } }
        return g;
    }

    private void assetRow(String kind, JsonObject a, int colour, int depth) {
        String hex = s(a, "hex"), name = s(a, "name");
        list.rows.add(new Row("  ".repeat(depth) + nm(name), colour == -2 ? Palette.TEXT_DIM : Palette.TEXT, colour == -2 ? Palette.UNOWNED & 0xFFFFFF : colour, () -> selectAsset(kind, hex), selKind.equals(kind) && selId.equals(hex), false));
        if (kind.equals("station") && selKind.equals("station") && selId.equals(hex)) {   // the selected station opens into its real platforms
            var sj = stationJson(hex);
            if (sj != null) for (JsonElement pe : arr(sj, "platforms")) add(list, "  ".repeat(depth + 1) + "Platform " + s(pe.getAsJsonObject(), "name"), Palette.TEXT_DIM);
        }
    }

    private void selectOperator(String id) { selectOperator(id, true); }
    private void selectOperator(String id, boolean switchView) {
        selKind = "operator"; selId = id; curOperator = id; insp.scroll = 0; if (!wide && switchView) showDetails = true;
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        if (snap.has("map")) for (JsonElement e : arr(snap.getAsJsonObject("map"), "assets")) { var a = e.getAsJsonObject(); if (id.equals(s(a, "owner"))) grow(b, a); }
        if (b[0] <= b[2]) { view.fit(b[0], b[1], b[2], b[3], 60); if (view.scale() > 2) view.setScale(2); }
        rebuild();
    }
    private static int ji(JsonObject o, String k) { return Jx.i(o, k); }
    private static long jl(JsonObject o, String k) { return Jx.l(o, k); }
    private static int num(JsonElement e) { return Jx.num(e); }
    private static boolean hasBox(JsonObject a) { return Jx.hasBox(a); }

    private static void grow(double[] b, JsonObject a) { b[0] = Math.min(b[0], ji(a, "minX")); b[1] = Math.min(b[1], ji(a, "minZ")); b[2] = Math.max(b[2], ji(a, "maxX")); b[3] = Math.max(b[3], ji(a, "maxZ")); }
    private final java.util.Map<String, java.util.List<String>> connectionPlans = new java.util.HashMap<>();   // station hex -> the catchable connections the server last reported
    private String linkFrom = "";      // a station waiting to be linked: the next station the player selects is the other end
    private int linkSeconds = 60;
    private static final int[] WALK_CHOICES = {30, 60, 120, 180, 300, 600};

    private void selectAsset(String kind, String hex) {
        if (!linkFrom.isEmpty() && kind.equals("station") && !hex.equals(linkFrom)) {
            // the player chose the other end of a walking link: ask the server, then stay on the station they started from
            var q = req("interchange_add"); q.addProperty("a", linkFrom); q.addProperty("b", hex); q.addProperty("seconds", linkSeconds);
            String from = linkFrom; linkFrom = "";
            send(q);
            kind = "station"; hex = from;
        } else if (!linkFrom.isEmpty() && !kind.equals("station")) linkFrom = "";
        if (messageOk && !(kind.equals(selKind) && hex.equals(selId))) message = "";   // a success belongs to what it was about
        selKind = kind; selId = hex; insp.scroll = 0; if (!wide) showDetails = true;
        var a = asset(kind, hex);
        if (a != null && a.has("owner")) curOperator = s(a, "owner");
        if (a != null && hasBox(a)) view.centreOn((ji(a, "minX") + ji(a, "maxX")) / 2.0, (ji(a, "minZ") + ji(a, "maxZ")) / 2.0);
        rebuild();
    }

    // ---- inspector ------------------------------------------------------------------------------------------------------------------------

    /** The server-wide audit trail, newest first. Server administrators only; the server sends nothing to anyone else. */
    private void auditInspector() {
        head(insp, "Audit log");
        var all = arr(snap, "audit");
        if (all.size() == 0) { note("Nothing has been recorded yet.", Palette.TEXT_DIM); return; }
        var fmt = java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(java.time.ZoneId.systemDefault());
        for (JsonElement e : all) {
            var a = e.getAsJsonObject();
            boolean denied = s(a, "action").equals("denied");
            add(insp, fmt.format(java.time.Instant.ofEpochMilli(a.get("t").getAsLong())) + "  " + s(a, "actor") + "  " + s(a, "action") + "  " + s(a, "detail"), denied ? Palette.WARN : Palette.TEXT);
        }
        note("Latest " + all.size() + " entries, newest first.", Palette.TEXT_DIM);
    }

    private void buildInspector() {
        if (selKind.equals("audit")) { auditInspector(); return; }
        if (selKind.equals("operator")) { var o = operator(selId); if (o != null) { operatorInspector(o); return; } }
        if (!selKind.isEmpty() && !selKind.equals("operator")) { assetInspector(); return; }
        var un = snap.has("unassigned") ? snap.getAsJsonObject("unassigned") : new JsonObject();
        int unclaimed = arr(un, "depots").size() + arr(un, "stations").size() + arr(un, "routes").size();
        boolean setup = (canFound() || canClaim()) && (arr(snap, "operators").size() == 0 || unclaimed > 0 && !hasAnyClaimed());
        if (setup) { head(insp, "Get started"); checklist(); return; }
        if (arr(snap, "operators").size() == 0) {
            head(insp, "Not on a railway company");
            note("Ask an administrator of a company to add you, or ask the server owner. Nothing about other companies is shown here.", Palette.TEXT_DIM);
            return;
        }
        head(insp, "Network");
        int st = 0, rt = 0, dp = 0, running = 0, waiting = 0;
        for (JsonElement e : arr(snap, "operators")) {
            var o = e.getAsJsonObject();
            st += arr(o, "stations").size(); rt += arr(o, "routes").size(); dp += arr(o, "depots").size();
            running += activeServices(o);
            if (Jx.bool(o, "canManage")) waiting += arr(o, "requestsIn").size();
        }
        add(insp, "Companies", Palette.TEXT).right(String.valueOf(arr(snap, "operators").size()));
        add(insp, "Stations", Palette.TEXT).right(String.valueOf(st));
        add(insp, "Routes", Palette.TEXT).right(String.valueOf(rt));
        add(insp, "Depots", Palette.TEXT).right(String.valueOf(dp));
        add(insp, "Running now", running > 0 ? Palette.OK : Palette.TEXT_DIM).right(String.valueOf(running));
        if (unclaimed > 0 && canClaim()) add(insp, "Unclaimed", Palette.WARN).right(String.valueOf(unclaimed));
        if (waiting > 0) add(insp, "Access requests waiting", Palette.WARN).right(String.valueOf(waiting));
    }

    /** The first-run path, step by step, with what is still to do counted from the live snapshot. */
    private boolean hasAnyClaimed() { for (JsonElement e : arr(snap, "operators")) { var o = e.getAsJsonObject(); if (arr(o, "stations").size() + arr(o, "routes").size() + arr(o, "depots").size() > 0) return true; } return false; }

    private void checklist() {
        var un = snap.has("unassigned") ? snap.getAsJsonObject("unassigned") : new JsonObject();
        int companies = arr(snap, "operators").size(), d = arr(un, "depots").size(), st = arr(un, "stations").size(), rt = arr(un, "routes").size();
        int owned = 0; for (JsonElement e : arr(snap, "operators")) { var o = e.getAsJsonObject(); owned += arr(o, "stations").size() + arr(o, "routes").size() + arr(o, "depots").size(); }
        boolean anyAssets = d + st + rt + owned > 0;
        step("Build a railway in MTR", anyAssets);
        step("Found a company", companies > 0);
        if (anyAssets) {
        step(d > 0 ? "Claim depots (" + d + " left)" : "Claim depots", d == 0 && companies > 0);
        step(st > 0 ? "Claim stations (" + st + " left)" : "Claim stations", st == 0 && companies > 0);
        step(rt > 0 ? "Claim routes (" + rt + " left)" : "Claim routes", rt == 0 && companies > 0);
        }
        add(insp, "", 0);
        if (companies > 0) note("Select a grey item on the map, then press the Claim button for your company.", Palette.TEXT_DIM);
    }

    private void step(String text, boolean done) { add(insp, text, done ? Palette.OK : Palette.TEXT).check(done); }

    /** A bound workstation cannot assign anything; it tells the player what is missing and who can fix it. */
    private void setupHint(JsonObject o) {
        note("This company has no depots, stations or routes yet.", Palette.WARN);
        note(canClaim() ? "Select a grey item and press Claim." : "A company administrator claims them.", Palette.TEXT_DIM);
    }

    private String tab = "info";   // info | assets | deals | staff: one inspector, shared selection, the tab is only which part of the company is shown

    private void tabs() {
        String[][] ts = {{"info", "Info"}, {"assets", "Assets"}, {"deals", "Access"}, {"staff", "Staff"}};
        Row r = add(insp, "", 0);
        int[] ws = {32, 38, 42, 34};
        for (int i = 0; i < ts.length; i++) {
            final String key = ts[i][0];
            var b = tip(btn(r, ts[i][1], ws[i], x -> { tab = key; insp.scroll = 0; rebuild(); }), key.equals("info") ? "Summary of the company" : key.equals("assets") ? "Its stations, routes and depots" : key.equals("deals") ? "Who may use whose track and stations" : "Who works for the company");
            if (tab.equals(key)) b.setMessage(Component.literal(ts[i][1]).withStyle(net.minecraft.ChatFormatting.YELLOW));   // the open tab is marked, not greyed out like a disabled button
        }
    }

    private int activeServices(JsonObject o) {
        int n = 0;
        for (JsonElement d : arr(o, "depots")) for (JsonElement t : arr(d.getAsJsonObject(), "trains")) if (!s(t.getAsJsonObject(), "state").equals("parked")) n++;
        return n;
    }

    private void operatorInspector(JsonObject o) {
        String id = s(o, "id");
        boolean manage = Jx.bool(o, "canManage");
        insp.rows.add(new Row(s(o, "name"), Palette.TEXT, ji(o, "colour"), null, false, false));
        // the technical id is shown only where it tells two companies of the same name apart; it is always in the Edit form
        int sameName = 0; for (JsonElement e : arr(snap, "operators")) if (s(e.getAsJsonObject(), "name").equals(s(o, "name"))) sameName++;
        String sub = (sameName > 1 ? s(o, "id") : "") + (o.has("countryName") ? (sameName > 1 ? "  |  " : "") + s(o, "countryName") : "");
        if (!sub.isEmpty()) add(insp, "    " + sub, Palette.TEXT_DIM);
        tabs();
        switch (tab) {
            case "assets" -> operatorAssets(o);
            case "deals" -> operatorDeals(o, id, manage);
            case "staff" -> operatorStaff(o, id, manage);
            default -> operatorInfo(o, id, manage);
        }
    }

    private void operatorInfo(JsonObject o, String id, boolean manage) {
        head(insp, "Summary");
        add(insp, "Stations", Palette.TEXT).right(String.valueOf(arr(o, "stations").size()));
        add(insp, "Routes", Palette.TEXT).right(String.valueOf(arr(o, "routes").size()));
        add(insp, "Depots", Palette.TEXT).right(String.valueOf(arr(o, "depots").size()));
        add(insp, "Staff", Palette.TEXT).right(String.valueOf(arr(o, "staff").size()));
        int running = activeServices(o);
        add(insp, "Running now", running > 0 ? Palette.OK : Palette.TEXT_DIM).right(String.valueOf(running));
        int active = 0; long soonest = Long.MAX_VALUE;
        for (JsonElement e : arr(snap, "agreements")) { var a = e.getAsJsonObject(); if ((s(a, "grantor").equals(id) || s(a, "grantee").equals(id)) && s(a, "state").equals("active")) { active++; long l = jl(a, "leftMillis"); if (l >= 0) soonest = Math.min(soonest, l); } }
        add(insp, soonest < 86_400_000L ? "Access in force (one ends within a day)" : "Access in force", soonest < 86_400_000L ? Palette.WARN : Palette.TEXT).right(String.valueOf(active));
        if (arr(o, "depots").size() + arr(o, "stations").size() + arr(o, "routes").size() == 0) setupHint(o);
        if (manage) {
            Row r = add(insp, "", 0);
            btn(r, "Edit", 40, b -> minecraft.setScreen(new CompanyForm(this, o)));
            btn(r, "Delete", 46, b -> minecraft.setScreen(new ConfirmScreen(yes -> { minecraft.setScreen(this); if (yes) { var q = req("operator_delete"); q.addProperty("operator", id); send(q); selKind = ""; } }, Component.literal("Delete " + s(o, "name") + "?"), Component.literal("Its depots, stations and routes become unassigned again and its agreements and scheduled operations are removed. Trains already running are not stopped."))));
        }
    }

    private void operatorAssets(JsonObject o) {
        String[] keys = {"stations", "routes", "depots"}, titles = {"Stations", "Routes", "Depots"}, kinds = {"station", "route", "depot"};
        for (int k = 0; k < 3; k++) {
            head(insp, titles[k] + " " + arr(o, keys[k]).size());
            if (arr(o, keys[k]).size() == 0) add(insp, "None.", Palette.TEXT_DIM);
            for (JsonElement e : arr(o, keys[k])) { var a = e.getAsJsonObject(); final String kind = kinds[k], hex = s(a, "hex"); insp.rows.add(new Row(s(a, "name"), Palette.TEXT, ji(o, "colour"), () -> selectAsset(kind, hex), false, false)); }
        }
        if (canClaim() && Jx.bool(o, "canManage")) {
            note("Select a grey item to claim it, or take everything.", Palette.TEXT_DIM);
            tip(btn(add(insp, "", 0), forLabel("Claim everything", o), Math.min(insp.w - 6, 190), b -> { var q = req("asset_adopt_all"); q.addProperty("operator", s(o, "id")); previewThenSend(q); }), "Take every depot, station and route nobody owns yet in this dimension");
        }
    }

    private void operatorStaff(JsonObject o, String id, boolean manage) {
        var self = Minecraft.getInstance().player;
        String myUid = self == null ? "" : self.getUUID().toString(), company = s(o, "name");
        for (JsonElement e : arr(o, "staff")) {
            var m = e.getAsJsonObject();
            boolean me = s(m, "uid").equals(myUid), admin = s(m, "role").equals("ADMIN");
            add(insp, s(m, "name") + (me ? " (you)" : "") + " (" + (admin ? "administrator" : "dispatcher") + ")", Palette.TEXT);
            if (!me && !manage || s(m, "uid").isEmpty()) continue;
            Row r = add(insp, "", 0);
            if (me) {
                tip(btn(r, "Leave", 44, b -> confirm("Leave " + company + "?", "You lose access to its dispatch and staff screens. Another administrator stays in charge.", () -> memberAction("member_leave", id, null, null))), "Leave this company");
                continue;
            }
            String toRole = admin ? "dispatcher" : "admin";
            tip(btn(r, admin ? "Make dispatcher" : "Make admin", admin ? 96 : 78, b -> {
                if (admin) confirm("Make " + s(m, "name") + " a dispatcher?", "They can still dispatch but can no longer manage " + company + ".", () -> memberAction("member_set", id, s(m, "uid"), toRole));
                else memberAction("member_set", id, s(m, "uid"), toRole);
            }), admin ? "Take away their administrator rights" : "Let them manage the company");
            tip(btn(r, "Remove", 46, b -> confirm("Remove " + s(m, "name") + " from " + company + "?", "They lose access to it.", () -> memberAction("member_remove", id, s(m, "uid"), null))), "Remove from the company's staff");
        }
        if (manage) btn(add(insp, "", 0), "+ Add player", 80, b -> minecraft.setScreen(new PlayerForm(this, id)));
    }

    private void confirm(String title, String body, Runnable onYes) {
        minecraft.setScreen(new ConfirmScreen(yes -> { minecraft.setScreen(this); if (yes) onYes.run(); }, Component.literal(title), Component.literal(body)));
    }

    private void memberAction(String type, String operator, String uid, String role) {
        var q = req(type); q.addProperty("operator", operator);
        if (uid != null) q.addProperty("uid", uid);
        if (role != null) q.addProperty("role", role);
        send(q);
    }

    private void operatorDeals(JsonObject o, String id, boolean manage) {
        int shown = 0;
        var in = arr(o, "requestsIn");
        if (in.size() > 0) head(insp, "Asking you");
        for (JsonElement e : in) {
            var q = e.getAsJsonObject();
            note(s(q, "who") + " asks for " + ("access to " + s(q, "what")) + (ji(q, "hours") == 0 ? "." : " for " + ji(q, "hours") / 24 + " days."), Palette.TEXT);
            if (manage) {
                Row r = add(insp, "", 0);
                tip(btn(r, "Approve", 52, b -> { var a = req("access_approve"); a.addProperty("id", s(q, "id")); send(a); }), "Give them this access for the time they asked for");
                tip(btn(r, "Decline", 50, b -> { var a = req("access_decline"); a.addProperty("id", s(q, "id")); send(a); }), "Say no. Nothing changes.");
            }
            shown++;
        }
        var out = arr(o, "requestsOut");
        if (out.size() > 0) head(insp, "You asked");
        for (JsonElement e : out) {
            var q = e.getAsJsonObject();
            note("Waiting for " + s(q, "who") + ": " + s(q, "what"), Palette.WARN);
            if (manage) tip(btn(add(insp, "", 0), "Withdraw", 56, b -> { var a = req("access_withdraw"); a.addProperty("id", s(q, "id")); send(a); }), "Take the request back");
            shown++;
        }
        boolean any = false;
        for (JsonElement e : arr(snap, "agreements")) {
            var a = e.getAsJsonObject();
            if (!s(a, "grantor").equals(id) && !s(a, "grantee").equals(id)) continue;
            if (!any) { head(insp, "In force"); any = true; }
            shown++;

            String state = s(a, "state"), until = "";
            long left = jl(a, "leftMillis");
            if (state.equals("active") && left >= 0) until = left < 3_600_000L ? ", " + Math.max(1, left / 60_000L) + " min left" : ", " + left / 3_600_000L + " h left";
            int col = state.equals("active") ? (left >= 0 && left < 86_400_000L ? Palette.WARN : Palette.TEXT) : Palette.TEXT_DIM;
            String sentence = switch (s(a, "kind")) { case "HOLD" -> s(a, "grantor") + " lets " + s(a, "grantee") + "'s staff hold its services at " + s(a, "station"); case "PLATFORM_ACCESS" -> s(a, "grantor") + " lets " + s(a, "grantee") + " use its platforms at " + s(a, "station"); default -> s(a, "grantor") + " and " + s(a, "grantee") + ": " + s(a, "kind"); };
            note(sentence, col);
            Row r = add(insp, state + until, col);
            if (Jx.bool(a, "canRevoke") && state.equals("active")) tip(btn(r, "Revoke", 46, b -> { var q = req("agreement_revoke"); q.addProperty("id", s(a, "id")); send(q); }), "End this agreement now");
        }
        if (shown == 0) note("No access arrangements yet. To use another company's station, select it on the map and press Request access.", Palette.TEXT_DIM);
    }

    private void assetInspector() {
        var a = asset(selKind, selId);
        if (a == null) { add(insp, "That item no longer exists.", Palette.WARN); return; }
        boolean owned = a.has("owner"), taken = a.has("taken");
        head(insp, selKind);
        insp.rows.add(new Row(nm(s(a, "name")), Palette.TEXT, owned ? ji(a, "colour") : Palette.UNOWNED & 0xFFFFFF, null, false, false));
        if (owned) { var ow = operator(s(a, "owner")); add(insp, "Owner: " + (ow == null ? s(a, "owner") : s(ow, "name")), Palette.TEXT_DIM); }
        else if (taken) add(insp, "Owned by another company.", Palette.TEXT_DIM);
        else note("Unassigned: no company owns it yet.", Palette.WARN);
        // A station someone else owns can be asked for by each of the viewer's other companies, whether or not the owner's identity is hidden from them: managing both companies grants neither access to the other's station.
        if ((taken || owned) && selKind.equals("station")) {
            boolean forShown = false;
            for (var rco : actingCompanies()) {
                if (!mine(rco) || s(rco, "id").equals(s(a, "owner"))) continue;
                String have = accessNote(rco, selId);
                if (have != null) { for (String ln : wrapLines(have, insp.w - 8, "")) add(insp, ln, Palette.TEXT_DIM); continue; }
                if (!forShown) {   // one length for the requests below
                    forShown = true;
                    Row fr = add(insp, "For:", Palette.TEXT_DIM);
                    tip(btn(fr, accessLength(requestHours), 80, b -> { requestHours = nextAccessHours(requestHours); rebuild(); }), "How long the access lasts once the owner approves it");
                }
                tip(btn(add(insp, "", 0), forLabel("Request access", rco), Math.min(insp.w - 6, 190), b -> { var q = req("access_request"); q.addProperty("kind", "platform"); q.addProperty("requester", s(rco, "id")); q.addProperty("station", selId); q.addProperty("hours", requestHours); send(q); }),
                        "Ask the owner to let " + s(rco, "name") + "'s trains stop here " + (requestHours == 0 ? "until it is withdrawn" : "for " + accessLength(requestHours)) + ". Nothing changes until they approve.");
            }
        }
        if (selKind.equals("route") && a.has("stops")) {
            head(insp, "Calls at " + arr(a, "stops").size());
            int shown = 0;
            for (JsonElement st : arr(a, "stops")) { if (shown++ >= 12) { add(insp, "...", Palette.TEXT_DIM); break; } add(insp, (shown == 1 ? "From " : "  ") + nm(Jx.text(st)), Palette.TEXT); }
        }
        if (selKind.equals("route") && a.has("scope")) {
            String sc = s(a, "scope"); StringBuilder cs = new StringBuilder();
            for (JsonElement c : arr(a, "countries")) cs.append(cs.length() == 0 ? "" : " > ").append(Jx.text(c));
            if (sc.equals("international")) note("International: " + cs, Palette.TEXT); else if (sc.equals("domestic")) note("Domestic: " + cs, Palette.TEXT_DIM);
            if (a.has("approvals")) {
                head(insp, "Country approvals");
                for (JsonElement e : arr(a, "approvals")) {
                    var ap = e.getAsJsonObject();
                    String st = s(ap, "state");
                    String word = switch (st) { case "APPROVED" -> "approved"; case "REQUESTED" -> "asked, waiting"; case "DENIED" -> "denied"; case "WITHDRAWN" -> "withdrawn"; default -> "not asked"; };
                    for (String ln : wrapLines(s(ap, "country") + ": " + word + (ap.has("reason") ? " (" + s(ap, "reason") + ")" : ""), insp.w - 8, "  ")) add(insp, ln, st.equals("APPROVED") ? Palette.OK : st.equals("DENIED") || st.equals("WITHDRAWN") ? Palette.BAD : Palette.TEXT);
                }
                note(Jx.bool(a, "cleared") ? "Every country has approved this service." : "Not cleared: a service needs every country's approval.", Jx.bool(a, "cleared") ? Palette.TEXT_DIM : Palette.WARN);
                if (!Jx.bool(a, "cleared")) {
                    if (Jx.bool(a, "blocked")) note("Its departures are held back until every country approves.", Palette.BAD);
                    else if (Jx.bool(a, "notEnforceable") && Jx.bool(a, "enforcing")) note("Not enforced: a depot of this route runs several routes, so the route of each departure is not known.", Palette.TEXT_DIM);
                    else if (!Jx.bool(a, "enforcing")) note("Enforcement is off on this server: approvals are shown only.", Palette.TEXT_DIM);
                }
                if (Jx.bool(a, "canRequestApproval")) tip(btn(add(insp, "", 0), "Ask for approval", Math.min(insp.w - 6, 130), b -> { var q = req("route_request_approval"); q.addProperty("a", selId); send(q); }), "Ask every country this route passes through to approve it. Their administrators answer in BorderLink.");
            }
        }
        if (canClaim()) {
            if (!owned && !taken) {
                var cos = actingCompanies();
                if (cos.isEmpty()) note("You do not manage a company that could claim this.", Palette.TEXT_DIM);
                for (var co : cos) {
                    int w = Math.min(insp.w - 6, 190);
                    tip(btn(add(insp, "", 0), forLabel("Claim", co), w, b -> assign("asset_assign", co)), "Make this part of " + s(co, "name"));
                    if (selKind.equals("route")) tip(btn(add(insp, "", 0), ellipsis("  With depots and stations", w - 8), w, b -> { var q = req("asset_adopt"); q.addProperty("operator", s(co, "id")); q.addProperty("hex", selId); previewThenSend(q); }), "Claim this route for " + s(co, "name") + " and also take the unassigned depots that run it and the stations it stops at");
                }
            } else if (owned) {
                var co = operator(s(a, "owner"));
                if (co != null && Jx.bool(co, "canManage")) tip(btn(add(insp, "", 0), "Unassign", 60, b -> confirm("Take " + nm(s(a, "name")) + " away from " + s(co, "name") + "?", "It becomes unassigned." + (selKind.equals("station") ? " Access agreements and pending requests for this station end." : "") + " Trains already running are not stopped.", () -> assign("asset_unassign", co))), "Take this away from " + s(co, "name") + " (it becomes unassigned)");
            }
        }
        if (selKind.equals("station")) {
            JsonObject sj = stationJson(selId);
            if (sj != null && sj.has("platforms")) {
                head(insp, "Platforms " + arr(sj, "platforms").size());
                if (arr(sj, "platforms").size() == 0) note("MTR has no platforms for this station yet.", Palette.TEXT_DIM);
                for (JsonElement pe : arr(sj, "platforms")) {
                    var pj = pe.getAsJsonObject();
                    var rs = new StringBuilder();
                    for (JsonElement r : arr(pj, "routes")) rs.append(rs.length() == 0 ? "" : ", ").append(nm(Jx.text(r)));
                    note("Platform " + s(pj, "name") + (rs.length() == 0 ? ": no routes" : ": " + rs), Palette.TEXT);
                }
                // who actually runs trains here: the owners of the routes that call at this station (others shown as 'another company')
                var runners = new java.util.TreeSet<String>(); boolean unowned = false;
                var calling = new java.util.HashSet<String>();
                for (JsonElement pe : arr(sj, "platforms")) for (JsonElement r : arr(pe.getAsJsonObject(), "routeHexes")) calling.add(Jx.text(r));
                for (JsonElement re : arr(snap.has("map") ? snap.getAsJsonObject("map") : null, "routes")) {
                    var rj = re.getAsJsonObject();
                    if (!calling.contains(s(rj, "hex"))) continue;
                    if (rj.has("owner")) { var ro = operator(s(rj, "owner")); runners.add(ro == null ? s(rj, "owner") : s(ro, "name")); }
                    else if (rj.has("taken")) runners.add("Another company"); else unowned = true;
                }
                if (!runners.isEmpty() || unowned) {
                    head(insp, "Trains run by");
                    for (String rn : runners) add(insp, rn, Palette.TEXT);
                    if (unowned) add(insp, "Unclaimed routes", Palette.TEXT_DIM);
                }
            }
        }
        if (selKind.equals("station")) {
            int n = 0;
            for (JsonElement e : arr(snap, "agreements")) {
                var ag = e.getAsJsonObject();
                if (!s(ag, "stationHex").equals(selId) || !s(ag, "state").equals("active")) continue;
                if (s(ag, "kind").equals("HOLD")) continue;
                if (n++ == 0) head(insp, "Access in force");
                add(insp, s(ag, "grantee") + " may use the platforms", Palette.TEXT);
            }
            if (n == 0 && owned) note("No other company has access to this station.", Palette.TEXT_DIM);
        }
        if (selKind.equals("station")) {
            JsonObject sj = stationJson(selId);
            boolean mine = owned && operator(s(a, "owner")) != null && Jx.bool(operator(s(a, "owner")), "canManage");
            if (sj != null && sj.has("dwellSeconds") && ji(sj, "dwellSeconds") >= 0 && (mine || admin())) {
                int cur = ji(sj, "dwellSeconds");
                head(insp, "Dwell time");
                note("Trains wait " + cur + " s at every platform of this station.", Palette.TEXT_DIM);
                Row r = add(insp, "", 0);
                for (int d : new int[]{10, 20, 30, 60}) {
                    final int secs = d;
                    var b = tip(btn(r, d + " s", 32, x -> { var q = req("dwell"); q.addProperty("station", selId); q.addProperty("seconds", secs); send(q); }), "Set the dwell time to " + d + " seconds");
                    b.active = cur != d;
                }
            }
        }
        if (selKind.equals("station")) stationConnections(a, owned);
        if (selKind.equals("station")) stationLanguage();
        if (selKind.equals("depot")) { var d = depotJson(selId); if (d != null) depotServices(d); }
    }

    /** Walking links between this station and others (#11): who can remove each, and the way to add one. */
    /** The language this station's text announcements are written in; the people who manage the station can change it. */
    private void stationLanguage() {
        JsonObject sj = stationJson(selId);
        if (sj == null || !sj.has("language")) return;
        var lang = io.github.alexpitcher.railwaylink.core.announce.Lang.of(s(sj, "language"));
        head(insp, "Announcements");
        Row r = add(insp, "Language:", Palette.TEXT_DIM);
        if (Jx.bool(sj, "canSetLanguage")) tip(btn(r, lang.label(), 80, b -> { var q = req("station_language"); q.addProperty("a", selId); q.addProperty("lang", lang.next().code()); send(q); }), "The language of this station's text announcements. Press to change.");
        else add(insp, "  " + lang.label(), Palette.TEXT);
        if (Jx.bool(sj, "canSetLanguage") && s(sj, "languageFrom").equals("set") && sj.has("countryLanguage"))
            tip(btn(add(insp, "", 0), "Follow country", 100, b -> { var q = req("station_language"); q.addProperty("a", selId); q.addProperty("lang", "auto"); send(q); }), "Use the language of the country this station is in (from BorderLink)");
        String from = s(sj, "languageFrom");
        if (from.equals("country")) note("Follows the language of the country this station is in. Press to set one.", Palette.TEXT_DIM);
    }

    private void stationConnections(JsonObject a, boolean owned) {
        JsonObject sj = stationJson(selId);
        if (sj == null || !sj.has("connections")) return;
        boolean mine = owned && operator(s(a, "owner")) != null && Jx.bool(operator(s(a, "owner")), "canManage");
        head(insp, "Connections");
        var links = arr(sj, "connections");
        if (links.size() == 0) note("No walking links to other stations.", Palette.TEXT_DIM);
        for (JsonElement e : links) {
            var l = e.getAsJsonObject();
            for (String ln : wrapLines("Walk to " + s(l, "name") + ": " + seconds(jl(l, "seconds")), insp.w - 8, "  ")) add(insp, ln, Palette.TEXT);
            if (Jx.bool(l, "canRemove")) { String id = s(l, "id"); tip(btn(add(insp, "", 0), "Remove", 54, b -> { var q = req("interchange_remove"); q.addProperty("id", id); send(q); }), "Remove this walking link"); }
        }
        if (links.size() > 0) {
            tip(btn(add(insp, "", 0), "Check onward trains", Math.min(insp.w - 6, 150), b -> { var q = req("connections"); q.addProperty("station", selId); send(q); }), "Which connections can be caught from here right now, from MTR's predictions");
            var plan = connectionPlans.get(selId);
            if (plan != null) {
                if (plan.isEmpty()) note("No catchable connections right now.", Palette.TEXT_DIM);
                for (String line : plan) for (String ln : wrapLines(line, insp.w - 8, "  ")) add(insp, ln, Palette.TEXT);
            }
        }
        if (!(mine || admin())) return;
        Row wr = add(insp, "Walk time:", Palette.TEXT_DIM);
        tip(btn(wr, seconds(linkSeconds), 54, b -> { int i = 0; for (int k = 0; k < WALK_CHOICES.length; k++) if (WALK_CHOICES[k] == linkSeconds) i = k; linkSeconds = WALK_CHOICES[(i + 1) % WALK_CHOICES.length]; rebuild(); }), "How long passengers need to walk between the two stations (click to change)");
        if (linkFrom.equals(selId)) {
            note("Now select the other station, on the map or in the list.", Palette.WARN);
            tip(btn(add(insp, "", 0), "Cancel", 54, b -> { linkFrom = ""; rebuild(); }), "Do not link");
        } else tip(btn(add(insp, "", 0), "Link to another station...", Math.min(insp.w - 6, 170), b -> { linkFrom = selId; rebuild(); }), "Then select the other station to join it to this one");
    }

    private void assign(String type, JsonObject company) { var q = req(type); q.addProperty("operator", s(company, "id")); q.addProperty("kind", selKind); q.addProperty("hex", selId); send(q); }

    /** Wrapped text: long sentences take as many lines as they need instead of being cut off. */
    /** The text broken into lines that fit {@code width} gui pixels; continuation lines start with {@code indent}. */
    private java.util.List<String> wrapLines(String text, int width, String indent) {
        var out = new java.util.ArrayList<String>();
        if (width <= 20) { out.add(text); return out; }
        for (var line : font.split(Component.literal(text), width)) {
            var sb = new StringBuilder();
            line.accept((i, style, cp) -> { sb.appendCodePoint(cp); return true; });
            out.add((out.isEmpty() ? "" : indent) + sb.toString().stripTrailing());
        }
        if (out.isEmpty()) out.add(text);
        return out;
    }

    private void note(String text, int colour) {
        if (insp.w <= 10) { add(insp, text, colour); return; }
        for (var line : font.split(Component.literal(text), insp.w - 8)) {
            var sb = new StringBuilder();
            line.accept((i, style, cp) -> { sb.appendCodePoint(cp); return true; });
            add(insp, sb.toString(), colour);
        }
    }

    private Button tip(Button b, String text) { b.setTooltip(Tooltip.create(Component.literal(text))); return b; }

    private static String seconds(long s) { return s < 90 ? s + " s" : s < 5400 ? Math.round(s / 60.0) + " min" : Math.round(s / 3600.0) + " h"; }

    private void depotServices(JsonObject d) {
        String hex = s(d, "hex");
        boolean visiting = d.has("via");
        head(insp, "Services");
        note(ji(d, "vehicles") + " vehicles; path generation " + s(d, "generation").toLowerCase(Locale.ROOT) + (visiting ? "; visiting (you hold services here under an agreement)" : ""), Palette.TEXT_DIM);
        if (!visiting) {
            Row w = add(insp, "When:", Palette.TEXT_DIM);
            tip(btn(w, depotDelay == 0 ? "now" : depotDelay < 60 ? "in " + depotDelay + " min" : "in " + depotDelay / 60 + " h", 64, b -> { depotDelay = nextDelay(depotDelay); rebuild(); }), "Run an action now, or schedule it for later");
            Row r = add(insp, "", 0);
            tip(btn(r, "Regenerate", 62, b -> depotOp(hex, "generate")), "Rebuild this depot's paths and timetable from its routes");
            tip(btn(r, "Clear", 34, b -> { if (depotDelay > 0) depotOp(hex, "clear"); else confirm("Clear " + s(d, "name") + "?", "Every train of this depot is removed from the line.", () -> depotOp(hex, "clear")); }), "Remove every train of this depot from the line");
            tip(btn(r, "Deploy", 40, b -> depotOp(hex, "deploy")), "Put this depot's trains onto the line now");
        }
        scheduledRows(d);
        JsonArray controls = arr(d, "controls");
        if (controls.size() > 0) head(insp, "Held or cancelled");
        for (JsonElement e : controls) {
            var c = e.getAsJsonObject();
            boolean cancel = s(c, "kind").equals("cancelled");
            long in = jl(c, "inSeconds");
            add(insp, "Siding " + ji(c, "siding") + " #" + ji(c, "index") + "  " + (cancel ? "cancelled" : "held"), cancel ? Palette.BAD : Palette.WARN).right(in < 0 ? "" : "in " + seconds(in));
            Row r = add(insp, "", 0);
            if (cancel) { if (!visiting) tip(btn(r, "Reinstate", 54, b -> service(d, "reinstate", c)), "Put this departure back on the timetable"); }
            else {
                tip(btn(r, "Release", 48, b -> service(d, "release", c)), "Let this held departure go");
                if (!visiting) tip(btn(r, "Cancel", 42, b -> service(d, "cancel", c)), "Cancel this held departure: its vehicle stays parked and nothing is queued for tomorrow");
            }
        }
        head(insp, "Departures");
        if (arr(d, "services").size() == 0) add(insp, "None scheduled.", Palette.TEXT_DIM);
        for (JsonElement e : arr(d, "services")) {
            var sv = e.getAsJsonObject();
            String st = s(sv, "state");
            // what has been asked of MTR is told apart from what MTR has done: a request takes effect when the departure falls due
            String shown = switch (st) {
                case "cancelled" -> sv.has("confirmed") && !Jx.bool(sv, "confirmed") ? "cancel requested" : "cancelled";
                case "hold-pending" -> "hold requested";
                case "hold-held" -> "held";
                case "hold-released" -> "release requested";
                default -> st;
            };
            add(insp, "Siding " + ji(sv, "siding") + " #" + ji(sv, "index") + (st.equals("scheduled") ? "" : "  " + shown), st.equals("cancelled") ? Palette.BAD : st.startsWith("hold") ? Palette.WARN : Palette.TEXT).right("in " + seconds(jl(sv, "inSeconds")));
            if (sv.has("route")) for (String ln : wrapLines(s(sv, "route") + (sv.has("destination") ? " to " + s(sv, "destination") : ""), insp.w - 8, "  ")) add(insp, ln, Palette.TEXT_DIM);
            Row r = add(insp, "", 0);
            // only what can apply to this departure now: a scheduled one can be held or cancelled, a held one released or cancelled, a cancelled one reinstated
            if (st.equals("cancelled")) { if (!visiting) tip(btn(r, "Reinstate", 54, b -> service(d, "reinstate", sv)), "Put this departure back on the timetable"); }
            else {
                if (st.startsWith("hold")) tip(btn(r, "Release", 48, b -> service(d, "release", sv)), "Let a held departure go");
                else tip(btn(r, "Hold", 30, b -> service(d, "hold", sv)), "Keep this departure at the station until you release it");
                if (!visiting) tip(btn(r, "Cancel", 42, b -> service(d, "cancel", sv)), "Cancel this departure (it can be reinstated)");
            }
        }
        if (!visiting) {
            head(insp, "Trains");
            if (arr(d, "trains").size() == 0) add(insp, "No trains.", Palette.TEXT_DIM);
            var parkedPerSiding = new java.util.HashMap<Integer, Integer>();
            for (JsonElement e : arr(d, "trains")) { var pt = e.getAsJsonObject(); if (s(pt, "state").equals("parked")) parkedPerSiding.merge(ji(pt, "siding"), 1, Integer::sum); }
            var seenParked = new java.util.HashMap<Integer, Integer>();
            for (JsonElement e : arr(d, "trains")) {
                var t = e.getAsJsonObject();
                boolean parked = s(t, "state").equals("parked");
                int sd = ji(t, "siding");
                String name = parked ? TrainLabels.parked(sd, seenParked.merge(sd, 1, Integer::sum), parkedPerSiding.getOrDefault(sd, 1)) : TrainLabels.running(sd, jl(t, "index"));
                String trainText = parked ? name + ": parked in the depot" : name + ": " + s(t, "state") + " on " + s(t, "route") + ", " + s(t, "at") + " to " + s(t, "next");
                for (String ln : wrapLines(trainText, insp.w - 8, "  ")) add(insp, ln, Palette.TEXT);   // wrapped: a long route name does not fit a narrow inspector
                if (!parked) {
                    var q = req("withdraw"); q.addProperty("depot", hex); q.addProperty("vid", s(t, "vid")); q.addProperty("siding", ji(t, "siding")); q.addProperty("index", jl(t, "index")); q.addProperty("sid", s(t, "sid")); q.addProperty("dep", jl(t, "dep"));
                    tip(btn(add(insp, "", 0), "Withdraw", 54, b -> send(q)), "Take this train off the line");
                }
            }
        }
    }

    private void service(JsonObject d, String action, JsonObject sv) {
        var q = req("service"); q.addProperty("action", action); q.addProperty("depot", s(d, "hex")); q.addProperty("siding", ji(sv, "siding")); q.addProperty("index", ji(sv, "index")); q.addProperty("sid", s(sv, "sid")); q.addProperty("dep", jl(sv, "dep")); if (sv.has("due")) q.addProperty("due", jl(sv, "due")); send(q);
    }

    private int depotDelay;   // minutes; 0 runs the depot action now
    private static int nextDelay(int cur) { return switch (cur) { case 0 -> 5; case 5 -> 15; case 15 -> 30; case 30 -> 60; default -> 0; }; }

    private void depotOp(String hex, String op) { var q = req("depot"); q.addProperty("op", op); q.addProperty("depot", hex); if (depotDelay > 0) q.addProperty("minutes", depotDelay); send(q); }

    /** A depot's scheduled operations: pending ones can be cancelled; the latest finished ones show what happened. */
    private void scheduledRows(JsonObject d) {
        var list = arr(d, "scheduled");
        if (list.size() == 0) return;
        head(insp, "Scheduled");
        for (JsonElement e : list) {
            var so = e.getAsJsonObject();
            boolean pending = s(so, "state").equals("pending");
            String what = s(so, "op").substring(0, 1).toUpperCase(Locale.ROOT) + s(so, "op").substring(1);
            Row r = add(insp, what + (pending ? " in " + ji(so, "inMinutes") + " min (" + s(so, "by") + ")" : " " + s(so, "state") + (so.has("result") ? ": " + s(so, "result") : "")), pending ? Palette.TEXT : Palette.TEXT_DIM);
            if (pending) { String id = s(so, "id"); tip(btn(add(insp, "", 0), "Cancel", 44, b -> { var q = req("schedule_cancel"); q.addProperty("id", id); send(q); }), "Do not run this scheduled operation"); }
        }
    }

    // ---- map ------------------------------------------------------------------------------------------------------------------------------

    private void centreMe() { var p = Minecraft.getInstance().player; if (p != null) view.centreOn(p.getX(), p.getZ()); }

    private void fit() {
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        if (snap.has("map")) for (JsonElement e : arr(snap.getAsJsonObject("map"), "assets")) {
            var a = e.getAsJsonObject();
            if (!assetShown(a)) continue;
            b[0] = Math.min(b[0], ji(a, "minX")); b[1] = Math.min(b[1], ji(a, "minZ")); b[2] = Math.max(b[2], ji(a, "maxX")); b[3] = Math.max(b[3], ji(a, "maxZ"));
        }
        if (b[0] > b[2]) { centreMe(); view.setScale(1); return; }
        view.fit(b[0], b[1], b[2], b[3], 40);
        if (view.scale() > 2) view.setScale(2);
    }

    private void drawMap(GuiGraphics g, int mx, int my) {
        g.fill(mapX, mapY, mapX + mapW, mapY + mapH, Palette.MAP_BG);
        boolean ground = showTerrain && !terrain.zoomedOut();
        g.renderOutline(mapX, mapY, mapW, mapH, Palette.PANEL_EDGE);
        g.enableScissor(mapX, mapY, mapX + mapW, mapY + mapH);
        if (showTerrain) { terrain.render(g, view); if (ground) g.fill(mapX, mapY, mapX + mapW, mapY + mapH, 0x66101820); }
        long step = view.gridStep(64);
        long x0 = (long) Math.floor(view.toWorldX(mapX) / step) * step, x1 = (long) Math.ceil(view.toWorldX(mapX + mapW));
        if (showGrid) for (long x = x0; x <= x1; x += step) { int sx = (int) view.toScreenX(x); g.fill(sx, mapY, sx + 1, mapY + mapH, x % (step * 5) == 0 ? Palette.GRID_MAJOR : Palette.GRID); }
        long z0 = (long) Math.floor(view.toWorldZ(mapY) / step) * step, z1 = (long) Math.ceil(view.toWorldZ(mapY + mapH));
        if (showGrid) for (long z = z0; z <= z1; z += step) { int sy = (int) view.toScreenY(z); g.fill(mapX, sy, mapX + mapW, sy + 1, z % (step * 5) == 0 ? Palette.GRID_MAJOR : Palette.GRID); }
        if (showBorders && bl()) for (JsonElement e : arr(snap.getAsJsonObject("borderlink"), "borders")) {
            var b = e.getAsJsonObject();
            int bx0 = (int) view.toScreenX(ji(b, "minX")), by0 = (int) view.toScreenY(ji(b, "minZ")), bx1 = (int) view.toScreenX(ji(b, "maxX") + 1), by1 = (int) view.toScreenY(ji(b, "maxZ") + 1);
            if (bx1 < mapX || bx0 > mapX + mapW || by1 < mapY || by0 > mapY + mapH) continue;
            int rgb = ji(b, "colour") & 0xFFFFFF;
            g.fill(bx0, by0, bx1, by1, 0x22000000 | rgb);
            g.renderOutline(bx0, by0, bx1 - bx0, by1 - by0, 0xCC000000 | rgb);
            if (showNames && bx1 - bx0 > 40) g.drawString(font, ellipsis(s(b, "name"), bx1 - bx0 - 4), bx0 + 3, by0 + 3, 0xFF000000 | rgb, false);
        }
        if (snap.has("map")) {
            var map = snap.getAsJsonObject("map");
            if (!unassignedOnly && showTracks) for (var l : visibleLines()) {
                var xz = l.getAsJsonArray("xz"); int rgb = Palette.opaque(ji(l, "rgb"));
                for (int i = 0; i + 3 < xz.size(); i += 2) line(g, view.toScreenX(num(xz.get(i))), view.toScreenY(num(xz.get(i + 1))), view.toScreenX(num(xz.get(i + 2))), view.toScreenY(num(xz.get(i + 3))), rgb);
            }
            var placed = new java.util.ArrayList<int[]>();
            // the selected asset's label is placed first, so every other label yields to it
            for (JsonElement e : arr(map, "assets")) {
                var a = e.getAsJsonObject();
                if (!assetShown(a) || !s(a, "kind").equals(selKind) || !s(a, "hex").equals(selId)) continue;
                int ax0 = (int) view.toScreenX(ji(a, "minX")), ay0 = (int) view.toScreenY(ji(a, "minZ"));
                int lw = font.width(ellipsis(nm(s(a, "name")), 120)) + 4, lx = Math.max(mapX + 2, Math.min(ax0, mapX + mapW - lw - 2));
                placed.add(new int[] {lx, ay0 - 11, lw});
            }
            for (JsonElement e : arr(map, "assets")) {
                var a = e.getAsJsonObject();
                boolean owned = a.has("owner");
                if (!assetShown(a)) continue;
                int col = owned ? Palette.opaque(ji(a, "colour")) : Palette.UNOWNED;
                int ax0 = (int) view.toScreenX(ji(a, "minX")), ay0 = (int) view.toScreenY(ji(a, "minZ"));
                int ax1 = Math.max(ax0 + 6, (int) view.toScreenX(ji(a, "maxX") + 1)), ay1 = Math.max(ay0 + 6, (int) view.toScreenY(ji(a, "maxZ") + 1));
                boolean sel = s(a, "kind").equals(selKind) && s(a, "hex").equals(selId);
                boolean station = s(a, "kind").equals("station");
                g.fill(ax0, ay0, ax1, ay1, station ? (col & 0xFFFFFF) | 0x33000000 : (col & 0xFFFFFF) | 0xAA000000);
                g.renderOutline(ax0 - 1, ay0 - 1, ax1 - ax0 + 2, ay1 - ay0 + 2, sel ? Palette.ACCENT : col);
                if (station) g.renderOutline(ax0, ay0, ax1 - ax0, ay1 - ay0, 0xFFFFFFFF);
                { int cx = (ax0 + ax1) / 2, cy = (ay0 + ay1) / 2; if (station) { g.fill(cx - 1, cy - 4, cx + 2, cy + 5, 0xFFFFFFFF); g.fill(cx - 4, cy - 1, cx + 5, cy + 2, 0xFFFFFFFF); g.fill(cx - 2, cy - 2, cx + 3, cy + 3, col); } else { g.fill(cx - 3, cy - 3, cx + 4, cy + 4, 0xFFFFFFFF); g.fill(cx - 2, cy - 2, cx + 3, cy + 3, 0xFF0B0F14); } }
                if (!showNames && !sel) continue;
                String label = ellipsis(nm(s(a, "name")), 120);
                int lw = font.width(label) + 4, lx = Math.max(mapX + 2, Math.min(ax0, mapX + mapW - lw - 2)), ly = ay0 - 11;
                boolean clash = false;
                if (!sel) for (int[] q : placed) if (lx < q[0] + q[2] && lx + lw > q[0] && ly < q[1] + 11 && ly + 11 > q[1]) { clash = true; break; }
                if (sel || !clash) { g.fill(lx, ly, lx + lw, ly + 10, 0xCC0B0F14); g.drawString(font, label, lx + 2, ly + 1, Palette.TEXT, false); placed.add(new int[]{lx, ly, lw}); }
            }
        }
        // BorderLink-style frame furniture: axis labels on the grid, a scale bar, the world position under the cursor, and a hover read-out
        if (showGrid && mapW > 160) {
            for (long x = x0; x <= x1; x += step) { int sx = (int) view.toScreenX(x); if (sx > mapX + 40 && sx < mapX + mapW - 30) g.drawString(font, String.valueOf(x), sx + 2, mapY + 24, Palette.TEXT_DIM, false); }
            for (long z = z0; z <= z1; z += step) { int sy = (int) view.toScreenY(z); if (sy > mapY + 36 && sy < mapY + mapH - 24) g.drawString(font, String.valueOf(z), mapX + 3, sy - 10, Palette.TEXT_DIM, false); }
        }
        boolean over = mx >= mapX && mx < mapX + mapW && my >= mapY && my < mapY + mapH;
        if (over) {
            String pos = "X " + Math.round(view.toWorldX(mx)) + "  Z " + Math.round(view.toWorldZ(my));
            int pw = font.width(pos) + 6;
            g.fill(mapX + mapW / 2 - pw / 2, mapY + mapH - 16, mapX + mapW / 2 + pw / 2, mapY + mapH - 4, 0xCC0B0F14);
            g.drawString(font, pos, mapX + mapW / 2 - pw / 2 + 3, mapY + mapH - 14, Palette.TEXT_DIM, false);
        }
        if (mapW > 200) {
            long bar = view.gridStep(64); int bw = (int) Math.max(8, view.toScreenX(bar) - view.toScreenX(0));
            int bx = mapX + 8, by = mapY + mapH - 12;
            if (bw < mapW - 120) {
                g.fill(bx, by + 6, bx + bw, by + 8, Palette.TEXT); g.fill(bx, by + 2, bx + 1, by + 8, Palette.TEXT); g.fill(bx + bw - 1, by + 2, bx + bw, by + 8, Palette.TEXT);
                g.drawString(font, bar + " m", bx, by - 8, Palette.TEXT, false);
            }
        }
        if (over && mx >= mapX) {
            var hov = assetAt(mx, my);
            if (hov != null) {
                int hx0 = (int) view.toScreenX(ji(hov, "minX")), hy0 = (int) view.toScreenY(ji(hov, "minZ"));
                int hx1 = Math.max(hx0 + 6, (int) view.toScreenX(ji(hov, "maxX") + 1)), hy1 = Math.max(hy0 + 6, (int) view.toScreenY(ji(hov, "maxZ") + 1));
                g.renderOutline(hx0 - 2, hy0 - 2, hx1 - hx0 + 4, hy1 - hy0 + 4, Palette.ACCENT);
                var oo = hov.has("owner") ? operator(s(hov, "owner")) : null;
                String who = oo != null ? s(oo, "name") : hov.has("taken") ? "Another company" : "Unclaimed";
                String t1 = nm(s(hov, "name")), t2 = (s(hov, "kind").equals("station") ? "Station" : "Depot") + "  |  " + who;
                int tw = Math.max(font.width(t1), font.width(t2)) + 8, tx = Math.min(mx + 10, mapX + mapW - tw - 2), ty = Math.min(my + 10, mapY + mapH - 26);
                g.fill(tx, ty, tx + tw, ty + 24, 0xEE0B0F14); g.renderOutline(tx, ty, tw, 24, Palette.PANEL_EDGE);
                g.drawString(font, t1, tx + 4, ty + 3, Palette.TEXT, false); g.drawString(font, t2, tx + 4, ty + 13, Palette.TEXT_DIM, false);
            }
        }
        var p = Minecraft.getInstance().player;
        if (p != null) { int px = (int) view.toScreenX(p.getX()), py = (int) view.toScreenY(p.getZ()); g.fill(px - 2, py - 2, px + 3, py + 3, Palette.OK); }
        if (mapW > 200 && mapH > 110) {
            String[][] rows = {{"Company", "c"}, {"Unassigned", "u"}, {"Station", "s"}, {"Depot", "d"}, {"Route", "r"}};
            int lw = 84, lh = rows.length * 11 + 6, lx = mapX + mapW - lw - 4, ly = mapY + mapH - lh - 4;
            g.fill(lx, ly, lx + lw, ly + lh, 0xCC0B0F14);
            for (int i = 0; i < rows.length; i++) {
                int yy = ly + 4 + i * 11;
                switch (rows[i][1]) {
                    case "c" -> g.fill(lx + 4, yy + 1, lx + 12, yy + 8, 0xFF4FA3FF);
                    case "u" -> g.fill(lx + 4, yy + 1, lx + 12, yy + 8, Palette.UNOWNED);
                    case "s" -> { g.fill(lx + 4, yy + 1, lx + 12, yy + 8, 0x334FA3FF); g.renderOutline(lx + 4, yy + 1, 8, 7, 0xFFFFFFFF); }
                    case "d" -> g.fill(lx + 4, yy + 1, lx + 12, yy + 8, 0xAA4FA3FF);
                    default -> g.fill(lx + 3, yy + 4, lx + 13, yy + 6, 0xFFE5484D);
                }
                g.drawString(font, rows[i][0], lx + 17, yy, Palette.TEXT_DIM, false);
            }
        }
        g.disableScissor();
    }

    private static void line(GuiGraphics g, double x0, double y0, double x1, double y1, int rgb) {
        double dx = x1 - x0, dy = y1 - y0; int n = (int) Math.min(4000, Math.max(Math.abs(dx), Math.abs(dy)));
        for (int i = 0; i <= n; i++) { double t = n == 0 ? 0 : (double) i / n; int x = (int) (x0 + dx * t), y = (int) (y0 + dy * t); g.fill(x - 1, y - 1, x + 3, y + 3, 0xAA0B0F14); }
        for (int i = 0; i <= n; i++) { double t = n == 0 ? 0 : (double) i / n; int x = (int) (x0 + dx * t), y = (int) (y0 + dy * t); g.fill(x, y, x + 2, y + 2, rgb); }
    }

    private JsonObject assetAt(double sx, double sy) {
        if (!snap.has("map")) return null;
        for (JsonElement e : arr(snap.getAsJsonObject("map"), "assets")) {
            var a = e.getAsJsonObject();
            if (!assetShown(a)) continue;
            int ax0 = (int) view.toScreenX(ji(a, "minX")), ay0 = (int) view.toScreenY(ji(a, "minZ"));
            int ax1 = Math.max(ax0 + 6, (int) view.toScreenX(ji(a, "maxX") + 1)), ay1 = Math.max(ay0 + 6, (int) view.toScreenY(ji(a, "maxZ") + 1));
            if (sx >= ax0 - 2 && sx <= ax1 + 2 && sy >= ay0 - 2 && sy <= ay1 + 2) return a;
        }
        return null;
    }

    // ---- input ----------------------------------------------------------------------------------------------------------------------------

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && (layersOpen || (countryBox != null && countryBox.isOpen()))) { layersOpen = false; countryOpen = false; if (countryBox != null) countryBox.close(); rebuild(); return true; }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (countryBox != null && countryBox.popupClick(mx, my, height)) return true;   // an open country list takes the click first and nothing behind it sees it
        if (super.mouseClicked(mx, my, button)) return true;
        // an open Layers menu closes on any click that is not on it; a click on the map that only dismisses it does nothing else
        if (layersOpen) { layersOpen = false; rebuild(); if (mapShown() && view.inViewport(mx, my)) return true; }
        if (mapShown() && view.inViewport(mx, my)) { panning = true; pressX = mx; pressY = my; moved = false; return true; }
        for (Pane p : List.of(list, insp)) if (p.contains(mx, my)) { Row r = p.at(mx, my); if (r != null && r.click != null) { if (r.toggle != null && r.arrow > 0 && mx >= p.arrowX(r) - 2 && mx < p.arrowX(r) + 12) r.toggle.run(); else r.click.run(); return true; } }
        return false;
    }

    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (panning) { view.panPixels(dx, dy); if (Math.abs(mx - pressX) + Math.abs(my - pressY) > 4) moved = true; return true; }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override public boolean mouseReleased(double mx, double my, int button) {
        if (panning) {
            panning = false;
            if (!moved) { var a = assetAt(mx, my); if (a != null) selectAsset(s(a, "kind"), s(a, "hex")); }
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override public boolean mouseScrolled(double mx, double my, double delta) {
        if (countryBox != null && countryBox.popupScroll(mx, my, delta, height)) return true;
        if (mapShown() && view.inViewport(mx, my)) { view.zoomAt(mx, my, delta > 0 ? 1.25 : 1 / 1.25); return true; }
        for (Pane p : List.of(list, insp)) if (p.contains(mx, my)) { p.scroll -= (int) Math.signum(delta) * ROW * 2; p.place(); return true; }
        return super.mouseScrolled(mx, my, delta);
    }

    // ---- render ---------------------------------------------------------------------------------------------------------------------------

    @Override public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        g.fill(0, 0, width, height, 0xC0101418);
        g.drawString(font, title, MARGIN + 5, 8, Palette.TEXT);
        if (wide || !showDetails) drawMap(g, mx, my);
        list.draw(g, mx, my);
        if (wide || showDetails) insp.draw(g, mx, my);
        if (!snap.has("operators")) g.drawCenteredString(font, "Loading from the server...", mapX + mapW / 2, mapY + mapH / 2, Palette.TEXT_DIM);
        else if (!Jx.bool(snap, "mtrAvailable")) g.drawCenteredString(font, "MTR has no data for this dimension yet.", mapX + mapW / 2, mapY + 30, Palette.WARN);
        if (!message.isEmpty()) {
            // the footer buttons are on the right; the message may use the room to their left, on two lines if it needs them
            int edge = width - MARGIN;
            for (var w : children()) if (w instanceof Button b && b.visible && b.getY() >= height - BOTTOM) edge = Math.min(edge, b.getX());
            var lines = wrapLines(message, Math.max(60, edge - MARGIN - 10), "");
            for (int i = 0; i < Math.min(2, lines.size()); i++) g.drawString(font, i == 1 && lines.size() > 2 ? font.plainSubstrByWidth(lines.get(i), Math.max(60, edge - MARGIN - 10) - 8) + "..." : lines.get(i), MARGIN, height - BOTTOM + 2 + i * 10, messageOk ? Palette.OK : Palette.BAD);
        }
        super.render(g, mx, my, pt);
        if (countryBox != null) countryBox.renderPopup(g, mx, my, height);
    }

}
