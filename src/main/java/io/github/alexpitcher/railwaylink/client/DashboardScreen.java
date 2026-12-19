package io.github.alexpitcher.railwaylink.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.alexpitcher.railwaylink.network.DashboardNet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * The Railway Administration screen. It is a thin view: every list, state and permission comes from the server's snapshot, and every
 * button sends a request the server checks again. Nothing here decides what a player may do.
 *
 * <p>Layout: two panes (operator's depots and stations on the left; the selected depot's departures, controls in force and trains on the
 * right), each a vertically scrollable list of fixed-height rows. Rows and their buttons are positioned from the window size, so every
 * depot, station, train and control is reachable at any GUI scale by scrolling (mouse wheel over the pane). Long text is clipped to the
 * space left of a row's buttons, so labels never run under them. The selected operator and depot are remembered by id, not position,
 * so a refresh that reorders the lists keeps the selection.
 */
public final class DashboardScreen extends Screen {
    private static final int REFRESH_TICKS = 40, ROW = 16, TOP = 34, MARGIN = 12;

    /** One line of a pane: clipped text, then right-aligned buttons. */
    private static final class Row {
        final String text; final int colour; final boolean header; final List<Button> buttons = new ArrayList<>();
        Row(String text, int colour, boolean header) { this.text = text; this.colour = colour; this.header = header; }
    }

    private final BlockPos pos;
    private JsonObject snap = new JsonObject();
    private String message = "";
    private boolean messageOk = true;
    private String selOperator, selDepot;
    private int tick, leftScroll, rightScroll;
    private boolean initialised;
    private final List<Row> left = new ArrayList<>(), right = new ArrayList<>();
    private int leftW, rx, rw;

    public DashboardScreen(BlockPos pos) {
        super(Component.literal("Railway Administration"));
        this.pos = pos;
    }

    public BlockPos pos() { return pos; }

    public void update(JsonObject reply) {
        if (reply.has("error")) { message = reply.get("error").getAsString(); messageOk = false; }
        if (reply.has("snapshot")) snap = reply.getAsJsonObject("snapshot");
        if (reply.has("result")) {
            message = reply.getAsJsonObject("result").get("message").getAsString();
            messageOk = reply.getAsJsonObject("result").get("ok").getAsBoolean();
        }
        if (initialised) rebuild();
    }

    private void send(String json) { DashboardNet.CHANNEL.sendToServer(new DashboardNet.Msg(pos, json)); }

    @Override protected void init() { initialised = true; rebuild(); }

    @Override public void tick() { if (++tick % REFRESH_TICKS == 0) send("{\"type\":\"refresh\"}"); }

    @Override public boolean isPauseScreen() { return false; }

    private JsonArray ops() { return snap.has("operators") ? snap.getAsJsonArray("operators") : new JsonArray(); }

    /** The selected operator, found by id; the first one if the selection is gone or none was made. */
    private JsonObject op() {
        var all = ops();
        if (all.size() == 0) return null;
        for (JsonElement e : all) if (e.getAsJsonObject().get("id").getAsString().equals(selOperator)) return e.getAsJsonObject();
        return all.get(0).getAsJsonObject();
    }

    /** Own depots first, then visiting services held under an agreement. */
    private List<JsonObject> depots() {
        var out = new ArrayList<JsonObject>();
        var o = op();
        if (o != null) for (JsonElement e : o.getAsJsonArray("depots")) out.add(e.getAsJsonObject());
        if (snap.has("visiting")) for (JsonElement e : snap.getAsJsonArray("visiting")) out.add(e.getAsJsonObject());
        return out;
    }

    private JsonObject depot() {
        var all = depots();
        if (all.isEmpty()) return null;
        for (var d : all) if (d.get("hex").getAsString().equals(selDepot)) return d;
        return all.get(0);
    }

    private Button button(Row row, String label, int w, Button.OnPress press) {
        Button b = Button.builder(Component.literal(label), press).bounds(0, 0, w, 14).build();
        row.buttons.add(b);
        addRenderableWidget(b);
        return b;
    }

