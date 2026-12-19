package io.github.alexpitcher.railwaylink.client;

/** The administration screens' colours (ARGB): the same family as BorderLink's dashboard. */
final class Palette {
    static final int PANEL = 0xF0151A20, PANEL_EDGE = 0xFF2B333D, MAP_BG = 0xFF10161C, GRID = 0x22FFFFFF, GRID_MAJOR = 0x40FFFFFF;
    static final int TEXT = 0xFFE6EAF0, TEXT_DIM = 0xFF8C96A3, ACCENT = 0xFF4FA3FF, OK = 0xFF4CD964, WARN = 0xFFFFB020, BAD = 0xFFFF5A5A;
    static final int ROW_HOVER = 0x22FFFFFF, ROW_SELECTED = 0x3350A0FF, UNOWNED = 0xFF7D8794;

    private Palette() {}

    static int opaque(int rgb) { return 0xFF000000 | rgb; }
}
