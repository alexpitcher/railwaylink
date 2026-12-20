package io.github.alexpitcher.railwaylink.console;

// Adapted from BorderLink admin.ConsoleSettings at 0ade85ad: a short-lived, server-held edit that must still match the desk when saved.

import io.github.alexpitcher.railwaylink.Authority;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.block.ConsoleDesk;
import io.github.alexpitcher.railwaylink.network.DashboardNet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID)
public final class ConsoleSettings {
    private record Edit(BlockPos pos, UUID desk, String oldScope, String oldLayout, long expires) {}
    private static final Map<UUID, Edit> EDITS = new HashMap<>();

    private ConsoleSettings() {}

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) { EDITS.remove(e.getEntity().getUUID()); }

    private static boolean mayEdit(ServerPlayer p, ConsoleDesk desk) {
        return p.isAlive() && !p.isSpectator() && p.level() == desk.getLevel() && p.distanceToSqr(Vec3.atCenterOf(desk.getBlockPos())) <= 64
                && (!desk.occupied() || desk.owns(p)) && (desk.scope().isEmpty() || RailwayConsole.mayUse(p, desk.scope(), desk.scopeUid()));
    }

    /** The companies this player may point a desk at: those they are staff of, or every company for a server administrator. */
    private static ListTag options(ServerPlayer p) {
        var list = new ListTag();
        ServerState.operators().all().stream().filter(o -> Authority.isAdmin(p) || o.members().containsKey(p.getUUID())).limit(64).forEach(o -> {
            var t = new CompoundTag();
            t.putString("key", o.id()); t.putString("name", o.name());
            list.add(t);
        });
        return list;
    }

    public static void open(ServerPlayer p, ConsoleDesk desk) {
        var opts = options(p);
        if (!mayEdit(p, desk) || opts.isEmpty()) { p.displayClientMessage(Component.translatable("railwaylink.console.restricted"), true); return; }
        var t = new CompoundTag();
        t.putLong("pos", desk.getBlockPos().asLong());
        t.putUUID("desk", desk.identity());
        t.putString("scope", desk.scope());
        t.putString("layout", desk.preset());
        t.put("options", opts);
        EDITS.put(p.getUUID(), new Edit(desk.getBlockPos(), desk.identity(), desk.scope(), desk.preset(), p.level().getGameTime() + 2400));
        DashboardNet.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new DashboardNet.ConsoleView(-1, t));
    }

    public static void save(ServerPlayer p, DashboardNet.ConsoleSetup req) {
        var edit = EDITS.remove(p.getUUID());
        boolean ok = edit != null && edit.expires() >= p.level().getGameTime() && edit.pos().equals(req.pos()) && edit.desk().equals(req.instance())
                && p.level().isLoaded(edit.pos()) && p.level().getBlockEntity(edit.pos()) instanceof ConsoleDesk desk
                && desk.identity().equals(edit.desk()) && desk.scope().equals(edit.oldScope()) && desk.preset().equals(edit.oldLayout())
                && mayEdit(p, desk) && req.layout().matches("[0-5]{3}")
                && ServerState.operators().get(req.scope()).isPresent() && RailwayConsole.mayUse(p, req.scope(), "");
        if (!ok) { p.displayClientMessage(Component.translatable("railwaylink.console.expired"), true); return; }
        var desk = (ConsoleDesk) p.level().getBlockEntity(edit.pos());
        desk.configure(req.scope(), req.layout());
        ServerState.operators().log(p.getGameProfile().getName(), "console", "configured console " + desk.identity() + ": " + req.scope() + " / " + req.layout(), System.currentTimeMillis());
        p.displayClientMessage(Component.translatable("railwaylink.console.saved"), true);
    }
}
