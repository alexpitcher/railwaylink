package io.github.alexpitcher.railwaylink.core.cancel;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.platform.SafeFileIo;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Persists {@link Pins} so a restart does not turn a pinned control back into an unpinned one. */
public final class PinStore {
    public static final int VERSION = 1;

    private PinStore() {}

    public static void save(Path file, Pins pins) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        JsonArray arr = new JsonArray();
        pins.snapshot().forEach((k, p) -> {
            JsonObject o = new JsonObject();
            o.addProperty("dimension", k.dimension());
            o.addProperty("sidingId", k.sidingId());
            o.addProperty("index", k.departureIndex());
            o.addProperty("due", p.dueMillis());
            o.addProperty("time", p.time());
            arr.add(o);
        });
        root.add("pins", arr);
        SafeFileIo.writeAtomic(file, new GsonBuilder().setPrettyPrinting().create().toJson(root).getBytes(StandardCharsets.UTF_8), PinStore::isValid);
    }

    public static Map<CancellationBook.Key, Pins.Pin> load(Path file) {
        Map<CancellationBook.Key, Pins.Pin> out = new HashMap<>();
        var read = SafeFileIo.readValid(file, PinStore::isValid);
        if (read.isEmpty()) return out;
        JsonObject root = JsonParser.parseString(new String(read.get().data(), StandardCharsets.UTF_8)).getAsJsonObject();
        for (var el : root.getAsJsonArray("pins")) {
            JsonObject o = el.getAsJsonObject();
            out.put(new CancellationBook.Key(o.get("dimension").getAsString(), o.get("sidingId").getAsLong(), o.get("index").getAsInt()),
                    new Pins.Pin(o.get("due").getAsLong(), o.get("time").getAsLong()));
        }
        return out;
    }

    static boolean isValid(byte[] bytes) {
        try {
            JsonObject root = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            return root.has("version") && root.get("version").getAsInt() <= VERSION && root.has("pins");
        } catch (RuntimeException e) {
            return false;
        }
    }
}
