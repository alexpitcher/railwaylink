package io.github.alexpitcher.railwaylink.core.operator;

import io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp;

/** A depot operation set to run at a future time on behalf of the operator that owned the depot when it was scheduled. */
public record ScheduledOp(String id, AssetRef depot, DepotOp op, long runAtMillis, String operator, String createdBy) {}
