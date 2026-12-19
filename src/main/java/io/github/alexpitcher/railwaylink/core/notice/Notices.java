package io.github.alexpitcher.railwaylink.core.notice;

import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.Operator;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Who is told about a service event, and what. Only CONFIRMED events produce notices: a request that MTR has not carried out is never
 * announced. Operator staff get the operational wording (with the reason); passengers, when public announcements are on, get plain
 * wording. Pure Java.
 */
public final class Notices {
    private Notices() {}

    /** @param subject what to call the service, e.g. the depot's name */
    public static String operatorText(ServiceEvent e, String subject) {
        if (e.status() != ServiceEvent.Status.CONFIRMED) return null;
        return switch (e.type()) {
            case DEPARTURE_CANCELLED -> subject + " departure #" + e.departureIndex() + " cancelled";
            case DEPARTURE_HELD -> subject + " departure #" + e.departureIndex() + " held at the depot";
            case DEPARTURE_RELEASED -> subject + " departure #" + e.departureIndex() + " released, leaving late";
            case DEPARTURE_HOLD_WITHDRAWN -> subject + " departure #" + e.departureIndex() + " hold withdrawn; it runs on time";
            case DEPARTURE_BLOCKED -> subject + " departure #" + e.departureIndex() + " did not run: " + e.detail();
            default -> null;
        };
    }

    public static String passengerText(ServiceEvent e, String subject) {
        if (e.status() != ServiceEvent.Status.CONFIRMED) return null;
        return switch (e.type()) {
            case DEPARTURE_CANCELLED, DEPARTURE_BLOCKED -> "A " + subject + " service has been cancelled";
            case DEPARTURE_HELD -> "A " + subject + " service is being held and will leave late";
            case DEPARTURE_RELEASED -> "A " + subject + " service is leaving late";
            default -> null;
        };
    }

    /**
     * @param online players currently in the event's dimension
     * @return who gets which line: members of the owning operator the operational text, everyone else the passenger text if public
     */
    public static Map<UUID, String> recipients(OperatorRegistry reg, ServiceEvent e, String subject, Collection<UUID> online, boolean publicAnnouncements) {
        Map<UUID, String> out = new LinkedHashMap<>();
        String ops = operatorText(e, subject), pax = passengerText(e, subject);
        if (ops == null) return out;
        Operator owner = e.operator() == null ? null : reg.get(e.operator()).orElse(null);
        for (UUID p : online) {
            if (owner != null && owner.members().containsKey(p)) out.put(p, "[" + owner.name() + "] " + ops);
            else if (publicAnnouncements && pax != null) out.put(p, pax);
        }
        return out;
    }
}
