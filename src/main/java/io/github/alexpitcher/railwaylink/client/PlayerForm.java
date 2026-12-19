package io.github.alexpitcher.railwaylink.client;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Add a player to a company's staff by name, as administrator or dispatcher. */
final class PlayerForm extends Screen {
    private final DashboardScreen parent;
    private final String operator;
    private EditBox player;
    private boolean admin;

    PlayerForm(DashboardScreen parent, String operator) {
        super(Component.literal("Add staff to " + operator));
        this.parent = parent;
        this.operator = operator;
    }

    @Override protected void init() {
        int w = Math.min(240, width - 20), x = (width - w) / 2, y = height / 2 - 40;
        player = addRenderableWidget(new EditBox(font, x, y + 12, w, 18, Component.literal("Player")));
        player.setMaxLength(16);
        Button role = addRenderableWidget(Button.builder(Component.literal("Role: dispatcher"), b -> { admin = !admin; b.setMessage(Component.literal("Role: " + (admin ? "administrator" : "dispatcher"))); }).bounds(x, y + 38, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Add"), b -> submit()).bounds(x, y + 66, w / 2 - 2, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(x + w / 2 + 2, y + 66, w / 2 - 2, 20).build());
        setInitialFocus(player);
    }

    private void submit() {
        JsonObject q = new JsonObject();
        q.addProperty("type", "member_set");
        q.addProperty("operator", operator);
        q.addProperty("player", player.getValue().trim());
        q.addProperty("role", admin ? "admin" : "dispatcher");
        parent.send(q);
        onClose();
    }

    @Override public void onClose() { minecraft.setScreen(parent); }

    @Override public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        int w = Math.min(240, width - 20), x = (width - w) / 2, y = height / 2 - 40;
        g.fill(x - 10, y - 24, x + w + 10, y + 96, Palette.PANEL);
        g.renderOutline(x - 10, y - 24, w + 20, 120, Palette.PANEL_EDGE);
        g.drawCenteredString(font, title, width / 2, y - 16, Palette.TEXT);
        g.drawString(font, "Player name", x, y + 1, Palette.TEXT_DIM, false);
        super.render(g, mx, my, pt);
    }
}
