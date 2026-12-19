package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import org.mtr.core.data.Depot;
import org.mtr.core.operation.DepotOperationByIds;
import org.mtr.core.simulation.Simulator;

/** Applies {@link TrackGate#deployRefusal} to an instant deploy request, whoever made it. */
public final class DeployGuard {
    private static java.lang.reflect.Method getDepots;

    private DeployGuard() {}

    /**
     * Runs on the simulator thread. If every depot may deploy, returns false and MTR proceeds. Otherwise the refused depots are reported and
     * the permitted ones are deployed by a fresh request (which passes this check), and true is returned so MTR drops the original.
     */
    @SuppressWarnings("unchecked")
    public static boolean intercept(DepotOperationByIds request, Simulator sim) {
        if (!io.github.alexpitcher.railwaylink.ServerState.operators().anyTrackOwned()) return false;
        java.util.List<Depot> depots;
        try {
            synchronized (DeployGuard.class) {
                if (getDepots == null) { getDepots = DepotOperationByIds.class.getDeclaredMethod("getDepots", Simulator.class); getDepots.setAccessible(true); }
            }
            depots = (java.util.List<Depot>) getDepots.invoke(request, sim);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return refuseAll(sim, "track access could not be verified (" + e.getClass().getSimpleName() + ")");
        }
        var allowed = new java.util.ArrayList<Depot>();
        for (Depot d : depots) {
            String why = TrackGate.deployRefusal(sim, d.getId());
            if (why == null) { allowed.add(d); continue; }
            Events.publish(ServiceEvent.of(ServiceEvent.Type.DEPARTURE_BLOCKED, ServiceEvent.Status.CONFIRMED, sim.dimension, "depot:" + Long.toHexString(d.getId()), -1, -1,
                    Events.ownerOf(new io.github.alexpitcher.railwaylink.core.operator.AssetRef(io.github.alexpitcher.railwaylink.core.operator.AssetRef.Kind.DEPOT, sim.dimension, d.getId())), null, "instant deploy refused: " + why));
        }
        if (allowed.size() == depots.size()) return false;
        if (!allowed.isEmpty()) {
            var again = new DepotOperationByIds();
            for (Depot d : allowed) again.addDepotId(d.getId());
            again.instantDeploy(sim);
        }
        return true;
    }

    private static boolean refuseAll(Simulator sim, String why) {
        Events.publish(ServiceEvent.of(ServiceEvent.Type.DEPARTURE_BLOCKED, ServiceEvent.Status.CONFIRMED, sim.dimension, "depot:?", -1, -1, null, null, "instant deploy refused: " + why));
        return true;
    }
}
