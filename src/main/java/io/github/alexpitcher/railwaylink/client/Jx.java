package io.github.alexpitcher.railwaylink.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Tolerant readers for server payloads on the client: a missing, null or wrong-typed field never throws. Pure, no Minecraft classes. */
public final class Jx {
    private Jx() {}

    public static boolean isNum(JsonElement e) { return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber(); }

    public static int num(JsonElement e) { return isNum(e) ? e.getAsInt() : 0; }

    public static int i(JsonObject o, String k) { return o == null ? 0 : num(o.get(k)); }

    public static long l(JsonObject o, String k) { return o != null && isNum(o.get(k)) ? o.get(k).getAsLong() : 0L; }

    /** Whether the object really carries a map rectangle, so a missing one is never drawn or centred at 0,0 (missing is not zero). */
    public static boolean hasBox(JsonObject a) {
        if (a == null) return false;
        for (String k : new String[] {"minX", "minZ", "maxX", "maxZ"}) if (!isNum(a.get(k))) return false;
        return true;
    }
}
