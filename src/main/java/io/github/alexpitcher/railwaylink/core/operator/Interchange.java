package io.github.alexpitcher.railwaylink.core.operator;

/** A walking link between two stations (or a station and itself, for changing platforms): passengers need {@code walkSeconds} to make the change. */
public record Interchange(String id, AssetRef a, AssetRef b, int walkSeconds) {
    public boolean touches(AssetRef station) { return a.equals(station) || b.equals(station); }

    public AssetRef other(AssetRef station) { return a.equals(station) ? b : a; }

    public boolean connects(AssetRef x, AssetRef y) { return (a.equals(x) && b.equals(y)) || (a.equals(y) && b.equals(x)); }
}
