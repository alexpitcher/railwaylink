package io.github.alexpitcher.railwaylink.core.guard;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Operator;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * New depots, routes and stations a player creates in MTR's dashboard become theirs: if the player belongs to exactly one
 * operator the new asset is assigned to it. With no operator, or several (ambiguous), the asset stays unassigned and an
 * administrator assigns it. Pure Java.
 */
public final class AssetClaims {
    private AssetClaims() {}

    /** Ids of the depots, routes and stations an {@code update_data} request carries as its own entries (not ones it merely references). */
    public static List<AssetRef> carried(String json, String dimension) {
        List<AssetRef> out = new ArrayList<>();
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) return out;
            JsonObject o = root.getAsJsonObject();
            collect(o, "depots", AssetRef.Kind.DEPOT, dimension, out);
            collect(o, "routes", AssetRef.Kind.ROUTE, dimension, out);
            collect(o, "stations", AssetRef.Kind.STATION, dimension, out);
        } catch (RuntimeException e) {
            return new ArrayList<>();
        }
        return out;
    }

    private static void collect(JsonObject o, String key, AssetRef.Kind kind, String dimension, List<AssetRef> out) {
        if (!o.has(key) || !o.get(key).isJsonArray()) return;
        for (JsonElement e : o.getAsJsonArray(key)) {
            if (e.isJsonObject() && e.getAsJsonObject().has("id")) out.add(new AssetRef(kind, dimension, e.getAsJsonObject().get("id").getAsLong()));
        }
    }

    /**
     * Assigns each carried asset that does not exist yet and has no owner to the player's only operator.
     *
     * @return the assets claimed
     */
    public static List<AssetRef> claimNew(OperatorRegistry reg, UUID player, String actor, List<AssetRef> carried, Predicate<AssetRef> exists, long now) {
        List<Operator> mine = reg.all().stream().filter(o -> o.members().containsKey(player)).toList();
        if (mine.size() != 1) return List.of();
        List<AssetRef> claimed = new ArrayList<>();
        for (AssetRef a : carried) {
            if (exists.test(a) || reg.ownerOf(a).isPresent()) continue;
            if (reg.assign(actor, mine.get(0).id(), a, now) == OperatorRegistry.Result.OK) claimed.add(a);
        }
        return claimed;
    }
}
