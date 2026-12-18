package io.github.alexpitcher.railwaylink.gametest;

import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.mtr.core.operation.UpdateDataRequest;
import org.mtr.core.operation.UpdateDataResponse;
import org.mtr.core.simulation.Simulator;

/**
 * Test-only access to MTR's server simulator. MTR keeps its {@code Main} in a private static field and exposes no API for
 * the simulators, so the fixture reads them by reflection. Production code must NOT do this (see issue #2: a targeted,
 * pinned hook is needed there); this is acceptable only to build and inspect a fixture railway.
 */
final class MtrAccess {

    private MtrAccess() {}

    private static Object get(Class<?> type, Object target, String name) throws ReflectiveOperationException {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    /** The simulators MTR started, one per dimension. Empty while MTR has not started its server side yet. */
    @SuppressWarnings("unchecked")
    static List<Simulator> simulators() {
        try {
            Object main = get(org.mtr.mod.Init.class, null, "main");
            if (main == null) return List.of();
            return (List<Simulator>) get(org.mtr.core.Main.class, main, "simulators");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("MTR 4.0.5 internals not as pinned: " + e, e);
        }
    }

    static Simulator overworld(ServerLevel level) {
        String id = org.mtr.mod.Init.getWorldId(new org.mtr.mapping.holder.World(level));
        for (Simulator s : simulators()) if (s.dimension.equals(id)) return s;
        return null;
    }

    /** Sends an {@code update_data} the same way MTR's dashboard does; the effect lands on the simulator thread. */
    static void update(MinecraftServer server, ServerLevel level, UpdateDataRequest request) {
        org.mtr.mod.Init.sendMessageC2S("update_data", new org.mtr.mapping.holder.MinecraftServer(server),
                new org.mtr.mapping.holder.World(level), request, (UpdateDataResponse r) -> {}, UpdateDataResponse.class);
    }

    /** The departure times (MTR millis) MTR has scheduled for a siding. Private in MTR 4.0.5, so read by reflection (test only). */
    static org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongArrayList departures(org.mtr.core.data.Siding siding) {
        try {
            return (org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongArrayList) get(org.mtr.core.data.Siding.class, siding, "departures");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("MTR 4.0.5 internals not as pinned: " + e, e);
        }
    }

    /** Vehicles MTR currently holds for a siding (private set in 4.0.5; test only). */
    @SuppressWarnings("unchecked")
    static java.util.Collection<org.mtr.core.data.Vehicle> vehicles(org.mtr.core.data.Siding siding) {
        try {
            return (java.util.Collection<org.mtr.core.data.Vehicle>) get(org.mtr.core.data.Siding.class, siding, "vehicles");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("MTR 4.0.5 internals not as pinned: " + e, e);
        }
    }

    /** Sizes of a siding's three generated paths (siding->route, route, route->siding); vehicles only depart when the first is non-empty. */
    static String pathSizes(org.mtr.core.data.Siding siding) {
        try {
            StringBuilder sb = new StringBuilder();
            for (String n : new String[] {"pathSidingToMainRoute", "pathMainRoute", "pathMainRouteToSiding"}) {
                sb.append(n).append('=').append(((java.util.Collection<?>) get(org.mtr.core.data.Siding.class, siding, n)).size()).append(' ');
            }
            return sb.toString();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("MTR 4.0.5 internals not as pinned: " + e, e);
        }
    }
}