    private void rebuild() {
        clearWidgets();
        left.clear(); right.clear();
        leftW = Math.max(120, Math.min(190, width / 3));
        rx = MARGIN + leftW + 10;
        rw = Math.max(80, width - rx - 8);
        var o = op();
        if (ops().size() > 1) {
            addRenderableWidget(Button.builder(Component.literal("Operator: " + o.get("name").getAsString() + " >"), b -> {
                var all = ops();
                int at = 0;
                for (int i = 0; i < all.size(); i++) if (all.get(i).getAsJsonObject().get("id").getAsString().equals(o.get("id").getAsString())) at = i;
                selOperator = all.get((at + 1) % all.size()).getAsJsonObject().get("id").getAsString();
                selDepot = null; leftScroll = rightScroll = 0;
                rebuild();
            }).bounds(MARGIN, 12, Math.min(leftW, 170), 16).build());
        }
        var depots = depots();
        var sel = depot();
        if (!depots.isEmpty()) {
            left.add(new Row("Depots", 0xBBBBBB, true));
            for (var d : depots) {
                String hex = d.get("hex").getAsString();
                Row r = new Row("", 0, false);
                String label = (d.has("via") ? "> " : "") + d.get("name").getAsString() + "  (" + d.get("vehicles").getAsInt() + ")";
                Button b = button(r, font.plainSubstrByWidth(label, leftW - 8), leftW, x -> { selDepot = hex; rightScroll = 0; rebuild(); });
                b.active = d != sel;
                left.add(r);
            }
        }
        if (o != null && o.getAsJsonArray("stations").size() > 0) {
            left.add(new Row("Stations (dwell)", 0xBBBBBB, true));
            for (JsonElement e : o.getAsJsonArray("stations")) {
                var s = e.getAsJsonObject();
                long dwell = s.get("dwellSeconds").getAsLong();
                String hex = s.get("hex").getAsString();
                Row r = new Row(s.get("name").getAsString() + " " + dwell + "s", 0xFFFFFF, false);
                button(r, "-5", 24, x -> dwell(hex, dwell - 5));
                button(r, "+5", 24, x -> dwell(hex, dwell + 5));
                left.add(r);
            }
        }
        if (sel != null) buildRight(sel);
        layout();
    }

    private void buildRight(JsonObject d) {
        String hex = d.get("hex").getAsString();
        boolean visiting = d.has("via");
        right.add(new Row(d.get("name").getAsString() + "  vehicles " + d.get("vehicles").getAsInt() + "  generation " + d.get("generation").getAsString()
                + (visiting ? "  (visiting, agreement " + d.get("via").getAsString() + ")" : ""), 0xFFFFFF, true));
        if (!visiting) {
            Row r = new Row("", 0, false);
            button(r, "Regenerate", 64, b -> depotOp(hex, "generate"));
            button(r, "Clear", 40, b -> depotOp(hex, "clear"));
            button(r, "Deploy", 46, b -> depotOp(hex, "deploy"));
            right.add(r);
        }
        JsonArray controls = d.has("controls") ? d.getAsJsonArray("controls") : new JsonArray();
        if (controls.size() > 0) {
            right.add(new Row("Controls in force", 0xBBBBBB, true));
            for (JsonElement e : controls) {
                var c = e.getAsJsonObject();
                int siding = c.get("siding").getAsInt(), index = c.get("index").getAsInt();
                boolean cancel = c.get("kind").getAsString().equals("cancelled");
                long in = c.get("inSeconds").getAsLong();
                Row r = new Row("s" + siding + " #" + index + "  " + c.get("kind").getAsString() + " (" + c.get("state").getAsString() + ")  " + (in < 0 ? "not in timetable" : "in " + in + "s"), cancel ? 0xFF6666 : 0xFFCC55, false);
                if (cancel) { if (!visiting) button(r, "Undo", 34, b -> service(hex, "reinstate", siding, index)); }
                else button(r, "Go", 26, b -> service(hex, "release", siding, index));
                right.add(r);
            }
        }
        right.add(new Row("Departures", 0xBBBBBB, true));
        JsonArray services = d.getAsJsonArray("services");
        for (JsonElement e : services) {
            var s = e.getAsJsonObject();
            int siding = s.get("siding").getAsInt(), index = s.get("index").getAsInt();
            String st = s.get("state").getAsString();
            int colour = st.equals("cancelled") ? 0xFF6666 : st.startsWith("hold") ? 0xFFCC55 : 0xDDDDDD;
            Row r = new Row("s" + siding + " #" + index + "  in " + s.get("inSeconds").getAsLong() + "s  " + st, colour, false);
            button(r, "Hold", 32, b -> service(hex, "hold", siding, index));
            button(r, "Go", 24, b -> service(hex, "release", siding, index));
            if (!visiting) {
                button(r, "Cancel", 42, b -> service(hex, "cancel", siding, index));
                button(r, "Undo", 32, b -> service(hex, "reinstate", siding, index));
            }
            right.add(r);
        }
        if (!visiting) {
            right.add(new Row("Trains", 0xBBBBBB, true));
            for (JsonElement e : d.getAsJsonArray("trains")) {
                var t = e.getAsJsonObject();
                boolean parked = t.get("state").getAsString().equals("parked");
                String line = parked ? "parked  #" + t.get("index").getAsLong()
                        : t.get("state").getAsString() + " " + t.get("route").getAsString() + ": " + t.get("at").getAsString() + " > " + t.get("next").getAsString();
                Row r = new Row(line, 0xDDDDDD, false);
                if (!parked) {
                    int tsiding = t.get("siding").getAsInt();
                    long tindex = t.get("index").getAsLong();
                    button(r, "Withdraw", 50, b -> send("{\"type\":\"withdraw\",\"depot\":\"" + hex + "\",\"siding\":" + tsiding + ",\"index\":" + tindex + "}"));
                }
                right.add(r);
            }
        }
    }

