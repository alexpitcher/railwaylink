package io.github.alexpitcher.railwaylink.core.operator;

/**
 * A grant from one railway operator to another, tied to a station the grantee owns: the grantee's staff may hold and
 * release the grantor's departures that serve that station. Nothing else is handed over (the grantor keeps cancel,
 * deploy and every other control). It lapses at {@code expiresMillis} (0 = never) or when revoked.
 */
public record Agreement(String id, String grantor, String grantee, AssetRef station, long expiresMillis, boolean revoked, long createdMillis) {
    public boolean activeAt(long now) { return !revoked && (expiresMillis == 0 || now < expiresMillis); }

    public Agreement withRevoked() { return new Agreement(id, grantor, grantee, station, expiresMillis, true, createdMillis); }
}
