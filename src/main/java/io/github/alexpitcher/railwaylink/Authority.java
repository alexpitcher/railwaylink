package io.github.alexpitcher.railwaylink;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

/**
 * Who counts as a RailwayLink server administrator. Always evaluated on the server from the live player, never from a packet.
 * Same rule as BorderLink: the integrated-server owner (the person who opened their own singleplayer world, cheats or not), or
 * anyone with permission level 2. LAN guests are not the owner and get nothing extra.
 */
public final class Authority {
    public static final int ADMIN_LEVEL = 2;

    private Authority() {}

    public static boolean isAdmin(ServerPlayer player) {
        var server = player.getServer();
        if (server != null && server.isSingleplayerOwner(player.getGameProfile())) return true;
        return player.hasPermissions(ADMIN_LEVEL);
    }

    /** A command source: a player is judged as {@link #isAdmin(ServerPlayer)}; the console and command blocks by permission level. */
    public static boolean isAdmin(CommandSourceStack source) {
        if (source.hasPermission(ADMIN_LEVEL)) return true; // the source's own level counts, so /execute and the console keep working
        return source.getEntity() instanceof ServerPlayer p && isAdmin(p);
    }
}
