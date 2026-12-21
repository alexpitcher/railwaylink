package io.github.alexpitcher.railwaylink.client;

import io.github.alexpitcher.railwaylink.network.BindNet;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Setup for a workstation (pick the operator) or a station board (the station is the one it stands in; its operator is the station's
 * owner, shown for information). Changes are sent to the server, which decides.
 */
public final class BindScreen extends Screen {
    private final BindNet.Offer offer;
    private String selected;

    BindScreen(BindNet.Offer offer) {
        super(Component.translatable(offer.kind() == BindNet.Kind.WORKSTATION ? "railwaylink.bind.workstation" : "railwaylink.bind.board"));
        this.offer = offer;
        this.selected = offer.kind() == BindNet.Kind.WORKSTATION && offer.bound() ? offer.current() : null;
    }

    private boolean canSave() {
        return offer.kind() == BindNet.Kind.WORKSTATION ? selected != null : !offer.station().isEmpty();
    }

    @Override protected void init() {
        int w = Math.min(260, width - 16), x = (width - w) / 2, y = height / 2 - 60;
        if (offer.kind() == BindNet.Kind.WORKSTATION) {
            for (int i = 0; i < offer.operators().size() && i < 6; i++) {
                BindNet.Choice choice = offer.operators().get(i);
                String mark = choice.id().equals(selected) ? "\u25CF " : "\u25CB ";
                addRenderableWidget(Button.builder(Component.literal(mark + choice.name()), b -> { selected = choice.id(); rebuildWidgets(); })
                        .bounds(x, y + 20 + i * 22, w, 20).build());
            }
        }
        int by = y + 150;
        if (offer.bound()) button(Component.translatable("railwaylink.bind.unbind"), x, by, w / 3 - 2, () -> send(true, ""));
        button(Component.translatable("gui.cancel"), x + w / 3, by, w / 3 - 2, this::onClose);
        button(Component.translatable("gui.done"), x + 2 * w / 3, by, w / 3 - 2, () -> send(false, selected == null ? "" : selected)).active = canSave();
    }

    private Button button(Component label, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(label, b -> action.run()).bounds(x, y, w, 20).build());
    }

    private void send(boolean unbind, String operator) {
        BindClient.send(offer.kind(), offer.pos(), unbind, operator);
        onClose();
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        int w = Math.min(260, width - 16), x = (width - w) / 2, y = height / 2 - 60;
        g.drawCenteredString(font, title, width / 2, y, 0xffffff);
        if (offer.kind() == BindNet.Kind.WORKSTATION) {
            if (offer.operators().isEmpty()) g.drawString(font, Component.translatable("railwaylink.bind.no_operators"), x, y + 20, 0xffbb55);
            if (offer.bound()) g.drawString(font, Component.translatable("railwaylink.bind.bound_to", offer.current()), x, y + 140, 0xb6c9d4);
        } else {
            g.drawString(font, Component.translatable("railwaylink.bind.station", offer.station().isEmpty() ? "-" : offer.station()), x, y + 20, 0xffffff);
            g.drawString(font, Component.translatable("railwaylink.bind.owner", offer.owner().isEmpty() ? "-" : offer.owner()), x, y + 38, 0xb6c9d4);
            if (offer.station().isEmpty()) g.drawString(font, Component.translatable("railwaylink.bind.no_station"), x, y + 56, 0xffbb55);
        }
        super.render(g, mx, my, partial);
    }

    @Override public boolean isPauseScreen() { return false; }
}
