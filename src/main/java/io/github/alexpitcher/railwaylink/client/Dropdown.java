package io.github.alexpitcher.railwaylink.client;

import java.util.List;
import java.util.function.IntConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * A choice control: a button showing the current choice with a drawn triangle, which opens a list of all the choices beneath it. It replaces buttons that
 * stepped to the next choice on every click, where the options could not be seen. The owning screen must forward four things to it, so the open list sits
 * above the other widgets and takes their clicks: {@link #renderPopup} last in render, {@link #popupClick} first in mouseClicked, {@link #popupScroll} from
 * mouseScrolled and {@link #close} on Escape.
 */
final class Dropdown extends Button {
    private static final int ROW = 14;
    private final String prefix;
    private final List<String> options;
    private final IntConsumer onPick;
    private int selected;
    private boolean open;
    private int scroll;

    Dropdown(int x, int y, int w, int h, String prefix, List<String> options, int selected, IntConsumer onPick) {
        super(x, y, w, h, Component.empty(), b -> {}, DEFAULT_NARRATION);
        this.prefix = prefix;
        this.options = options;
        this.selected = Math.max(0, Math.min(selected, Math.max(0, options.size() - 1)));
        this.onPick = onPick;
        refreshLabel();
    }

    boolean isOpen() { return open; }
    int selected() { return selected; }
    int size() { return options.size(); }
    void close() { open = false; }
    /** A screen rebuilds its widgets on every resize; it carries an open list over by reopening the new one. */
    void setOpen(boolean on) { open = on && !options.isEmpty(); scroll = 0; }
    void setSelected(int i) { selected = Math.max(0, Math.min(i, Math.max(0, options.size() - 1))); refreshLabel(); }

    private void refreshLabel() {
        String t = options.isEmpty() ? "(none)" : options.get(selected);
        var f = Minecraft.getInstance().font;
        int room = getWidth() - 26 - f.width(prefix);
        if (f.width(t) > room) t = f.plainSubstrByWidth(t, Math.max(0, room - f.width("...")), false) + "...";
        setMessage(Component.literal(prefix + t));
    }

    @Override public void onPress() { if (!options.isEmpty()) { open = !open; scroll = 0; } }

    @Override protected void renderScrollingString(GuiGraphics g, net.minecraft.client.gui.Font f, int inset, int colour) {
        g.drawString(f, getMessage(), getX() + 6, getY() + (getHeight() - 8) / 2, colour);
    }

    @Override public void renderWidget(GuiGraphics g, int mx, int my, float pt) {
        super.renderWidget(g, mx, my, pt);
        arrow(g, getX() + getWidth() - 14, getY() + (getHeight() - 8) / 2, open);
    }

    private static void arrow(GuiGraphics g, int x, int y, boolean down) {
        if (down) { for (int i = 0; i < 4; i++) g.fill(x + i, y + 2 + i, x + 8 - i, y + 3 + i, 0xFFFFFFFF); }
        else { for (int i = 0; i < 4; i++) g.fill(x + 2 + i, y + i, x + 3 + i, y + 8 - i, 0xFFFFFFFF); }
    }

    private int visibleRows(int screenHeight) { return Math.max(1, Math.min(options.size(), (screenHeight - (getY() + getHeight() + 1) - 4) / ROW)); }
    private int top() { return getY() + getHeight() + 1; }

    void renderPopup(GuiGraphics g, int mx, int my, int screenHeight) {
        if (!open) return;
        var f = Minecraft.getInstance().font;
        int rows = visibleRows(screenHeight), y0 = top();
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(getX() - 1, y0 - 1, getX() + getWidth() + 1, y0 + rows * ROW + 1, 0xFFFFFFFF);
        g.fill(getX(), y0, getX() + getWidth(), y0 + rows * ROW, 0xFF202830);
        for (int r = 0; r < rows; r++) {
            int i = r + scroll;
            if (i >= options.size()) break;
            int ry = y0 + r * ROW;
            boolean hover = mx >= getX() && mx < getX() + getWidth() && my >= ry && my < ry + ROW;
            if (hover) g.fill(getX(), ry, getX() + getWidth(), ry + ROW, 0xFF3A4A5C);
            String t = options.get(i);
            int room = getWidth() - 22;
            if (f.width(t) > room) t = f.plainSubstrByWidth(t, Math.max(0, room - f.width("...")), false) + "...";
            g.drawString(f, t, getX() + 16, ry + 3, 0xFFFFFFFF);
            if (i == selected) tick(g, getX() + 4, ry + 3);
        }
        if (options.size() > rows) {   // there is more above or below: say so with the position of a thin bar
            int barH = Math.max(6, rows * ROW * rows / options.size()), barY = y0 + (rows * ROW - barH) * scroll / Math.max(1, options.size() - rows);
            g.fill(getX() + getWidth() - 3, barY, getX() + getWidth() - 1, barY + barH, 0xFF8899AA);
        }
        g.pose().popPose();
    }

    private static void tick(GuiGraphics g, int x, int y) {
        g.fill(x + 1, y + 4, x + 2, y + 5, 0xFF55FF55); g.fill(x + 2, y + 5, x + 3, y + 6, 0xFF55FF55); g.fill(x + 3, y + 4, x + 4, y + 5, 0xFF55FF55);
        g.fill(x + 4, y + 3, x + 5, y + 4, 0xFF55FF55); g.fill(x + 5, y + 2, x + 6, y + 3, 0xFF55FF55); g.fill(x + 6, y + 1, x + 7, y + 2, 0xFF55FF55);
    }

    /** True when the click was used: a pick, or the click that closed the list by landing on the header. A click anywhere else closes the list and passes on. */
    boolean popupClick(double mx, double my, int screenHeight) {
        if (!open) return false;
        int rows = visibleRows(screenHeight), y0 = top();
        if (mx >= getX() && mx < getX() + getWidth() && my >= y0 && my < y0 + rows * ROW) {
            int i = (int) ((my - y0) / ROW) + scroll;
            if (i >= 0 && i < options.size()) { selected = i; refreshLabel(); open = false; onPick.accept(i); }
            return true;
        }
        open = false;
        return mx >= getX() && mx < getX() + getWidth() && my >= getY() && my < getY() + getHeight();
    }

    boolean popupScroll(double mx, double my, double delta, int screenHeight) {
        if (!open) return false;
        int rows = visibleRows(screenHeight);
        if (options.size() <= rows) return true;
        scroll = Math.max(0, Math.min(options.size() - rows, scroll - (int) Math.signum(delta)));
        return true;
    }

    /** Showcase: a real click on the nth listed choice; false when the list is closed or there is no such row. */
    boolean clickOption(int n, int screenHeight) {
        if (!open || n < 0 || n >= Math.min(options.size(), visibleRows(screenHeight))) return false;
        return popupClick(getX() + getWidth() / 2.0, top() + n * ROW + ROW / 2.0, screenHeight);
    }
}
