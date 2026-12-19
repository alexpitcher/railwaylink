package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.ScheduledOp.Status;

/**
 * Runs depot operations that have fallen due. Each is saved as ATTEMPTED before MTR is asked, so a crash can never replay a destructive
 * operation (it comes back UNKNOWN), and is finished APPLIED or FAILED according to what MTR's own state shows afterwards.
 */
public final class ScheduledRunner {
    public static final long GRACE_MILLIS = 10 * 60_000L;

    private ScheduledRunner() {}

    public static void tick(long now) {
        var reg = ServerState.operators();
        var due = reg.takeDue(now, GRACE_MILLIS);
        if (due.isEmpty()) return;
        ServerState.saveNow(); // before any side effect: the ATTEMPTED mark must be on disk first
        for (var s : due) {
            String why = reg.refusalFor(s);
            if (why != null) { reg.finishScheduled(s.id(), Status.SKIPPED, why, now); continue; }
            reg.log("scheduler", s.op().name().toLowerCase(), s.depot() + " (scheduled " + s.id() + " by " + s.createdBy() + ")", now);
            Events.publish(ServiceEvent.of(switch (s.op()) {
                case GENERATE -> ServiceEvent.Type.DEPOT_GENERATED;
                case CLEAR -> ServiceEvent.Type.DEPOT_CLEARED;
                case DEPLOY -> ServiceEvent.Type.DEPOT_DEPLOYED;
            }, ServiceEvent.Status.REQUESTED, s.depot().dimension(), "depot:" + Long.toHexString(s.depot().mtrId()), -1, -1, s.operator(), "scheduler", "scheduled " + s.id()));
            MtrNetwork.depotOperationChecked(s.depot().dimension(), s.depot().mtrId(), s.op(),
                    o -> reg.finishScheduled(s.id(), o.applied() ? Status.APPLIED : Status.FAILED, o.detail(), System.currentTimeMillis()));
        }
    }
}
