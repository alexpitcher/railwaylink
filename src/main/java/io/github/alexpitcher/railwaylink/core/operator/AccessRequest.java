package io.github.alexpitcher.railwaylink.core.operator;

/**
 * A train operator asking the owner of a station or of track for access. The owner approves (creating a time-limited agreement) or declines; the requester can
 * withdraw it. {@code target} is the station for platform access, or the dimension marker ({@code RAIL}, id 0) for track access. Never grants anything by itself.
 */
public record AccessRequest(String id, Agreement.Kind kind, String requester, String owner, AssetRef target, int hours, long createdMillis) {}
