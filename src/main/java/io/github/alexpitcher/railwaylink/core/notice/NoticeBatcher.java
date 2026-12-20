package io.github.alexpitcher.railwaylink.core.notice;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntFunction;

/**
 * Stops a bulk change from flooding a player's chat. The first notice of a kind for a player goes out at once, unchanged, so an individual alert is as
 * prompt and as specific as ever. Further notices of that kind within the window are not sent one by one: they are counted, and when the window closes the
 * player gets a single "N more ..." line. The same departure announced twice in a window is counted once. Pure Java: the caller supplies the clock
 * (game ticks), so it is deterministic to test.
 */
public final class NoticeBatcher {
    public record Line(UUID player, String text) {}

    private record Key(UUID player, String group) {}

    private static final class Group {
        final long opened;
        final IntFunction<String> more;
        final Set<Integer> seen = new HashSet<>();
        int extra;
        Group(long opened, IntFunction<String> more) { this.opened = opened; this.more = more; }
    }

    private final long window;
    private final Map<Key, Group> open = new LinkedHashMap<>();

    /** @param windowTicks how long a kind of notice stays folded once announced */
    public NoticeBatcher(long windowTicks) { this.window = Math.max(1, windowTicks); }

    /**
     * @param group           what counts as "the same kind" for this player (company, event type, depot, reason)
     * @param departureIndex  the departure the notice is about, to drop repeats of the same one
     * @param more            the summary for the notices folded away, given their number; null means they are dropped without a summary
     * @return the line to send now, or null when it was folded into an open window
     */
    public String offer(long now, UUID player, String group, int departureIndex, String text, IntFunction<String> more) {
        var key = new Key(player, group);
        var g = open.get(key);
        if (g == null) {
            g = new Group(now, more);
            g.seen.add(departureIndex);
            open.put(key, g);
            return text;
        }
        if (g.seen.add(departureIndex)) g.extra++;
        return null;
    }

    /** Closes the windows that have run their course and returns the summaries they owe. Call it every tick or two. */
    public List<Line> expire(long now) {
        List<Line> out = new ArrayList<>();
        var it = open.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            var g = e.getValue();
            if (now - g.opened < window) continue;
            it.remove();
            if (g.extra > 0 && g.more != null) out.add(new Line(e.getKey().player(), g.more.apply(g.extra)));
        }
        return out;
    }

    public int openWindows() { return open.size(); }
}
