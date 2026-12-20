package io.github.alexpitcher.railwaylink.compat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Optional BorderLink integration: when BorderLink is installed, its countries and country administrators are read directly (by reflection,
 * so there is no compile or runtime dependency; without BorderLink everything here reports "none"). Only reads: RailwayLink never changes
 * BorderLink data. Call on the server thread.
 */
public final class BorderLinkCountries {
    public record Country(String id, String name, int colour, List<String> languages) {
        public Country(String id, String name, int colour) { this(id, name, colour, List.of()); }
    }

    /** One rectangle of a country's territory in a Minecraft dimension id such as minecraft:overworld. */
    public record Border(String country, int minX, int minZ, int maxX, int maxZ) {}

    /** All territory rectangles of a dimension, and whether they were read completely: an unreadable territory is "unknown", never "empty". */
    public record Territory(boolean known, List<Border> borders) {}

    /** What the rest of the mod sees. Replaceable so tests can stand in for BorderLink. */
    public interface Directory {
        boolean available();
        List<Country> all(MinecraftServer server);
        /** Territory rectangles in a dimension, at most {@code limit}. */
        default List<Border> borders(MinecraftServer server, String minecraftDimension, int limit) { return List.of(); }
        /** Complete territory for authorization (no cap). Directories without BorderLink report an empty, known territory; a failed read reports unknown. */
        default Territory territory(MinecraftServer server, String minecraftDimension) { return new Territory(true, borders(server, minecraftDimension, Integer.MAX_VALUE)); }
        /** Countries this player may administer in BorderLink (all of them for a BorderLink administrator). */
        Set<String> administeredBy(ServerPlayer player);
    }

    /** The language codes BorderLink gives a country, in its order; none when this BorderLink does not say (never guessed). */
    private static List<String> languagesOf(Object country) {
        try {
            var out = new ArrayList<String>();
            for (Object l : (List<?>) country.getClass().getMethod("languages").invoke(country)) out.add(String.valueOf(l).toLowerCase(java.util.Locale.ROOT));
            return List.copyOf(out);
        } catch (ReflectiveOperationException | RuntimeException e) { return List.of(); }
    }

    /** The BorderLink API version (major*1000+minor) whose ApiCountry carries languages. */
    static final int PUBLIC_COUNTRY_LANGUAGES_API = 1005;

    private static volatile Directory directory = new Reflective();

    private BorderLinkCountries() {}

    public static Directory directory() { return directory; }

    public static void directory(Directory d) { directory = d; }

    public static void reset() { directory = new Reflective(); }

    /**
     * Walks every BorderLink accessor this integration uses on live data and throws at the first one that no longer exists or fails, naming it. The
     * production readers above degrade to "none" on any error, which would hide an API change; the interop test calls this to fail loudly instead.
     */
    public static void verifyContract(MinecraftServer server, UUID player) throws ReflectiveOperationException {
        Object data = Class.forName("io.github.alexpitcher.borderlink.persist.BorderLinkData").getMethod("get", MinecraftServer.class).invoke(null, server);
        Object defs = data.getClass().getMethod("definitions").invoke(data);
        Map<?, ?> countries = (Map<?, ?>) defs.getClass().getMethod("countries").invoke(defs);
        for (Object c : countries.values()) {
            c.getClass().getMethod("id").invoke(c); c.getClass().getMethod("displayName").invoke(c); c.getClass().getMethod("colour").invoke(c);
        }
        Class.forName("io.github.alexpitcher.borderlink.api.ApiCountry").getMethod("languages");   // public since API 1.5 (BorderLink issue 247)
        Object territory = data.getClass().getMethod("territory").invoke(data);
        Object registry = territory.getClass().getMethod("map").invoke(territory);
        for (Object r : (List<?>) registry.getClass().getMethod("regions").invoke(registry)) {
            r.getClass().getMethod("dimension").invoke(r); r.getClass().getMethod("countryId").invoke(r);
            Object rect = r.getClass().getMethod("rect").invoke(r);
            for (String m : new String[] {"minX", "minZ", "maxX", "maxZ"}) rect.getClass().getMethod(m).invoke(rect);
        }
        Object admins = territory.getClass().getMethod("admins").invoke(territory);
        admins.getClass().getMethod("countriesOf", UUID.class).invoke(admins, player);
        Class.forName("io.github.alexpitcher.borderlink.admin.Authorization").getMethod("isAdmin", ServerPlayer.class);   // signature only: a real player is needed to call it
    }

    /** BorderLink 1.x read through its own classes. A BorderLink that changes these accessors degrades to "none" rather than failing. */
    private static final class Reflective implements Directory {
        private Boolean present;

        private boolean loaded() {
            if (present == null) {
                try { Class.forName("io.github.alexpitcher.borderlink.persist.BorderLinkData"); present = true; } catch (ClassNotFoundException | LinkageError e) { present = false; }
            }
            return present;
        }

