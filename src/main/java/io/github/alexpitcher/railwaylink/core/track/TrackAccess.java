package io.github.alexpitcher.railwaylink.core.track;

import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import java.util.Collection;
import java.util.Set;
import java.util.TreeSet;

/** Which track owners an operator's service runs over without permission. Pure Java. */
public final class TrackAccess {
    private TrackAccess() {}

    /**
     * @param operatorId the operator that runs the service (null: an unowned depot is not restricted)
     * @param railKeys the rails of the service's path
     * @return the ids of track owners whose rails the path uses without their own or an agreement's permission
     */
    public static Set<String> violations(OperatorRegistry reg, String operatorId, String dimension, Collection<Long> railKeys, long now) {
        Set<String> out = new TreeSet<>();
        if (operatorId == null) return out;
        for (long key : railKeys) {
            var owner = reg.ownerOf(new AssetRef(AssetRef.Kind.RAIL, dimension, key));
            if (owner.isPresent() && !reg.mayRunOverTrackOf(operatorId, owner.get().id(), dimension, now)) out.add(owner.get().id());
        }
        return out;
    }
}
