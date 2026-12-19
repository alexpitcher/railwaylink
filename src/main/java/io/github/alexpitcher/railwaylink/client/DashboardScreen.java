package io.github.alexpitcher.railwaylink.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.alexpitcher.railwaylink.network.DashboardNet;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * The Railway Administration screen. It is a thin view: every list, state and permission comes from the server's snapshot, and every
 * button sends a request the server checks again. Nothing here decides what a player may do.
 */
public final class DashboardScreen extends Screen {
    private static final int REFRESH_TICKS = 40, SERVICE_ROWS = 8, TRAIN_ROWS = 5;

    private final BlockPos pos;
    private JsonObject snap = new JsonObject();
    private String message = "";
    private boolean messageOk = true;
    private int opIndex, depotIndex, tick;
    private boolean initialised;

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

    private JsonObject op() { return ops().size() == 0 ? null : ops().get(Math.floorMod(opIndex, ops().size())).getAsJsonObject(); }

    /** Own depots first, then visiting services held under an agreement. */
    private java.util.List<JsonObject> depots() {
        var out = new java.util.ArrayList<JsonObject>();
        var o = op();
        if (o != null) for (JsonElement e : o.getAsJsonArray("depots")) out.add(e.getAsJsonObject());
        if (snap.has("visiting")) for (JsonElement e : snap.getAsJsonArray("visiting")) out.add(e.getAsJsonObject());
        return out;
    }

