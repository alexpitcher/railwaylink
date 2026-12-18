package io.github.alexpitcher.railwaylink.core.cancel;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.platform.SafeFileIo;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Persists pending cancellations so an admin's cancel survives a server restart. */
public final class CancellationStore {
    public static final int VERSION = 1;

    private CancellationStore() {}

    public static void save(Path file, CancellationBook book) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        JsonArray arr = new JsonArray();
        for (CancellationBook.Key k : book.pending()) {
            JsonObject o = new JsonObject();
            o.addProperty("dimension", k.dimension());
            o.addProperty("sidingId", k.sidingId());
            o.addProperty("index", k.departureIndex());
            arr.add(o);
        }
        root.add("pending", arr);
        SafeFileIo.writeAtomic(file, new GsonBuilder().setPrettyPrinting().create().toJson(root).getBytes(StandardCharsets.UTF_8), CancellationStore::isValid);
    }

    public static List<CancellationBook.Key> load(Path file) {
        var read = SafeFileIo.readValid(file, CancellationStore::isValid);
        List<CancellationBook.Key> out = new ArrayList<>();
        if (read.isEmpty()) return out;
        JsonObject root = JsonParser.parseString(new String(read.get().data(), StandardCharsets.UTF_8)).getAsJsonObject();
        for (var el : root.getAsJsonArray("pending")) {
            JsonObject o = el.getAsJsonObject();
            out.add(new CancellationBook.Key(o.get("dimension").getAsString(), o.get("sidingId").getAsLong(), o.get("index").getAsInt()));
        }
        return out;
    }

    static boolean isValid(byte[] bytes) {
        try {
            JsonObject root = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            return root.has("version") && root.get("version").getAsInt() <= VERSION && root.has("pending");
        } catch (RuntimeException e) {
            return false;
        }
    }
}
