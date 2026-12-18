package io.github.alexpitcher.railwaylink.core.control;

import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import java.util.UUID;

/**
 * Cancel / reinstate one scheduled departure, after checking the actor owns the depot. Pure Java. Every attempt,
 * including refusals, goes to the audit trail. "Cancel" is pending until MTR next reaches that departure; the book
 * reports when it has applied.
 */
public final class ServiceControls {
    public enum Result { PENDING, ALREADY_PENDING, REINSTATED, NOT_CANCELLED, TOO_LATE_IN_PROGRESS, DENIED }

    private ServiceControls() {}

    /** @param actor audit label (player UUID string or "console") */
    public static Result cancel(OperatorRegistry reg, CancellationBook book, String actor, UUID player, boolean serverAdmin,
                                AssetRef depot, String dimension, long sidingId, int index, long now) {
        if (!reg.canControl(player, serverAdmin, depot)) {
            reg.log(actor, "denied", "cancel " + depot + " siding " + sidingId + " #" + index, now);
            return Result.DENIED;
        }
        var outcome = book.cancel(new CancellationBook.Key(dimension, sidingId, index));
        Result r = switch (outcome) {
            case ACCEPTED -> Result.PENDING;
            case ALREADY_PENDING -> Result.ALREADY_PENDING;
            case REJECTED_IN_PROGRESS -> Result.TOO_LATE_IN_PROGRESS;
            default -> throw new IllegalStateException("unexpected " + outcome);
        };
        reg.log(actor, "cancel", depot + " siding " + sidingId + " #" + index + " -> " + r, now);
        return r;
    }

    public static Result reinstate(OperatorRegistry reg, CancellationBook book, String actor, UUID player, boolean serverAdmin,
                                   AssetRef depot, String dimension, long sidingId, int index, long now) {
        if (!reg.canControl(player, serverAdmin, depot)) {
            reg.log(actor, "denied", "reinstate " + depot + " siding " + sidingId + " #" + index, now);
            return Result.DENIED;
        }
        var outcome = book.reinstate(new CancellationBook.Key(dimension, sidingId, index));
        Result r = switch (outcome) {
            case REINSTATED -> Result.REINSTATED;
            case NOT_CANCELLED -> Result.NOT_CANCELLED;
            case REJECTED_IN_PROGRESS -> Result.TOO_LATE_IN_PROGRESS;
            default -> throw new IllegalStateException("unexpected " + outcome);
        };
        reg.log(actor, "reinstate", depot + " siding " + sidingId + " #" + index + " -> " + r, now);
        return r;
    }
}
