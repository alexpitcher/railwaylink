package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.core.cancel.HoldBook;

/** The process-wide hold book shared by the MTR hook and the commands (one Minecraft server per JVM). */
public final class Holds {
    private static final HoldBook BOOK = new HoldBook();
    private Holds() {}
    public static HoldBook book() { return BOOK; }
}