        @Override public boolean available() { return loaded(); }

        private static Object data(MinecraftServer server) throws ReflectiveOperationException {
            Method get = Class.forName("io.github.alexpitcher.borderlink.persist.BorderLinkData").getMethod("get", MinecraftServer.class);
            return get.invoke(null, server);
        }

        /** BorderLink's versioned public API (1.5 and later carries each country's languages); null when it is older, so the internal read below is used. */
        private static List<Country> viaPublicApi(MinecraftServer server) {
            try {
                Class<?> api = Class.forName("io.github.alexpitcher.borderlink.api.BorderLinkApi");
                if (!(Boolean) api.getMethod("isCompatible", int.class).invoke(null, PUBLIC_COUNTRY_LANGUAGES_API)) return null;
                Object a = api.getMethod("of", MinecraftServer.class).invoke(null, server);
                List<Country> out = new ArrayList<>();
                for (Object c : (List<?>) a.getClass().getMethod("countries").invoke(a)) {
                    List<String> langs = new ArrayList<>();
                    for (Object l : (List<?>) c.getClass().getMethod("languages").invoke(c)) langs.add(String.valueOf(l));
                    out.add(new Country((String) c.getClass().getMethod("id").invoke(c), (String) c.getClass().getMethod("displayName").invoke(c), (Integer) c.getClass().getMethod("colour").invoke(c), List.copyOf(langs)));
                }
                out.sort((x, y) -> x.name().compareToIgnoreCase(y.name()));
                return out;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { return null; }
        }

        @Override public List<Country> all(MinecraftServer server) {
            if (!loaded()) return List.of();
            var viaApi = viaPublicApi(server);
            if (viaApi != null) return viaApi;
            try {
                Object defs = data(server).getClass().getMethod("definitions").invoke(data(server));
                Map<?, ?> countries = (Map<?, ?>) defs.getClass().getMethod("countries").invoke(defs);
                List<Country> out = new ArrayList<>();
                for (Object c : countries.values()) {
                    out.add(new Country((String) c.getClass().getMethod("id").invoke(c), (String) c.getClass().getMethod("displayName").invoke(c), (Integer) c.getClass().getMethod("colour").invoke(c), languagesOf(c)));
                }
                out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
                return out;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return List.of();
            }
        }

        @Override public Territory territory(MinecraftServer server, String dimension) {
            if (!loaded()) return new Territory(true, List.of());
            try { return new Territory(true, read(server, dimension, Integer.MAX_VALUE)); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError e) { return new Territory(false, List.of()); }
        }

        private List<Border> read(MinecraftServer server, String dimension, int limit) throws ReflectiveOperationException {
            Object territory = data(server).getClass().getMethod("territory").invoke(data(server));
            Object registry = territory.getClass().getMethod("map").invoke(territory);
            List<?> regions = (List<?>) registry.getClass().getMethod("regions").invoke(registry);
            List<Border> out = new ArrayList<>();
            for (Object r : regions) {
                if (out.size() >= limit) break;
                if (!dimension.equals(r.getClass().getMethod("dimension").invoke(r))) continue;
                Object rect = r.getClass().getMethod("rect").invoke(r);
                out.add(new Border((String) r.getClass().getMethod("countryId").invoke(r), (Integer) rect.getClass().getMethod("minX").invoke(rect), (Integer) rect.getClass().getMethod("minZ").invoke(rect), (Integer) rect.getClass().getMethod("maxX").invoke(rect), (Integer) rect.getClass().getMethod("maxZ").invoke(rect)));
            }
            return out;
        }

        /** For drawing only (capped, errors read as none); authorization uses {@link #territory}. */
        @Override public List<Border> borders(MinecraftServer server, String dimension, int limit) {
            if (!loaded()) return List.of();
            try { return read(server, dimension, limit); } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { return List.of(); }
        }

        @Override public Set<String> administeredBy(ServerPlayer player) {
            if (!loaded()) return Set.of();
            try {
                MinecraftServer server = player.getServer();
                boolean global = (Boolean) Class.forName("io.github.alexpitcher.borderlink.admin.Authorization").getMethod("isAdmin", ServerPlayer.class).invoke(null, player);
                Set<String> out = new LinkedHashSet<>();
                if (global) { for (Country c : all(server)) out.add(c.id()); return out; }
                Object territory = data(server).getClass().getMethod("territory").invoke(data(server));
                Object admins = territory.getClass().getMethod("admins").invoke(territory);
                @SuppressWarnings("unchecked") Set<String> mine = (Set<String>) admins.getClass().getMethod("countriesOf", UUID.class).invoke(admins, player);
                out.addAll(mine);
                return out;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return Set.of();
            }
        }
    }
}