    private int viewBottom() { return height - 20; }

    private int maxScroll(List<Row> rows) { return Math.max(0, rows.size() * ROW - (viewBottom() - TOP)); }

    /** Positions every row's buttons for the current scroll offsets and hides the ones outside the viewport. */
    private void layout() {
        leftScroll = Math.max(0, Math.min(leftScroll, maxScroll(left)));
        rightScroll = Math.max(0, Math.min(rightScroll, maxScroll(right)));
        place(left, MARGIN, leftW, leftScroll);
        place(right, rx, rw, rightScroll);
    }

    private void place(List<Row> rows, int x0, int w, int scroll) {
        for (int i = 0; i < rows.size(); i++) {
            int y = TOP + i * ROW - scroll;
            boolean visible = y >= TOP && y + ROW <= viewBottom();
            int bx = x0 + w;
            var bs = rows.get(i).buttons;
            for (int k = bs.size() - 1; k >= 0; k--) {
                var b = bs.get(k);
                bx -= b.getWidth();
                b.setX(bx); b.setY(y + 1);
                b.visible = visible;
                bx -= 2;
            }
        }
    }

    /** Pixels a row's buttons take, so its text can be clipped to what is left. */
    private static int buttonsWidth(Row r) { int w = 0; for (Button b : r.buttons) w += b.getWidth() + 2; return w; }

    private void draw(GuiGraphics g, List<Row> rows, int x0, int w, int scroll) {
        g.enableScissor(x0, TOP, x0 + w, viewBottom());
        for (int i = 0; i < rows.size(); i++) {
            int y = TOP + i * ROW - scroll;
            if (y + ROW < TOP || y > viewBottom()) continue;
            Row r = rows.get(i);
            if (r.text.isEmpty()) continue;
            g.drawString(font, font.plainSubstrByWidth(r.text, Math.max(10, w - buttonsWidth(r) - 2)), x0, y + 4, r.colour);
        }
        g.disableScissor();
        int content = rows.size() * ROW, view = viewBottom() - TOP;
        if (content > view) {
            int bar = Math.max(10, view * view / content);
            int by = TOP + (int) ((long) (view - bar) * scroll / Math.max(1, content - view));
            g.fill(x0 + w + 2, TOP, x0 + w + 3, viewBottom(), 0x55FFFFFF);
            g.fill(x0 + w + 1, by, x0 + w + 4, by + bar, 0xCCFFFFFF);
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (my < TOP || my > viewBottom()) return super.mouseScrolled(mx, my, delta);
        if (mx < rx - 5) leftScroll -= (int) Math.signum(delta) * ROW * 2; else rightScroll -= (int) Math.signum(delta) * ROW * 2;
        layout();
        return true;
    }


    private void service(String depot, String action, int siding, int index) {
        send("{\"type\":\"service\",\"action\":\"" + action + "\",\"depot\":\"" + depot + "\",\"siding\":" + siding + ",\"index\":" + index + "}");
    }

    private void depotOp(String depot, String op) { send("{\"type\":\"depot\",\"op\":\"" + op + "\",\"depot\":\"" + depot + "\"}"); }

    private void dwell(String station, long seconds) { send("{\"type\":\"dwell\",\"station\":\"" + station + "\",\"seconds\":" + Math.max(1, Math.min(600, seconds)) + "}"); }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        g.drawString(font, title, width / 2 - font.width(title) / 2, 2, 0xFFFFFF);
        var o = op();
        if (!snap.has("operators")) g.drawString(font, "Loading...", MARGIN, 40, 0xAAAAAA);
        else if (!snap.get("mtrAvailable").getAsBoolean()) g.drawString(font, "MTR has no data for this dimension yet.", MARGIN, 40, 0xFFAA55);
        else if (o == null && depots().isEmpty()) g.drawString(font, "You belong to no railway operator. Ask a server admin to add you.", MARGIN, 40, 0xFFAA55);
        if (o != null) g.drawString(font, font.plainSubstrByWidth(o.get("name").getAsString() + "  [" + o.get("role").getAsString().toLowerCase().replace('_', ' ') + "]", Math.max(40, width - rx - 8)), rx, 14, 0x88CCFF);
        draw(g, left, MARGIN, leftW, leftScroll);
        draw(g, right, rx, rw, rightScroll);
        if (!message.isEmpty()) g.drawString(font, font.plainSubstrByWidth(message, width - 2 * MARGIN), MARGIN, height - 14, messageOk ? 0x77DD77 : 0xFF7777);
        super.render(g, mx, my, pt);
    }
}
