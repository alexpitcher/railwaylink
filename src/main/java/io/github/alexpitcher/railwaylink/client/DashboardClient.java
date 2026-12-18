package io.github.alexpitcher.railwaylink.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** Client entry for dashboard replies. Only ever called on the physical client. */
public final class DashboardClient {
    private DashboardClient() {}

    public static void receive(BlockPos pos, String json) {
        JsonObject reply = JsonParser.parseString(json).getAsJsonObject();
        var mc = Minecraft.getInstance();
        if (mc.screen instanceof DashboardScreen s && s.pos().equals(pos)) { s.update(reply); return; }
        if (reply.has("open") && reply.has("snapshot")) {
            var screen = new DashboardScreen(pos);
            screen.update(reply);
            mc.setScreen(screen);
        }
    }
}