    private void rebuild() {
        clearWidgets();
        int left = 12, top = 34;
        if (ops().size() > 1) addRenderableWidget(Button.builder(Component.literal("Operator: " + op().get("name").getAsString() + " >"), b -> { opIndex++; depotIndex = 0; rebuild(); }).bounds(left, 12, 170, 16).build());
        var depots = depots();
        depotIndex = depots.isEmpty() ? 0 : Math.floorMod(depotIndex, depots.size());
        int y = top;
        for (int i = 0; i < depots.size() && i < 10; i++) {
            var d = depots.get(i);
            final int idx = i;
            String label = (d.has("via") ? "> " : "") + d.get("name").getAsString() + "  (" + d.get("vehicles").getAsInt() + ")";
            Button b = Button.builder(Component.literal(label), x -> { depotIndex = idx; rebuild(); }).bounds(left, y, 170, 16).build();
            b.active = i != depotIndex;
            addRenderableWidget(b);
            y += 18;
        }
        int stationsTop = Math.max(y + 14, 150);
        var o = op();
        if (o != null) {
            int sy = stationsTop + 12;
            for (JsonElement e : o.getAsJsonArray("stations")) {
                var s = e.getAsJsonObject();
                long dwell = s.get("dwellSeconds").getAsLong();
                String hex = s.get("hex").getAsString();
                addRenderableWidget(Button.builder(Component.literal("-5"), x -> dwell(hex, dwell - 5)).bounds(left + 110, sy, 28, 14).build());
                addRenderableWidget(Button.builder(Component.literal("+5"), x -> dwell(hex, dwell + 5)).bounds(left + 140, sy, 28, 14).build());
                sy += 16;
                if (sy > height - 40) break;
            }
        }
        if (depots.isEmpty()) return;
        var d = depots.get(depotIndex);
        String hex = d.get("hex").getAsString();
        boolean visiting = d.has("via");
        int rx = 200, ry = top;
        if (!visiting) {
            addRenderableWidget(Button.builder(Component.literal("Regenerate"), b -> depotOp(hex, "generate")).bounds(rx, ry, 70, 16).build());
            addRenderableWidget(Button.builder(Component.literal("Clear"), b -> depotOp(hex, "clear")).bounds(rx + 74, ry, 50, 16).build());
            addRenderableWidget(Button.builder(Component.literal("Deploy"), b -> depotOp(hex, "deploy")).bounds(rx + 128, ry, 55, 16).build());
        }
        int row = ry + 24;
        JsonArray services = d.getAsJsonArray("services");
        for (int i = 0; i < services.size() && i < SERVICE_ROWS; i++) {
            var s = services.get(i).getAsJsonObject();
            int siding = s.get("siding").getAsInt(), index = s.get("index").getAsInt();
            int bx = rx + 190;
            addRenderableWidget(Button.builder(Component.literal("Hold"), b -> service(hex, "hold", siding, index)).bounds(bx, row, 36, 14).build());
            addRenderableWidget(Button.builder(Component.literal("Go"), b -> service(hex, "release", siding, index)).bounds(bx + 38, row, 26, 14).build());
            if (!visiting) {
                addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> service(hex, "cancel", siding, index)).bounds(bx + 66, row, 44, 14).build());
                addRenderableWidget(Button.builder(Component.literal("Undo"), b -> service(hex, "reinstate", siding, index)).bounds(bx + 112, row, 34, 14).build());
            }
            row += 16;
        }
        if (!visiting) {
            JsonArray trainRows = d.getAsJsonArray("trains");
            int trainsTop = ry + 24 + Math.min(services.size(), SERVICE_ROWS) * 16 + 6 + 12;
            for (int i = 0; i < trainRows.size() && i < TRAIN_ROWS; i++) {
                var t = trainRows.get(i).getAsJsonObject();
                if (t.get("state").getAsString().equals("parked")) continue;
                int tsiding = t.get("siding").getAsInt();
                long tindex = t.get("index").getAsLong();
                addRenderableWidget(Button.builder(Component.literal("Withdraw"), b -> send("{\"type\":\"withdraw\",\"depot\":\"" + hex + "\",\"siding\":" + tsiding + ",\"index\":" + tindex + "}")).bounds(rx + 330, trainsTop + i * 11 - 2, 54, 11).build());
            }
        }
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
        if (!snap.has("operators")) g.drawString(font, "Loading...", 12, 40, 0xAAAAAA);
        else if (!snap.get("mtrAvailable").getAsBoolean()) g.drawString(font, "MTR has no data for this dimension yet.", 12, 40, 0xFFAA55);
        else if (o == null && depots().isEmpty()) g.drawString(font, "You belong to no railway operator. Ask a server admin to add you.", 12, 40, 0xFFAA55);
        if (o != null) {
            g.drawString(font, o.get("name").getAsString() + "  [" + o.get("role").getAsString().toLowerCase().replace('_', ' ') + "]", 190, 2 + 0, 0x88CCFF);
            int stationsTop = Math.max(34 + Math.min(depots().size(), 10) * 18 + 14, 150);
            if (o.getAsJsonArray("stations").size() > 0) g.drawString(font, "Stations (dwell)", 12, stationsTop, 0xBBBBBB);
            int sy = stationsTop + 12;
            for (JsonElement e : o.getAsJsonArray("stations")) {
                var s = e.getAsJsonObject();
                g.drawString(font, s.get("name").getAsString() + " " + s.get("dwellSeconds").getAsLong() + "s", 12, sy + 3, 0xFFFFFF);
                sy += 16;
                if (sy > height - 40) break;
            }
        }
        var depots = depots();
        if (!depots.isEmpty()) {
            var d = depots.get(depotIndex);
            int rx = 200, ry = 34;
            g.drawString(font, d.get("name").getAsString() + "  vehicles " + d.get("vehicles").getAsInt() + "  generation " + d.get("generation").getAsString()
                    + (d.has("via") ? "  (visiting, agreement " + d.get("via").getAsString() + ")" : ""), rx, ry - 12, 0xFFFFFF);
            JsonArray services = d.getAsJsonArray("services");
            int row = ry + 24;
            for (int i = 0; i < services.size() && i < SERVICE_ROWS; i++) {
                var s = services.get(i).getAsJsonObject();
                String st = s.get("state").getAsString();
                int colour = st.equals("cancelled") ? 0xFF6666 : st.startsWith("hold") ? 0xFFCC55 : 0xDDDDDD;
                g.drawString(font, "s" + s.get("siding").getAsInt() + " #" + s.get("index").getAsInt() + "  in " + s.get("inSeconds").getAsLong() + "s  " + st, rx, row + 3, colour);
                row += 16;
            }
            row += 6;
            g.drawString(font, "Trains", rx, row, 0xBBBBBB);
            JsonArray trains = d.getAsJsonArray("trains");
            for (int i = 0; i < trains.size() && i < TRAIN_ROWS; i++) {
                var t = trains.get(i).getAsJsonObject();
                String line = t.get("state").getAsString().equals("parked") ? "parked  #" + t.get("index").getAsLong()
                        : t.get("state").getAsString() + " " + t.get("route").getAsString() + ": " + t.get("at").getAsString() + " > " + t.get("next").getAsString();
                g.drawString(font, line, rx, row + 12 + i * 11, 0xDDDDDD);
            }
        }
        if (!message.isEmpty()) g.drawString(font, message, 12, height - 14, messageOk ? 0x77DD77 : 0xFF7777);
        super.render(g, mx, my, pt);
    }
}
