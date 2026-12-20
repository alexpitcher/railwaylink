package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.AgreementWatch;

/** Once a minute, turns agreements entering their last day or lapsing into events (and, via {@link NoticeDelivery}, chat to both operators' staff). */
public final class AgreementNotices {
    private static final AgreementWatch WATCH = new AgreementWatch();

    private AgreementNotices() {}

    public static void reset() { WATCH.reset(); }

    public static void tick(long now) {
        for (var e : ServerState.operators().drainEnded()) {
            var a = e.agreement();
            Events.publish(ServiceEvent.of(ServiceEvent.Type.AGREEMENT_EXPIRED, ServiceEvent.Status.CONFIRMED, a.station().dimension(), "agreement:" + a.id(), -1, -1, a.grantor(), null,
                    a.kind() + " " + a.grantor() + " -> " + a.grantee() + " has ended: " + e.reason() + ". A new agreement is needed if it is claimed again"));
        }
        for (var n : WATCH.check(ServerState.operators(), now)) {
            var a = n.agreement();
            Events.publish(ServiceEvent.of(n.kind() == AgreementWatch.Kind.EXPIRING ? ServiceEvent.Type.AGREEMENT_EXPIRING : ServiceEvent.Type.AGREEMENT_EXPIRED,
                    ServiceEvent.Status.CONFIRMED, a.station().dimension(), "agreement:" + a.id(), -1, -1, a.grantor(), null,
                    a.kind() + " " + a.grantor() + " -> " + a.grantee() + (n.kind() == AgreementWatch.Kind.EXPIRING ? " expires within a day" : " has expired")));
        }
    }
}
