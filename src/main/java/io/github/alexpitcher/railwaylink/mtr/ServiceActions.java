package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.control.ServiceControls;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.Agreement;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import java.util.UUID;

/**
 * The one path every front end (commands, the dashboard) uses to cancel, reinstate, hold or release a departure: who may,
 * the control itself, and the service event it means for the rest of the railway.
 */
public final class ServiceActions {
    public enum Action { CANCEL, REINSTATE, HOLD, RELEASE }

    /** @param label audit label (player UUID string or "console") */
    public record Actor(UUID id, String label, boolean serverAdmin) {}

    private ServiceActions() {}

    /**
     * The station agreement that lets this actor hold or release the depot's departures, or null. Only consulted when the actor
     * does not own the depot's service themselves, and only for hold and release.
     */
    public static Agreement authority(Action act, Actor who, AssetRef depot, String dim) {
        var reg = ServerState.operators();
        if (act != Action.HOLD && act != Action.RELEASE) return null;
        if (reg.canControl(who.id(), who.serverAdmin(), depot)) return null;
        long now = System.currentTimeMillis();
        if (!depot.dimension().equals(dim)) return null;
        return reg.agreements().stream().filter(a -> a.kind() == Agreement.Kind.HOLD && reg.get(a.grantee()).map(g -> g.members().containsKey(who.id())).orElse(false) && covers(a, depot, dim, now)).findFirst().orElse(null);
    }

    /**
     * Whether this agreement lets its grantee hold/release the depot's departures right now. The single rule used both to authorise an
     * action and to decide what the dashboard offers: an active HOLD agreement, same dimension throughout, the depot still owned by the
     * grantor, the station still owned by the grantee, and every service of the depot calling at the station.
     */
    public static boolean covers(Agreement a, AssetRef depot, String dim, long now) {
        var reg = ServerState.operators();
        if (a.kind() != Agreement.Kind.HOLD || !a.activeAt(now)) return false;
        if (!a.station().dimension().equals(dim) || !depot.dimension().equals(dim)) return false;
        if (!reg.ownerOf(depot).map(o -> o.id().equals(a.grantor())).orElse(false)) return false;
        if (!reg.get(a.grantee()).map(g -> g.assets().contains(a.station())).orElse(false)) return false;
        return MtrNetwork.depotServesStation(dim, depot.mtrId(), a.station().mtrId());
    }

    public static boolean permitted(Action act, Actor who, AssetRef depot, String dim) {
        return ServerState.operators().canControl(who.id(), who.serverAdmin(), depot) || authority(act, who, depot, dim) != null;
    }

    /** Runs the control (recording the audit trail) and publishes the matching service event. */
    public static ServiceControls.Result apply(Action act, Actor who, AssetRef depot, String dim, long sidingId, int index, Agreement via) {
        var reg = ServerState.operators();
        long now = System.currentTimeMillis();
        var res = switch (act) {
            case CANCEL -> ServiceControls.cancel(reg, Cancellations.book(), Holds.book(), who.label(), who.id(), who.serverAdmin(), depot, dim, sidingId, index, now);
            case REINSTATE -> ServiceControls.reinstate(reg, Cancellations.book(), who.label(), who.id(), who.serverAdmin(), depot, dim, sidingId, index, now);
            case HOLD -> ServiceControls.hold(reg, Cancellations.book(), Holds.book(), who.label(), who.id(), who.serverAdmin(), depot, dim, sidingId, index, now, via);
            case RELEASE -> ServiceControls.release(reg, Holds.book(), who.label(), who.id(), who.serverAdmin(), depot, dim, sidingId, index, now, via);
        };
        if (res == ServiceControls.Result.PENDING || res == ServiceControls.Result.HOLD_PENDING) IntentPins.pin(dim, sidingId, index);
        emit(act, res, depot, dim, sidingId, index, who.label(), via);
        return res;
    }

    /** Publishes what an accepted control means for other systems. Refusals and no-ops publish nothing. */
    static void emit(Action act, ServiceControls.Result res, AssetRef depot, String dim, long sidingId, int index, String actor, Agreement via) {
        ServiceEvent.Type type;
        ServiceEvent.Status status = ServiceEvent.Status.REQUESTED;
        String detail = via == null ? "requested" : "requested under agreement " + via.id();
        switch (act) {
            case CANCEL -> {
                if (res == ServiceControls.Result.CANCELLED_WHILE_HELD) { status = ServiceEvent.Status.CONFIRMED; detail = "cancelled while held: the vehicle stays parked"; }
                else if (res != ServiceControls.Result.PENDING) return;
                type = ServiceEvent.Type.DEPARTURE_CANCELLED;
            }
            case REINSTATE -> { if (res != ServiceControls.Result.REINSTATED) return; type = ServiceEvent.Type.DEPARTURE_REINSTATED; status = ServiceEvent.Status.CONFIRMED; detail = "cancellation removed"; }
            case HOLD -> { if (res != ServiceControls.Result.HOLD_PENDING) return; type = ServiceEvent.Type.DEPARTURE_HELD; }
            case RELEASE -> {
                if (res == ServiceControls.Result.HOLD_WITHDRAWN) { status = ServiceEvent.Status.CONFIRMED; detail = "withdrawn before it fell due"; }
                else if (res != ServiceControls.Result.RELEASING) return;
                type = ServiceEvent.Type.DEPARTURE_RELEASED;
            }
            default -> { return; }
        }
        Events.publish(ServiceEvent.of(type, status, dim, "depot:" + Long.toHexString(depot.mtrId()), sidingId, index, Events.ownerOf(depot), actor, detail));
    }
}
