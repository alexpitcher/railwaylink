package io.github.alexpitcher.railwaylink.client;

import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Whether a server admin looks at every company or only their own, remembered on this client between visits. Default: only their own. */
final class AdminViewPref {
    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("railwaylink-client.txt");

    private AdminViewPref() {}

    static boolean load() {
        try { return Files.exists(FILE) && Files.readString(FILE).trim().equals("adminView=true"); } catch (IOException e) { return false; }
    }

    static void save(boolean on) {
        try { Files.writeString(FILE, "adminView=" + on + "\n"); } catch (IOException ignored) { /* a preference, not worth failing a click */ }
    }
}
