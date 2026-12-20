package io.github.alexpitcher.railwaylink.compat;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.server.MinecraftServer;

/**
 * Optional BorderLink integration, country approvals for international services (#7 / BorderLink ADR 0016). BorderLink holds every approval; this only asks
 * and reads, through BorderLink's public versioned API by reflection (no compile or runtime dependency; nothing here without BorderLink or with an
 * API older than {@link #REQUIRED_API}). RailwayLink never answers an approval: country administrators do that in BorderLink.
 */
public final class BorderLinkApprovals {
    public static final int REQUIRED_API = 1004;

    /** One country's answer for a service. {@code state} is REQUESTED, APPROVED, DENIED or WITHDRAWN. */
    public record Approval(String countryId, String state, String reason) {}

    /** What asking did; {@code complete()} false means some countries were not asked and the service must be treated as not approved. */
    public record Asked(int changed, List<String> unknown, List<String> notStored) {
        public boolean complete() { return unknown.isEmpty() && notStored.isEmpty(); }
    }

    public interface Source {
        boolean available();
        List<Approval> approvals(MinecraftServer server, String serviceId);
        Asked request(MinecraftServer server, String serviceId, Collection<String> countryIds, String requestedBy);
        boolean cleared(MinecraftServer server, String serviceId, Collection<String> requiredCountryIds);
        /** Tells BorderLink the service no longer exists, so its approvals are dropped. */
        default void forget(MinecraftServer server, String serviceId) {}
    }

    private static volatile Source source = new Reflective();

    private BorderLinkApprovals() {}

    public static Source source() { return source; }
    public static void source(Source s) { source = s; }
    public static void reset() { source = new Reflective(); }

    private static final String API = "io.github.alexpitcher.borderlink.api.BorderLinkApi";

    /** Throws if BorderLink's public API no longer has what is used here; the interop run calls this against the real BorderLink. */
    public static void verifyContract(MinecraftServer server) throws ReflectiveOperationException {
        Class<?> api = Class.forName(API);
        if (!(Boolean) api.getMethod("isCompatible", int.class).invoke(null, REQUIRED_API)) throw new IllegalStateException("BorderLink's API is older than " + REQUIRED_API);
        Object a = api.getMethod("of", MinecraftServer.class).invoke(null, server);
        a.getClass().getMethod("isCleared", String.class, Collection.class);
        a.getClass().getMethod("forgetService", String.class);
        a.getClass().getMethod("requestApprovals", String.class, Collection.class, String.class);
        for (Object ap : (List<?>) a.getClass().getMethod("approvals", String.class).invoke(a, "railwaylink:contract-check")) {
            for (String m : new String[] {"countryId", "state", "reason"}) ap.getClass().getMethod(m).invoke(ap);
        }
        Class<?> req = Class.forName("io.github.alexpitcher.borderlink.api.ApiApprovalRequest");
        for (String m : new String[] {"changed", "unknown", "notStored"}) req.getMethod(m);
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

        private static Object api(MinecraftServer server) throws ReflectiveOperationException { return Class.forName(API).getMethod("of", MinecraftServer.class).invoke(null, server); }

        @Override public List<Approval> approvals(MinecraftServer server, String serviceId) {
            if (!available() || server == null) return List.of();
            try {
                Object a = api(server);
                List<Approval> out = new ArrayList<>();
                for (Object ap : (List<?>) a.getClass().getMethod("approvals", String.class).invoke(a, serviceId)) {
                    out.add(new Approval((String) ap.getClass().getMethod("countryId").invoke(ap), String.valueOf(ap.getClass().getMethod("state").invoke(ap)), String.valueOf(ap.getClass().getMethod("reason").invoke(ap))));
                }
                return List.copyOf(out);
            } catch (ReflectiveOperationException | RuntimeException e) { return List.of(); }
        }

        @Override public Asked request(MinecraftServer server, String serviceId, Collection<String> countryIds, String requestedBy) {
            if (!available() || server == null) return new Asked(0, List.copyOf(countryIds), List.of());   // nothing could be asked: never reads as approved
            try {
                Object a = api(server);
                Object r = a.getClass().getMethod("requestApprovals", String.class, Collection.class, String.class).invoke(a, serviceId, countryIds, requestedBy);
                return new Asked((Integer) r.getClass().getMethod("changed").invoke(r), strings(r.getClass().getMethod("unknown").invoke(r)), strings(r.getClass().getMethod("notStored").invoke(r)));
            } catch (ReflectiveOperationException | RuntimeException e) { return new Asked(0, List.copyOf(countryIds), List.of()); }
        }

        @Override public boolean cleared(MinecraftServer server, String serviceId, Collection<String> required) {
            if (!available() || server == null) return false;
            try { Object a = api(server); return (Boolean) a.getClass().getMethod("isCleared", String.class, Collection.class).invoke(a, serviceId, required); }
            catch (ReflectiveOperationException | RuntimeException e) { return false; }
        }

        @Override public void forget(MinecraftServer server, String serviceId) {
            if (!available() || server == null) return;
            try { Object a = api(server); a.getClass().getMethod("forgetService", String.class).invoke(a, serviceId); }
            catch (ReflectiveOperationException | RuntimeException e) { /* nothing to forget, or BorderLink cannot be reached: it keeps the record */ }
        }

        private static List<String> strings(Object list) { var out = new ArrayList<String>(); for (Object o : (List<?>) list) out.add(String.valueOf(o)); return out; }
    }
}
