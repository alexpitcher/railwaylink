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

/** Persists holds (pending, held and released-but-not-yet-started) so a restart does not silently let held trains go. */
public final class HoldStore {
    public static final int VERSION = 1;

    private HoldStore() {}

    public static void save(Path file, HoldBook book) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        JsonArray arr = new JsonArray();
        book.snapshot().forEach((k, s) -> {
            JsonObject o = new JsonObject();
            o.addProperty("dimension", k.dimension());
            o.addProperty("sidingId", k.sidingId());
            o.addProperty("index", k.departureIndex());
            o.addProperty("state", s.name());
            arr.add(o);
        });
        root.add("holds", arr);
        SafeFileIo.writeAtomic(file, new GsonBuilder().setPrettyPrinting().create().toJson(root).getBytes(StandardCharsets.UTF_8), HoldStore::isValid);
    }

    public static Map<CancellationBook.Key, HoldBook.State> load(Path file) {
        Map<CancellationBook.Key, HoldBook.State> out = new HashMap<>();
        var read = SafeFileIo.readValid(file, HoldStore::isValid);
        if (read.isEmpty()) return out;
        JsonObject root = JsonParser.parseString(new String(read.get().data(), StandardCharsets.UTF_8)).getAsJsonObject();
        for (var el : root.getAsJsonArray("holds")) {
            JsonObject o = el.getAsJsonObject();
            out.put(new CancellationBook.Key(o.get("dimension").getAsString(), o.get("sidingId").getAsLong(), o.get("index").getAsInt()),
                    HoldBook.State.valueOf(o.get("state").getAsString()));
        }
        return out;
    }

    static boolean isValid(byte[] bytes) {
        try {
            JsonObject root = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            return root.has("version") && root.get("version").getAsInt() <= VERSION && root.has("holds");
        } catch (RuntimeException e) {
            return false;
        }
    }
}
