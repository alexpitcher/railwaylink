package io.github.alexpitcher.railwaylink.core.control;

import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.core.cancel.HoldBook;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import java.util.UUID;

/**
 * Cancel / reinstate / hold / release one scheduled departure, after checking the actor owns the depot. Pure Java. Every
 * attempt, including refusals, goes to the audit trail. A cancel or hold is pending until MTR next reaches that departure.
 */
public final class ServiceControls {
    public enum Result {
        PENDING, ALREADY_PENDING, REINSTATED, NOT_CANCELLED, TOO_LATE_IN_PROGRESS, DENIED,
        HOLD_PENDING, ALREADY_HELD, RELEASING, HOLD_WITHDRAWN, ALREADY_RELEASING, NOT_HELD, IS_CANCELLED, CANCELLED_WHILE_HELD
    }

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

    /**
     * Cancels one occurrence, and cancellation wins over a hold on it: a hold that has not fallen due is dropped and the cancellation
     * proceeds; a departure already held (or released but not yet started) is over, its vehicle stays parked and nothing is queued for
     * the next day's occurrence.
     */
    public static Result cancel(OperatorRegistry reg, CancellationBook book, HoldBook holds, String actor, UUID player, boolean serverAdmin,
                                AssetRef depot, String dimension, long sidingId, int index, long now) {
        var key = new CancellationBook.Key(dimension, sidingId, index);
        var held = holds.stateOf(key);
        if (held == null) return cancel(reg, book, actor, player, serverAdmin, depot, dimension, sidingId, index, now);
        if (!reg.canControl(player, serverAdmin, depot)) {
            reg.log(actor, "denied", "cancel " + depot + " siding " + sidingId + " #" + index, now);
            return Result.DENIED;
        }
        holds.discard(key);
        if (held == HoldBook.State.PENDING) return cancel(reg, book, actor, player, serverAdmin, depot, dimension, sidingId, index, now);
        reg.log(actor, "cancel", depot + " siding " + sidingId + " #" + index + " -> " + Result.CANCELLED_WHILE_HELD, now);
        return Result.CANCELLED_WHILE_HELD;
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

    /** Delay one departure until released. Refused for an already cancelled departure (it would never start anyway). */
    public static Result hold(OperatorRegistry reg, CancellationBook cancels, HoldBook holds, String actor, UUID player, boolean serverAdmin,
                              AssetRef depot, String dimension, long sidingId, int index, long now) {
        return hold(reg, cancels, holds, actor, player, serverAdmin, depot, dimension, sidingId, index, now, null);
    }

    /** @param via the station agreement that authorises this player instead of ownership, or null */
    public static Result hold(OperatorRegistry reg, CancellationBook cancels, HoldBook holds, String actor, UUID player, boolean serverAdmin,
                              AssetRef depot, String dimension, long sidingId, int index, long now, io.github.alexpitcher.railwaylink.core.operator.Agreement via) {
        if (via == null && !reg.canControl(player, serverAdmin, depot)) {
            reg.log(actor, "denied", "hold " + depot + " siding " + sidingId + " #" + index, now);
            return Result.DENIED;
        }
        var key = new CancellationBook.Key(dimension, sidingId, index);
        Result r;
        if (cancels.stateOf(key) != null) r = Result.IS_CANCELLED;
        else r = holds.hold(key) == HoldBook.Outcome.ACCEPTED ? Result.HOLD_PENDING : Result.ALREADY_HELD;
        reg.log(actor, "hold", depot + " siding " + sidingId + " #" + index + " -> " + r + (via == null ? "" : " (agreement " + via.id() + " at " + via.station() + ")"), now);
        return r;
    }

    /** Let a held departure go (it starts late), or withdraw a hold whose departure has not fallen due yet. */
    public static Result release(OperatorRegistry reg, HoldBook holds, String actor, UUID player, boolean serverAdmin,
                                 AssetRef depot, String dimension, long sidingId, int index, long now) {
        return release(reg, holds, actor, player, serverAdmin, depot, dimension, sidingId, index, now, null);
    }

    public static Result release(OperatorRegistry reg, HoldBook holds, String actor, UUID player, boolean serverAdmin,
                                 AssetRef depot, String dimension, long sidingId, int index, long now, io.github.alexpitcher.railwaylink.core.operator.Agreement via) {
        if (via == null && !reg.canControl(player, serverAdmin, depot)) {
            reg.log(actor, "denied", "release " + depot + " siding " + sidingId + " #" + index, now);
            return Result.DENIED;
        }
        Result r = switch (holds.release(new CancellationBook.Key(dimension, sidingId, index))) {
            case RELEASING -> Result.RELEASING;
            case WITHDRAWN -> Result.HOLD_WITHDRAWN;
            case ALREADY_RELEASING -> Result.ALREADY_RELEASING;
            case NOT_HELD -> Result.NOT_HELD;
            default -> throw new IllegalStateException("unexpected release outcome");
        };
        reg.log(actor, "release", depot + " siding " + sidingId + " #" + index + " -> " + r + (via == null ? "" : " (agreement " + via.id() + " at " + via.station() + ")"), now);
        return r;
    }
}
