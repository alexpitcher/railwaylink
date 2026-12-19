package io.github.alexpitcher.railwaylink.mtr;

import java.lang.reflect.Field;
import org.mtr.core.data.Siding;
import org.mtr.core.simulation.Simulator;

/** Reads what MTR 4.0.5 does not expose. Isolated here so a different MTR build fails in one obvious place. */
final class DataAccess {
    private static Field dataField;

    private DataAccess() {}

    static synchronized String dimensionOf(Siding siding) {
        try {
            if (dataField == null) {
                Class<?> c = siding.getClass();
                while (c != null && dataField == null) {
                    try { dataField = c.getDeclaredField("data"); } catch (NoSuchFieldException e) { c = c.getSuperclass(); }
                }
                if (dataField == null) throw new IllegalStateException("MTR 4.0.5 Siding has no 'data' field");
                dataField.setAccessible(true);
            }
            return dataField.get(siding) instanceof Simulator sim ? sim.dimension : null;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Field departuresField;

    /** Copy of a siding's scheduled departures (ms within the MTR day); the index is the departure's identity. */
    static synchronized long[] departuresOf(Siding siding) {
        try {
            if (departuresField == null) {
                departuresField = Siding.class.getDeclaredField("departures");
                departuresField.setAccessible(true);
            }
            return ((org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongArrayList) departuresField.get(siding)).toLongArray();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("MTR 4.0.5 Siding.departures not as pinned: " + e, e);
        }
    }

    private static Field vehiclesField;

    /** The vehicles currently owned by a siding (private in MTR 4.0.5). Call on the simulator thread. */
    @SuppressWarnings("unchecked")
    static synchronized java.util.Collection<org.mtr.core.data.Vehicle> vehiclesOf(Siding siding) {
        try {
            if (vehiclesField == null) {
                vehiclesField = Siding.class.getDeclaredField("vehicles");
                vehiclesField.setAccessible(true);
            }
            return (java.util.Collection<org.mtr.core.data.Vehicle>) vehiclesField.get(siding);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("MTR 4.0.5 Siding.vehicles not as pinned: " + e, e);
        }
    }

    /** The three path legs MTR generated for one siding: siding to main route, the main route, and main route back to the siding. */
    @SuppressWarnings("unchecked")
    static synchronized java.util.List<org.mtr.core.data.PathData> legsOf(Siding siding) {
        try {
            java.util.List<org.mtr.core.data.PathData> out = new java.util.ArrayList<>();
            for (String name : new String[] {"pathSidingToMainRoute", "pathMainRoute", "pathMainRouteToSiding"}) {
                Field f = Siding.class.getDeclaredField(name);
                f.setAccessible(true);
                out.addAll((java.util.Collection<org.mtr.core.data.PathData>) f.get(siding));
            }
            return out;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("MTR 4.0.5 Siding path legs not as pinned: " + e, e);
        }
    }
}
