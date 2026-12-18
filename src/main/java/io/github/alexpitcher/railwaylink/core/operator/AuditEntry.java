package io.github.alexpitcher.railwaylink.core.operator;

/** One recorded administrative action. {@code actor} is a player UUID string or "console". */
public record AuditEntry(long timeMillis, String actor, String action, String detail) {}
