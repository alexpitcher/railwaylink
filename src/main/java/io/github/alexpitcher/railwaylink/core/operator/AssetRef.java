package io.github.alexpitcher.railwaylink.core.operator;

/** An MTR depot or route, identified by dimension plus MTR id (ids are not unique across dimensions). */
public record AssetRef(Kind kind, String dimension, long mtrId) {
    public enum Kind { DEPOT, ROUTE, STATION, RAIL }

    public AssetRef {
        if (kind == null || dimension == null || dimension.isBlank()) throw new IllegalArgumentException("asset needs kind and dimension");
    }
}
