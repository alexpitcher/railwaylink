package io.github.alexpitcher.railwaylink.core.operator;

/** What a member may do for their operator. */
public enum Role {
    /** Manage members and assets as well as control services. */
    ADMIN,
    /** Control services (hold/release/cancel) only. */
    DISPATCHER;

    public boolean canManage() { return this == ADMIN; }
}
