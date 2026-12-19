package io.github.alexpitcher.railwaylink.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Grant another company a right over this one's services: hold/release, platform use at a station, or running over its track. Every choice is a cycle button; the server checks it all again. */
final class AgreementForm extends Screen {
    private static final String[][] KINDS = {{"platform", "Use our platforms"}, {"hold", "Hold our services"}, {"track", "Run over our track"}};
    private static final int[] HOURS = {0, 24, 72, 168, 720};
    private final DashboardScreen parent;
    private final JsonObject grantor;
    private final List<String[]> partners = new ArrayList<>(), stations = new ArrayList<>();
    private int kind, partner, station, hours;
    private Button kindBtn, partnerBtn, stationBtn, hoursBtn, createBtn;

    private String why() { return partners.isEmpty() ? "There is no other company yet." : ownStationNeeded() && stations.isEmpty() ? (KINDS[kind][0].equals("hold") ? "That company owns no station here." : "Your company owns no station here.") : null; }

    AgreementForm(DashboardScreen parent, JsonObject grantor) {
        super(Component.literal("New agreement for " + grantor.get("name").getAsString()));
        this.parent = parent;
        this.grantor = grantor;
        for (JsonElement e : parent.snapshot().has("directory") ? parent.snapshot().getAsJsonArray("directory") : parent.snapshot().getAsJsonArray("operators")) { var o = e.getAsJsonObject(); if (!o.get("id").getAsString().equals(grantor.get("id").getAsString())) partners.add(new String[]{o.get("id").getAsString(), o.get("name").getAsString()}); }
    }

    private boolean ownStationNeeded() { return !KINDS[kind][0].equals("track"); }

    /** Platform agreements are about this company's stations; hold agreements about the grantee's. */
    private void loadStations() {
        stations.clear();
        JsonObject owner = grantor;
        if (KINDS[kind][0].equals("hold") && !partners.isEmpty()) {
            for (JsonElement e : parent.snapshot().has("directory") ? parent.snapshot().getAsJsonArray("directory") : parent.snapshot().getAsJsonArray("operators")) if (e.getAsJsonObject().get("id").getAsString().equals(partners.get(partner)[0])) owner = e.getAsJsonObject();
        }
        if (owner.has("stations")) for (JsonElement e : owner.getAsJsonArray("stations")) stations.add(new String[]{e.getAsJsonObject().get("hex").getAsString(), e.getAsJsonObject().get("name").getAsString()});
        station = 0;
    }

    @Override protected void init() {
        loadStations();
        int w = Math.min(260, width - 20), x = (width - w) / 2, y = height / 2 - 70;
        kindBtn = addRenderableWidget(Button.builder(Component.empty(), b -> { kind = (kind + 1) % KINDS.length; loadStations(); refresh(); }).bounds(x, y, w, 20).build());
        partnerBtn = addRenderableWidget(Button.builder(Component.empty(), b -> { if (!partners.isEmpty()) { partner = (partner + 1) % partners.size(); loadStations(); refresh(); } }).bounds(x, y + 24, w, 20).build());
        stationBtn = addRenderableWidget(Button.builder(Component.empty(), b -> { if (!stations.isEmpty()) { station = (station + 1) % stations.size(); refresh(); } }).bounds(x, y + 48, w, 20).build());
        hoursBtn = addRenderableWidget(Button.builder(Component.empty(), b -> { hours = (hours + 1) % HOURS.length; refresh(); }).bounds(x, y + 72, w, 20).build());
        createBtn = addRenderableWidget(Button.builder(Component.literal("Create"), b -> submit()).bounds(x, y + 100, w / 2 - 2, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(x + w / 2 + 2, y + 100, w / 2 - 2, 20).build());
        refresh();
    }

    private void refresh() {
        kindBtn.setMessage(Component.literal("Agreement: " + KINDS[kind][1]));
        partnerBtn.setMessage(Component.literal("With: " + (partners.isEmpty() ? "(no other company)" : partners.get(partner)[1])));
        stationBtn.visible = ownStationNeeded();
        if (createBtn != null) { createBtn.active = why() == null; createBtn.setTooltip(why() == null ? null : net.minecraft.client.gui.components.Tooltip.create(Component.literal(why()))); }
        stationBtn.setMessage(Component.literal((KINDS[kind][0].equals("hold") ? "At their station: " : "At our station: ") + (stations.isEmpty() ? "(none owned)" : stations.get(station)[1])));
        hoursBtn.setMessage(Component.literal("Duration: " + (HOURS[hours] == 0 ? "until revoked" : HOURS[hours] % 24 == 0 ? HOURS[hours] / 24 + " days" : HOURS[hours] + " hours")));
    }

    private void submit() {
        if (partners.isEmpty() || (ownStationNeeded() && stations.isEmpty())) return;
        JsonObject q = new JsonObject();
        q.addProperty("type", "agreement_grant");
        q.addProperty("kind", KINDS[kind][0]);
        q.addProperty("grantor", grantor.get("id").getAsString());
        q.addProperty("grantee", partners.get(partner)[0]);
        if (ownStationNeeded()) q.addProperty("station", stations.get(station)[0]);
        q.addProperty("hours", HOURS[hours]);
        parent.send(q);
        onClose();
    }

    @Override public void onClose() { minecraft.setScreen(parent); }

    @Override public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        int w = Math.min(260, width - 20), x = (width - w) / 2, y = height / 2 - 70;
        g.fill(x - 10, y - 24, x + w + 10, y + 134, Palette.PANEL);
        g.renderOutline(x - 10, y - 24, w + 20, 158, Palette.PANEL_EDGE);
        g.drawCenteredString(font, font.plainSubstrByWidth(title.getString(), w), width / 2, y - 16, Palette.TEXT);
        super.render(g, mx, my, pt);
    }
}
