package io.github.alexpitcher.railwaylink.core.operator;

import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * What operational data a viewer may see. The event journal and the agreement table are staff-only: an operator's staff see their own
 * operator's, a server admin sees everything (or only one operator's when looking through a workstation bound to it), and a player with no
 * operator sees nothing. Public passenger information (boards, MTR's own map) does not go through here.
 */
public final class Visibility {
    private Visibility() {}

    /**
     * The operators the viewer may see data for; {@code null} means all of them (a server admin with no workstation scope).
     * @param scope the operator a workstation is bound to, or null
     */
    public static Set<String> operatorsOf(OperatorRegistry reg, UUID player, boolean serverAdmin, String scope) {
        if (scope != null) {
            boolean ok = serverAdmin || reg.get(scope).map(o -> o.members().containsKey(player)).orElse(false);
            return ok ? Set.of(scope) : Set.of();
        }
        if (serverAdmin) return null;
        Set<String> mine = new HashSet<>();
        for (Operator o : reg.all()) if (o.members().containsKey(player)) mine.add(o.id());
        return mine;
    }

    /** @param dimension restrict to this dimension, or null for every dimension */
    public static boolean event(OperatorRegistry reg, ServiceEvent e, Set<String> operators, String dimension) {
        if (dimension != null && !dimension.equals(e.dimension())) return false;
        if (operators == null) return true;
        if (e.operator() != null && operators.contains(e.operator())) return true;
        // An agreement notice belongs to both parties, though the event names only the grantor.
        if (e.subject() != null && e.subject().startsWith("agreement:")) {
            String id = e.subject().substring("agreement:".length());
            return reg.agreements().stream().anyMatch(a -> a.id().equals(id) && (operators.contains(a.grantor()) || operators.contains(a.grantee())));
        }
        return false;
    }

    public static boolean agreement(Agreement a, Set<String> operators, String dimension) {
        if (dimension != null && !dimension.equals(a.station().dimension())) return false;
        return operators == null || operators.contains(a.grantor()) || operators.contains(a.grantee());
    }
}
