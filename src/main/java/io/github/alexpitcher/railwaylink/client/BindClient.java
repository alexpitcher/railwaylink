package io.github.alexpitcher.railwaylink.client;

import io.github.alexpitcher.railwaylink.network.BindNet;
import io.github.alexpitcher.railwaylink.network.DashboardNet;
import net.minecraft.client.Minecraft;

/** Opens the bind screen the server offered. Client only. */
public final class BindClient {
    private BindClient() {}

    public static void open(BindNet.Offer offer) {
        Minecraft.getInstance().setScreen(new BindScreen(offer));
    }

    static void send(BindNet.Kind kind, net.minecraft.core.BlockPos pos, boolean unbind, String operator) {
        DashboardNet.CHANNEL.sendToServer(new BindNet.Set(pos, kind, unbind, operator));
    }
}
