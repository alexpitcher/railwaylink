package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;

/** The identity a client sends for a departure: its siding id and the time of day at that index, read from MTR now. */
final class StaleIds {
    private StaleIds() {}

    static String ident(String dim, long sidingId, int index) {
        for (var d : MtrNetwork.depots(dim)) for (var s : d.sidings()) if (s.id() == sidingId) {
            long dep = index >= 0 && index < s.departures().length ? s.departures()[index] : -1;
            long due = -1;
            for (var u : MtrNetwork.upcoming(dim, d.ref().mtrId(), 500)) if (u.sidingId() == sidingId && u.index() == index) due = System.currentTimeMillis() + u.inMillis();
            return "\"sid\":\"" + Long.toHexString(sidingId) + "\",\"dep\":" + dep + ",\"due\":" + due;
        }
        return "\"sid\":\"" + Long.toHexString(sidingId) + "\",\"dep\":-1";
    }

    /** Adds the identity fields to a request JSON that ends with a closing brace. */
    static String stamped(String json, String dim, long sidingId, int index) { return json.substring(0, json.length() - 1) + "," + ident(dim, sidingId, index) + "}"; }
}
