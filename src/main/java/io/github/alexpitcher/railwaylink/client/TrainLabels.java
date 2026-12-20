package io.github.alexpitcher.railwaylink.client;

/**
 * Names a vehicle row in the depot inspector. MTR reports a departure index of -1 for a vehicle that has no departure assigned (one parked in the depot),
 * so the index is only a name when it is not negative. Nothing here is invented: a parked vehicle is told apart by its siding and its place among the
 * parked vehicles of that siding, which is all the data there is.
 */
final class TrainLabels {
    private TrainLabels() {}

    /** @param nth which parked vehicle this is in its siding, from 1; @param ofSiding how many are parked in that siding */
    static String parked(int siding, int nth, int ofSiding) {
        StringBuilder b = new StringBuilder("Parked train");
        if (ofSiding > 1) b.append(' ').append(Math.max(1, nth));
        if (siding > 0) b.append(" (siding ").append(siding).append(')');
        return b.toString();
    }

    /** A vehicle on the line: its departure number when it has one, otherwise its siding. */
    static String running(int siding, long departureIndex) {
        if (departureIndex >= 0) return "Train " + departureIndex;
        return siding > 0 ? "Train (siding " + siding + ")" : "Train";
    }
}
