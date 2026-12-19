package io.github.alexpitcher.railwaylink.core.operator;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Notices when agreements are about to lapse or have lapsed, once each. State is in memory: after a restart an agreement that is
 * still inside its warning window is warned about once more, and one that expired long ago is not announced. Pure Java.
 */
public final class AgreementWatch {
    public static final long WARN_MILLIS = 24L * 3_600_000L;
    public static final long RECENT_MILLIS = 10L * 60_000L;

    public enum Kind { EXPIRING, EXPIRED }

    public record Notice(Agreement agreement, Kind kind) {}

    private final Set<String> warned = new HashSet<>(), expired = new HashSet<>();

    /** Agreements that entered their warning window, or lapsed within the last ten minutes, since the last call. Revoked ones are never reported. */
    /** A new server starts with nothing warned or expired. */
    public synchronized void reset() { warned.clear(); expired.clear(); }

    public synchronized List<Notice> check(OperatorRegistry reg, long now) {
        List<Notice> out = new ArrayList<>();
        for (Agreement a : reg.agreements()) {
            if (a.revoked() || a.expiresMillis() == 0) continue;
            if (now >= a.expiresMillis()) {
                if (now - a.expiresMillis() <= RECENT_MILLIS && expired.add(a.id())) out.add(new Notice(a, Kind.EXPIRED));
            } else if (a.expiresMillis() - now <= WARN_MILLIS && warned.add(a.id())) {
                out.add(new Notice(a, Kind.EXPIRING));
            }
        }
        return out;
    }
}
