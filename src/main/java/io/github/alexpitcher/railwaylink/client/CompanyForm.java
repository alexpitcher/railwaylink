package io.github.alexpitcher.railwaylink.client;

import com.google.gson.JsonObject;
import io.github.alexpitcher.railwaylink.core.operator.Operator;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Create or edit a company: name, id (fixed once created) and map colour. The server validates everything again. */
final class CompanyForm extends Screen {
    private final DashboardScreen parent;
    private final JsonObject existing;
    private EditBox name, id;
    private int colour;

    CompanyForm(DashboardScreen parent, JsonObject existing) {
        super(Component.literal(existing == null ? "New company" : "Edit company"));
        this.parent = parent;
        this.existing = existing;
        this.colour = existing == null ? Operator.PALETTE[1] : existing.get("colour").getAsInt();
    }

    @Override protected void init() {
        int w = Math.min(260, width - 20), x = (width - w) / 2, y = height / 2 - 70;
        name = addRenderableWidget(new EditBox(font, x, y + 12, w, 18, Component.literal("Name")));
        name.setValue(existing == null ? "" : existing.get("name").getAsString());
        name.setMaxLength(48);
        id = addRenderableWidget(new EditBox(font, x, y + 48, w, 18, Component.literal("Id")));
        id.setMaxLength(24);
        id.setValue(existing == null ? "" : existing.get("id").getAsString());
        id.setEditable(existing == null);
        if (existing == null) name.setResponder(t -> { if (id.getValue().isEmpty() || id.getValue().equals(slug(lastName))) { id.setValue(slug(t)); } lastName = t; });
        for (int i = 0; i < Operator.PALETTE.length; i++) {
            int c = Operator.PALETTE[i];
            addRenderableWidget(new Swatch(x + i * 26, y + 84, c));
        }
        addRenderableWidget(Button.builder(Component.literal(existing == null ? "Create" : "Save"), b -> submit()).bounds(x, y + 116, w / 2 - 2, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(x + w / 2 + 2, y + 116, w / 2 - 2, 20).build());
        setInitialFocus(name);
    }

    private String lastName = "";

    private static String slug(String s) { return s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", ""); }

    private final class Swatch extends Button {
        final int rgb;
        Swatch(int x, int y, int rgb) { super(x, y, 22, 22, Component.empty(), b -> colour = rgb, DEFAULT_NARRATION); this.rgb = rgb; }
        @Override public void renderWidget(GuiGraphics g, int mx, int my, float pt) {
            g.fill(getX(), getY(), getX() + 22, getY() + 22, Palette.opaque(rgb));
            if (colour == rgb) g.renderOutline(getX() - 2, getY() - 2, 26, 26, 0xFFFFFFFF);
        }
    }

    private void submit() {
        JsonObject q = new JsonObject();
        q.addProperty("type", existing == null ? "operator_create" : "operator_edit");
        q.addProperty(existing == null ? "id" : "operator", id.getValue().trim());
        q.addProperty("name", name.getValue().trim());
        q.addProperty("colour", colour);
        parent.send(q);
        onClose();
    }

    @Override public void onClose() { minecraft.setScreen(parent); }

    @Override public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        int w = Math.min(260, width - 20), x = (width - w) / 2, y = height / 2 - 70;
        g.fill(x - 10, y - 24, x + w + 10, y + 148, Palette.PANEL);
        g.renderOutline(x - 10, y - 24, w + 20, 172, Palette.PANEL_EDGE);
        g.drawCenteredString(font, title, width / 2, y - 16, Palette.TEXT);
        g.drawString(font, "Name", x, y + 1, Palette.TEXT_DIM, false);
        g.drawString(font, existing == null ? "Id (used in commands; cannot change later)" : "Id (fixed)", x, y + 37, Palette.TEXT_DIM, false);
        g.drawString(font, "Colour on the map", x, y + 73, Palette.TEXT_DIM, false);
        super.render(g, mx, my, pt);
    }
}
