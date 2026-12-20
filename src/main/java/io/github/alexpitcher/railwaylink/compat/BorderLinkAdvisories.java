package io.github.alexpitcher.railwaylink.compat;

import io.github.alexpitcher.railwaylink.core.border.BorderAdvisory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.MinecraftServer;

/**
 * Optional BorderLink integration, advisories (#7): the crossings BorderLink says are closed or out of service, read through BorderLink's public
 * versioned API ({@code io.github.alexpitcher.borderlink.api}, API 1.2) by reflection, so there is no compile or runtime dependency and nothing
 * here when BorderLink is absent or older. Read-only. Call on the server thread.
 */
public final class BorderLinkAdvisories {
    /** The first API version that has advisories ({@code major * 1000 + minor}). */
    public static final int REQUIRED_API = 1002;

    /** What the rest of the mod sees. Replaceable so tests can stand in for BorderLink. */
    public interface Source {
        boolean available();
        /** Every current advisory with the position of the crossing it concerns; empty when unavailable. */
        List<BorderAdvisory> current(MinecraftServer server);
    }

    private static volatile Source source = new Reflective();

    private BorderLinkAdvisories() {}

    public static Source source() { return source; }
    public static void source(Source s) { source = s; }
    public static void reset() { source = new Reflective(); }

    private static final String API = "io.github.alexpitcher.borderlink.api.BorderLinkApi";

    /** Throws if BorderLink's public API no longer has what is read here; the interop run calls this against the real BorderLink. */
    public static void verifyContract(MinecraftServer server) throws ReflectiveOperationException {
        Class<?> api = Class.forName(API);
        if (!(Boolean) api.getMethod("isCompatible", int.class).invoke(null, REQUIRED_API)) throw new IllegalStateException("BorderLink's API is older than " + REQUIRED_API);
        Object a = api.getMethod("of", MinecraftServer.class).invoke(null, server);
        for (Object c : (List<?>) a.getClass().getMethod("countries").invoke(a)) { c.getClass().getMethod("id").invoke(c); c.getClass().getMethod("displayName").invoke(c); }
        a.getClass().getMethod("controlPoints", String.class).invoke(a, "minecraft:overworld");
        for (Object adv : (List<?>) a.getClass().getMethod("advisories").invoke(a)) {
            for (String m : new String[] {"id", "kind", "controlPointId", "originCountryId", "destinationCountryId"}) adv.getClass().getMethod(m).invoke(adv);
        }
    }

    private static final class Reflective implements Source {
        private Boolean ok;

        @Override public boolean available() {
            if (ok == null) {
                try { ok = (Boolean) Class.forName(API).getMethod("isCompatible", int.class).invoke(null, REQUIRED_API); }
                catch (ReflectiveOperationException | LinkageError | RuntimeException e) { ok = false; }
            }
            return ok;
        }

        @Override public List<BorderAdvisory> current(MinecraftServer server) {
            if (!available() || server == null) return List.of();
            try {
                Object a = Class.forName(API).getMethod("of", MinecraftServer.class).invoke(null, server);
                List<?> advs = (List<?>) a.getClass().getMethod("advisories").invoke(a);
                if (advs.isEmpty()) return List.of();
                Map<String, String> names = new HashMap<>();
                for (Object c : (List<?>) a.getClass().getMethod("countries").invoke(a)) names.put((String) c.getClass().getMethod("id").invoke(c), (String) c.getClass().getMethod("displayName").invoke(c));
                Map<String, Object> points = new HashMap<>();
                for (var level : server.getAllLevels()) {
                    for (Object cp : (List<?>) a.getClass().getMethod("controlPoints", String.class).invoke(a, level.dimension().location().toString())) points.put((String) cp.getClass().getMethod("id").invoke(cp), cp);
                }
                List<BorderAdvisory> out = new ArrayList<>();
                for (Object adv : advs) {
                    String cpId = (String) adv.getClass().getMethod("controlPointId").invoke(adv);
                    Object cp = points.get(cpId);
                    if (cp == null) continue;   // the crossing is not placed (gone since): nothing to attach it to, and nothing is guessed
                    String kind = String.valueOf(adv.getClass().getMethod("kind").invoke(adv));
                    String from = (String) adv.getClass().getMethod("originCountryId").invoke(adv), to = (String) adv.getClass().getMethod("destinationCountryId").invoke(adv);
                    out.add(new BorderAdvisory((String) adv.getClass().getMethod("id").invoke(adv), kind.equals("CROSSING_CLOSED") ? BorderAdvisory.Kind.CLOSED : BorderAdvisory.Kind.MAINTENANCE, cpId,
                            (String) cp.getClass().getMethod("dimension").invoke(cp), (Integer) cp.getClass().getMethod("x").invoke(cp), (Integer) cp.getClass().getMethod("z").invoke(cp),
                            names.getOrDefault(from, from), names.getOrDefault(to, to)));
                }
                return List.copyOf(out);
            } catch (ReflectiveOperationException | RuntimeException e) { return List.of(); }   // a BorderLink that changed shape degrades to "no advisories", never a failure
        }
    }
}
