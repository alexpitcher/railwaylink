package io.github.alexpitcher.railwaylink.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** Client entry for dashboard replies. Only ever called on the physical client, on Minecraft's client thread. */
public final class DashboardClient {
    private DashboardClient() {}

    public static void receive(BlockPos pos, String json) {
        var mc = Minecraft.getInstance();
        if (!mc.isSameThread()) throw new IllegalStateException("dashboard replies must be handled on the client thread");
        if (mc.player == null || mc.level == null) return; // left the world while a reply was in flight
        JsonObject reply;
        try { reply = JsonParser.parseString(json).getAsJsonObject(); } catch (RuntimeException e) { return; }
        if (mc.screen instanceof DashboardScreen s) {
            if (s.pos().equals(pos)) s.update(reply);
            return;
        }
        if (reply.has("open") && reply.has("snapshot")) {
            var screen = new DashboardScreen(pos);
            screen.update(reply);
            mc.setScreen(screen);
        }
    }
}
