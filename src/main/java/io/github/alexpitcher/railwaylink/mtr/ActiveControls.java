package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Every cancel and hold in force for a depot, wherever it falls in the timetable (the "next departures" window can miss one). */
public final class ActiveControls {
    public record Entry(int sidingOrdinal, long sidingId, int index, long inMillis, String kind, String state) {}

    private ActiveControls() {}

    public static List<Entry> of(String dim, long depotId) {
        var cancels = Cancellations.book().allKeys();
        var holds = Holds.book().snapshot();
        List<Entry> out = new ArrayList<>();
        var depot = MtrNetwork.depots(dim).stream().filter(d -> d.ref().mtrId() == depotId).findFirst().orElse(null);
        if (depot == null) return out;
        for (var s : depot.sidings()) {
            for (var k : cancels) if (k.dimension().equals(dim) && k.sidingId() == s.id())
                out.add(new Entry(s.ordinal(), s.id(), k.departureIndex(), MtrNetwork.untilDeparture(dim, s.id(), k.departureIndex()), "cancelled", Cancellations.book().stateOf(k).name().toLowerCase(Locale.ROOT).replace('_', ' ')));
            holds.forEach((k, st) -> {
                if (k.dimension().equals(dim) && k.sidingId() == s.id())
                    out.add(new Entry(s.ordinal(), s.id(), k.departureIndex(), MtrNetwork.untilDeparture(dim, s.id(), k.departureIndex()), "hold", st.name().toLowerCase(Locale.ROOT)));
            });
        }
        out.sort(Comparator.comparingInt(Entry::sidingOrdinal).thenComparingInt(Entry::index));
        return out;
    }
}
