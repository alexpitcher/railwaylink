package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;

/** Runs depot operations that have fallen due, with the same audit and events as doing them by hand. */
public final class ScheduledRunner {
    public static final long GRACE_MILLIS = 10 * 60_000L;

    private ScheduledRunner() {}

    public static void tick(long now) {
        var reg = ServerState.operators();
        for (var s : reg.takeDue(now, GRACE_MILLIS)) {
            if (!reg.stillOwnedByScheduler(s)) {
                reg.log("scheduler", "skipped", s.id() + ": " + s.depot() + " no longer belongs to " + s.operator(), now);
                continue;
            }
            reg.log("scheduler", s.op().name().toLowerCase(), s.depot() + " (scheduled " + s.id() + " by " + s.createdBy() + ")", now);
            Events.publish(ServiceEvent.of(switch (s.op()) {
                case GENERATE -> ServiceEvent.Type.DEPOT_GENERATED;
                case CLEAR -> ServiceEvent.Type.DEPOT_CLEARED;
                case DEPLOY -> ServiceEvent.Type.DEPOT_DEPLOYED;
            }, ServiceEvent.Status.REQUESTED, s.depot().dimension(), "depot:" + Long.toHexString(s.depot().mtrId()), -1, -1, s.operator(), "scheduler", "scheduled " + s.id()));
            MtrNetwork.depotOperation(s.depot().dimension(), s.depot().mtrId(), s.op());
        }
    }
}
