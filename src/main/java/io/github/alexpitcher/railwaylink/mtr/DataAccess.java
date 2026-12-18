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
}
