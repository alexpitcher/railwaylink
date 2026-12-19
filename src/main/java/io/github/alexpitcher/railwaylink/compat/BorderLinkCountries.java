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
    public record Country(String id, String name, int colour) {}

    /** What the rest of the mod sees. Replaceable so tests can stand in for BorderLink. */
    public interface Directory {
        boolean available();
        List<Country> all(MinecraftServer server);
        /** Countries this player may administer in BorderLink (all of them for a BorderLink administrator). */
        Set<String> administeredBy(ServerPlayer player);
    }

    private static volatile Directory directory = new Reflective();

    private BorderLinkCountries() {}

    public static Directory directory() { return directory; }

    public static void directory(Directory d) { directory = d; }

    public static void reset() { directory = new Reflective(); }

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

        @Override public List<Country> all(MinecraftServer server) {
            if (!loaded()) return List.of();
            try {
                Object defs = data(server).getClass().getMethod("definitions").invoke(data(server));
                Map<?, ?> countries = (Map<?, ?>) defs.getClass().getMethod("countries").invoke(defs);
                List<Country> out = new ArrayList<>();
                for (Object c : countries.values()) {
                    out.add(new Country((String) c.getClass().getMethod("id").invoke(c), (String) c.getClass().getMethod("displayName").invoke(c), (Integer) c.getClass().getMethod("colour").invoke(c)));
                }
                out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
                return out;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return List.of();
            }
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
                @SuppressWarnings("unchecked") Set<String> mine = (Set<String>) admins.getClass().getMethod("countriesOf", UUID.class).invoke(admins, player.getUUID());
                out.addAll(mine);
                return out;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return Set.of();
            }
        }
    }
}
