package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.compat.BorderLinkCountries;
import io.github.alexpitcher.railwaylink.core.announce.Lang;
import io.github.alexpitcher.railwaylink.core.geo.RouteCountries;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;

/**
 * The language a station's announcements use: what its managers chose; otherwise the first supported language of the country the station stands in
 * (when BorderLink is installed and says); otherwise English. Nothing is guessed: a country that lists no supported language leaves English.
 */
public final class StationLanguage {
    private StationLanguage() {}

    public record Effective(Lang lang, String source) {}

    public static Effective of(String dimension, long stationId) {
        var ref = new AssetRef(AssetRef.Kind.STATION, dimension, stationId);
        var reg = ServerState.operators();
        if (reg.hasLanguage(ref)) return new Effective(Lang.of(reg.languageOf(ref)), "set");
        Lang fromCountry = fromCountry(dimension, stationId);
        return fromCountry != null ? new Effective(fromCountry, "country") : new Effective(Lang.EN, "default");
    }

    /** The language the station's country gives it, or null (no BorderLink, no territory, or no supported language listed). */
    public static Lang countryDefault(String dimension, long stationId) { return fromCountry(dimension, stationId); }

    private static Lang fromCountry(String dimension, long stationId) {
        try {
            var dir = BorderLinkCountries.directory();
            var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
            if (!dir.available() || server == null) return null;
            int[] c = MtrNetwork.centreOf(AssetRef.Kind.STATION, dimension, stationId);
            if (c == null) return null;
            var territory = dir.territory(server, dimension.replace('/', ':'));
            if (!territory.known()) return null;
            String country = null;
            for (var b : territory.borders()) if (new RouteCountries.Rect(b.country(), b.minX(), b.minZ(), b.maxX(), b.maxZ()).contains(c[0], c[1])) { country = b.country(); break; }
            if (country == null) return null;
            for (var k : dir.all(server)) if (k.id().equals(country)) return Lang.firstSupported(k.languages());
            return null;
        } catch (RuntimeException e) { return null; }
    }
}
