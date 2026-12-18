package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;

/** The one shared book of cancelled departures for this server; the MTR hooks and the controls both use it. */
public final class Cancellations {
    private static final CancellationBook BOOK = new CancellationBook();

    private Cancellations() {}

    public static CancellationBook book() { return BOOK; }
}
