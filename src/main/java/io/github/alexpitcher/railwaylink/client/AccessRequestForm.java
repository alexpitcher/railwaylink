package io.github.alexpitcher.railwaylink.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Ask another company for access to its track. (Access to a station is asked from that station on the map.) The owner approves or declines; nothing changes until they do. */
final class AccessRequestForm extends Screen {
    private static final int[] HOURS = {0, 168, 720, 2160};
    private final DashboardScreen parent;
    private final JsonObject requester;
    private final List<String[]> owners = new ArrayList<>();
    private int owner, hours = 2;
    private Dropdown ownerBtn, hoursBtn;
    private Button sendBtn;

    AccessRequestForm(DashboardScreen parent, JsonObject requester) {
        super(Component.literal("Request track access for " + requester.get("name").getAsString()));
        this.parent = parent;
        this.requester = requester;
        for (JsonElement e : parent.snapshot().has("directory") ? parent.snapshot().getAsJsonArray("directory") : parent.snapshot().getAsJsonArray("operators")) {
            var o = e.getAsJsonObject();
            if (!o.get("id").getAsString().equals(requester.get("id").getAsString())) owners.add(new String[] {o.get("id").getAsString(), o.get("name").getAsString()});
        }
    }

    @Override protected void init() {
        int w = Math.min(260, width - 20), x = (width - w) / 2, y = height / 2 - 40;
        boolean ownerWasOpen = ownerBtn != null && ownerBtn.isOpen(), hoursWasOpen = hoursBtn != null && hoursBtn.isOpen();   // init() runs again on every resize
        var ownerNames = new java.util.ArrayList<String>();
        for (var o : owners) ownerNames.add(o[1]);
        ownerBtn = addRenderableWidget(new Dropdown(x, y, w, 20, "Ask: ", ownerNames.isEmpty() ? java.util.List.of("no other company") : ownerNames, owner, i -> owner = i));
        var hourNames = new java.util.ArrayList<String>();
        for (int hrs : HOURS) hourNames.add(hrs == 0 ? "until revoked" : hrs / 24 + " days");
        hoursBtn = addRenderableWidget(new Dropdown(x, y + 24, w, 20, "For: ", hourNames, hours, i -> hours = i));
        if (ownerWasOpen) ownerBtn.setOpen(true);
        if (hoursWasOpen) hoursBtn.setOpen(true);
        sendBtn = addRenderableWidget(Button.builder(Component.literal("Send request"), b -> submit()).bounds(x, y + 52, w / 2 - 2, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(x + w / 2 + 2, y + 52, w / 2 - 2, 20).build());
        refresh();
    }

    private void refresh() { sendBtn.active = !owners.isEmpty(); }

    private java.util.List<Dropdown> dropdowns() { return java.util.List.of(ownerBtn, hoursBtn); }

    private void submit() {
        if (owners.isEmpty()) return;
        JsonObject q = new JsonObject();
        q.addProperty("type", "access_request");
        q.addProperty("kind", "track");
        q.addProperty("requester", requester.get("id").getAsString());
        q.addProperty("owner", owners.get(owner)[0]);
        q.addProperty("hours", HOURS[hours]);
        parent.send(q);
        onClose();
    }

    @Override public void onClose() { minecraft.setScreen(parent); }

    @Override public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        int w = Math.min(260, width - 20), x = (width - w) / 2, y = height / 2 - 40;
        g.fill(x - 10, y - 24, x + w + 10, y + 84, 0xFF000000 | Palette.PANEL);
        g.renderOutline(x - 10, y - 24, w + 20, 108, Palette.PANEL_EDGE);
        g.drawCenteredString(font, font.plainSubstrByWidth(title.getString(), w), width / 2, y - 16, Palette.TEXT);
        super.render(g, mx, my, pt);
        for (var d : dropdowns()) d.renderPopup(g, mx, my, height);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        for (var d : dropdowns()) if (d.popupClick(mx, my, height)) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override public boolean mouseScrolled(double mx, double my, double delta) {
        for (var d : dropdowns()) if (d.popupScroll(mx, my, delta, height)) return true;
        return super.mouseScrolled(mx, my, delta);
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) { boolean any = false; for (var d : dropdowns()) if (d.isOpen()) { d.close(); any = true; } if (any) return true; }
        return super.keyPressed(key, scan, mods);
    }
}
