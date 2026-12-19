package io.github.alexpitcher.railwaylink.core.operator;

import io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp;
import java.util.UUID;

/**
 * A depot operation set to run at a future time on behalf of the operator that owned the depot when it was scheduled.
 *
 * <p>Lifecycle: {@code PENDING} -> {@code ATTEMPTED} (saved to disk <em>before</em> MTR is asked, so a crash cannot replay it) ->
 * {@code APPLIED} (MTR's state shows the effect) or {@code FAILED} (it did not). After a restart an {@code ATTEMPTED} one is {@code UNKNOWN}
 * and is never run again. {@code MISSED} (the server was down past the grace) and {@code SKIPPED} (ownership or staffing changed, or
 * cancelled) never ran.
 *
 * @param operator    that operator's id, or null if the depot was unowned
 * @param operatorUid its never-reused identity: an operator deleted and recreated under the same id is a different one
 * @param creator     the player who scheduled it, or null for the console
 * @param creatorWasStaff true if the creator acted as that operator's staff (not as a server admin): the operation then only runs while
 *                    they still are, so removing someone from the company also stops what they queued
 * @param result      what happened, once it is no longer pending
 */
public record ScheduledOp(String id, AssetRef depot, DepotOp op, long runAtMillis, String operator, String operatorUid, String createdBy, UUID creator,
                          boolean creatorWasStaff, Status status, String result) {
    public enum Status { PENDING, ATTEMPTED, APPLIED, FAILED, UNKNOWN, MISSED, SKIPPED, CANCELLED }

    public ScheduledOp with(Status s, String r) { return new ScheduledOp(id, depot, op, runAtMillis, operator, operatorUid, createdBy, creator, creatorWasStaff, s, r); }

    public boolean pending() { return status == Status.PENDING; }
}
