package io.github.alexpitcher.railwaylink.core.control;

import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import java.util.UUID;

/**
 * Authorisation and audit for the operational controls that act on whole assets rather than on one departure: a depot's
 * generate / clear / deploy (the depot's operator) and a station's platform dwell time (the station's operator). Pure Java.
 * The MTR effect is applied by the caller only for {@link Result#ACCEPTED}.
 */
public final class OperationControls {
    public enum DepotOp { GENERATE, CLEAR, DEPLOY }

    public enum Result { ACCEPTED, DENIED, INVALID }

    public static final int MIN_DWELL_SECONDS = 1;
    public static final int MAX_DWELL_SECONDS = 600;

    private OperationControls() {}

    public static Result depot(OperatorRegistry reg, String actor, UUID player, boolean serverAdmin, AssetRef depot, DepotOp op, long now) {
        if (depot.kind() != AssetRef.Kind.DEPOT) return Result.INVALID;
        if (!reg.canControl(player, serverAdmin, depot)) {
            reg.log(actor, "denied", op.name().toLowerCase() + " " + depot, now);
            return Result.DENIED;
        }
        reg.log(actor, op.name().toLowerCase(), depot.toString(), now);
        return Result.ACCEPTED;
    }

    /** Taking one running train out of service: the depot's operator (or a server admin). */
    public static Result withdraw(OperatorRegistry reg, String actor, UUID player, boolean serverAdmin, AssetRef depot, int siding, long departureIndex, long now) {
        if (depot.kind() != AssetRef.Kind.DEPOT) return Result.INVALID;
        if (!reg.canControl(player, serverAdmin, depot)) {
            reg.log(actor, "denied", "withdraw " + depot + " s" + siding + " #" + departureIndex, now);
            return Result.DENIED;
        }
        reg.log(actor, "withdraw", depot + " s" + siding + " #" + departureIndex, now);
        return Result.ACCEPTED;
    }

    /** Dwell time is a station operation: only the operator that owns the station (or a server admin) may change it. */
    public static Result dwell(OperatorRegistry reg, String actor, UUID player, boolean serverAdmin, AssetRef station, int seconds, long now) {
        if (station.kind() != AssetRef.Kind.STATION || seconds < MIN_DWELL_SECONDS || seconds > MAX_DWELL_SECONDS) return Result.INVALID;
        if (!reg.canControl(player, serverAdmin, station)) {
            reg.log(actor, "denied", "dwell " + station + " " + seconds + "s", now);
            return Result.DENIED;
        }
        reg.log(actor, "dwell", station + " " + seconds + "s", now);
        return Result.ACCEPTED;
    }
}
