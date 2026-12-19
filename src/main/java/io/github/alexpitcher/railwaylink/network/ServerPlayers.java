package io.github.alexpitcher.railwaylink.network;

import io.github.alexpitcher.railwaylink.dashboard.AdminActions;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;

/** Name lookups for staff management: online players first, then the server's profile cache. */
public final class ServerPlayers implements AdminActions.Players {
    private final MinecraftServer server;

    public ServerPlayers(MinecraftServer server) { this.server = server; }

    @Override public Optional<UUID> uuidOf(String name) {
        var online = server.getPlayerList().getPlayerByName(name);
        if (online != null) return Optional.of(online.getUUID());
        var cache = server.getProfileCache();
        return cache == null ? Optional.empty() : cache.get(name).map(com.mojang.authlib.GameProfile::getId);
    }

    @Override public String nameOf(UUID id) {
        var online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getGameProfile().getName();
        var cache = server.getProfileCache();
        return cache == null ? id.toString() : cache.get(id).map(com.mojang.authlib.GameProfile::getName).orElse(id.toString());
    }
}
