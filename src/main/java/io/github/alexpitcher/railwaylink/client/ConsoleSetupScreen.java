package io.github.alexpitcher.railwaylink.client;
// Adapted from BorderLink client.ConsoleSetupScreen at 0ade85ad: pick the company and what each screen shows.

import io.github.alexpitcher.railwaylink.network.DashboardNet;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Configuration only. All routine monitoring and dispatch stays on the physical surfaces. */
public final class ConsoleSetupScreen extends Screen {
    private record Choice(String key, String name) {}
    private final CompoundTag source;
    private final char[] layout;
    private final List<Choice> options;
    private String selected;
    private int page;
    private static final int PAGE = 4;

    ConsoleSetupScreen(CompoundTag t) {
        super(Component.translatable("railwaylink.console.setup"));
        source = t;
        layout = t.getString("layout").toCharArray();
        options = t.getList("options", Tag.TAG_COMPOUND).stream().map(x -> (CompoundTag) x).map(x -> new Choice(x.getString("key"), x.getString("name"))).toList();
        selected = t.getString("scope");
        for (int i = 0; i < options.size(); i++) if (options.get(i).key().equals(selected)) { page = i / PAGE; break; }
    }

    private static Component tr(String id) { return Component.translatable("railwaylink.console." + id); }

    private Button button(Component label, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(label, b -> action.run()).bounds(x, y, w, 20).build());
    }

    @Override protected void init() {
        int w = Math.min(360, width - 16), x = (width - w) / 2, y = height / 2 - 111;
        int third = (w - 6) / 3;
        for (int i = 0; i < 3; i++) {
            int index = i;
            button(tr("page" + layout[i]), x + i * (third + 3), y + 32, third, () -> { layout[index] = (char) ('0' + (layout[index] - '0' + 1) % 5); rebuildWidgets(); });
        }
        for (int i = 0; i < PAGE && page * PAGE + i < options.size(); i++) {
            Choice choice = options.get(page * PAGE + i);
            final boolean chosen = choice.key().equals(selected);
            addRenderableWidget(new Button(x, y + 74 + i * 22, w, 20, Component.literal(font.plainSubstrByWidth(choice.name(), w - 34)), b -> { selected = choice.key(); rebuildWidgets(); }, java.util.function.Supplier::get) {
                @Override public void renderWidget(GuiGraphics g, int mx, int my, float pt) { super.renderWidget(g, mx, my, pt); Icons.radio(g, getX() + 6, getY() + 6, chosen); }
            });
        }
        for (int dir : new int[] {-1, 1}) {
            boolean can = dir < 0 ? page > 0 : (page + 1) * PAGE < options.size();
            var pager = new Button(dir < 0 ? x : x + w - 24, y + 163, 24, 20, Component.literal(dir < 0 ? "Previous page" : "Next page"), b -> { page += dir; rebuildWidgets(); }, java.util.function.Supplier::get) {
                @Override protected void renderScrollingString(GuiGraphics g, net.minecraft.client.gui.Font f, int inset, int colour) {}
                @Override public void renderWidget(GuiGraphics g, int mx, int my, float pt) { super.renderWidget(g, mx, my, pt); Icons.chevron(g, getX() + 10, getY() + 5, dir, active ? 0xFFFFFFFF : 0xFF707070); }
            };
            pager.active = can;
            addRenderableWidget(pager);
        }
        button(Component.translatable("gui.cancel"), x, y + 192, w / 2 - 2, this::onClose);
        button(Component.translatable("gui.done"), x + w / 2 + 2, y + 192, w / 2 - 2, () -> {
            DashboardNet.CHANNEL.sendToServer(new DashboardNet.ConsoleSetup(BlockPos.of(source.getLong("pos")), source.getUUID("desk"), String.valueOf(layout), selected));
            onClose();
        }).active = !selected.isEmpty();
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        int w = Math.min(360, width - 16), x = (width - w) / 2, y = height / 2 - 111;
        g.drawCenteredString(font, title, width / 2, y, 0xffffff);
        for (int i = 0; i < 3; i++) g.drawCenteredString(font, tr("position" + i), x + w * (2 * i + 1) / 6, y + 19, 0xb6c9d4);
        g.drawString(font, Component.translatable("railwaylink.console.company", selected.isEmpty() ? "-" : options.stream().filter(c -> c.key().equals(selected)).map(Choice::name).findFirst().orElse(selected)), x, y + 60, 0xffffff);
        g.drawCenteredString(font, (page + 1) + " / " + Math.max(1, (options.size() + PAGE - 1) / PAGE), width / 2, y + 170, 0xffffff);
        if (options.isEmpty()) g.drawCenteredString(font, tr("empty"), width / 2, y + 108, 0xffbb55);
        super.render(g, mx, my, partial);
    }

    @Override public boolean isPauseScreen() { return false; }
}
