package io.github.alexpitcher.railwaylink.core.operator;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.operator.AgreementWatch.Kind;
import org.junit.jupiter.api.Test;

class AgreementWatchTest {
    static final String DIM = "minecraft/overworld";
    final OperatorRegistry reg = new OperatorRegistry();
    final AgreementWatch watch = new AgreementWatch();

    AgreementWatchTest() {
        reg.create("c", "a", "A", 0);
        reg.create("c", "b", "B", 0);
    }

    @Test void warnsOnceInsideTheWindowThenAnnouncesExpiryOnce() {
        long exp = 10 * AgreementWatch.WARN_MILLIS;
        reg.grantTrackAccess("c", "a", "b", DIM, exp, 0);
        assertTrue(watch.check(reg, 1000).isEmpty(), "far from expiry");
        var warn = watch.check(reg, exp - AgreementWatch.WARN_MILLIS + 1);
        assertEquals(1, warn.size());
        assertEquals(Kind.EXPIRING, warn.get(0).kind());
        assertTrue(watch.check(reg, exp - 5).isEmpty(), "only once");
        var gone = watch.check(reg, exp + 1000);
        assertEquals(1, gone.size());
        assertEquals(Kind.EXPIRED, gone.get(0).kind());
        assertTrue(watch.check(reg, exp + 2000).isEmpty());
    }

    @Test void neverEndingRevokedAndLongExpiredAreSilent() {
        reg.grantTrackAccess("c", "a", "b", DIM, 0, 0);
        var revoked = reg.grantTrackAccess("c", "b", "a", DIM, 5000, 0);
        reg.revokeAgreement("c", revoked.id(), 1);
        reg.grantTrackAccess("c", "a", "b", DIM, 100, 0);
        assertTrue(watch.check(reg, 3 * AgreementWatch.RECENT_MILLIS + 100).isEmpty(), "revoked, unlimited and long-expired are not announced");
    }
}
