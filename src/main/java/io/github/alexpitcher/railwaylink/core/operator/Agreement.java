package io.github.alexpitcher.railwaylink.core.operator;

/**
 * A grant between two railway operators, tied to a station.
 * <ul>
 *   <li>{@code HOLD}: the grantor (train operator) lets the grantee (the station's operator) hold and release the grantor's
 *       departures that serve the station. Nothing else is handed over.</li>
 *   <li>{@code PLATFORM_ACCESS}: the grantor (the station's operator) lets the grantee's (train operator's) routes stop at the
 *       station's platforms.</li>
 * </ul>
 * It lapses at {@code expiresMillis} (0 = never) or when revoked.
 */
public record Agreement(String id, Kind kind, String grantor, String grantee, AssetRef station, long expiresMillis, boolean revoked, long createdMillis) {
    public enum Kind { HOLD, PLATFORM_ACCESS }

    public boolean activeAt(long now) { return !revoked && (expiresMillis == 0 || now < expiresMillis); }

    public Agreement withRevoked() { return new Agreement(id, kind, grantor, grantee, station, expiresMillis, true, createdMillis); }
}
