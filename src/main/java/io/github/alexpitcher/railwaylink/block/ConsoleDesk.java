package io.github.alexpitcher.railwaylink.block;

// Adapted from BorderLink block.ConsoleDesk at 0ade85ad. The scope here is one railway company; the data and the actions are
// the same dashboard service the screen uses, so authority is checked in exactly one place.

import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.console.ConsoleLayout;
import io.github.alexpitcher.railwaylink.console.ConsoleProvider;
import io.github.alexpitcher.railwaylink.console.ConsoleSeat;
import io.github.alexpitcher.railwaylink.console.RailwayConsole;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public final class ConsoleDesk extends BlockEntity implements ConsoleProvider.Station {
    private static final ConsoleProvider.Registry<ConsoleDesk> PROVIDERS = new ConsoleProvider.Registry<>();
    static { PROVIDERS.register("railway", RailwayConsole::suggest, RailwayConsole::new); }
    private UUID id = UUID.randomUUID();
    private String scope = "";      // the operator id this desk belongs to, or "" when not set up yet
    private String scopeUid = "";   // the never-reused identity of that operator, so a deleted-and-recreated id is not silently inherited
    private String preset = "045";
    private ConsoleSeat seat;
    private ConsoleProvider session;

    public ConsoleDesk(BlockPos pos, BlockState state) { super(Content.CONSOLE_ENTITY.get(), pos, state); }
    public ConsoleLayout layout() { return ConsoleBlock.layout(worldPosition, getBlockState()); }
    @Override public AABB getRenderBoundingBox() { return new AABB(worldPosition).inflate(2); }
    public String scope() { return scope; }
    public String scopeUid() { return scopeUid; }
    public String preset() { return preset; }
    public UUID identity() { return id; }
    public boolean occupied() { return seat != null && !seat.isRemoved() && seat.isVehicle(); }

    public void configure(ServerPlayer player) {
        configure(PROVIDERS.suggest("railway", player, worldPosition), preset);
        player.displayClientMessage(Component.translatable(scope.isEmpty() ? "railwaylink.console.first" : "railwaylink.console.hint"), true);
    }

    public void configure(String scope, String preset) {
        this.scope = scope;
        this.scopeUid = io.github.alexpitcher.railwaylink.ServerState.operators().get(scope).map(o -> o.uid()).orElse("");
        this.preset = preset;
        setChanged();
        if (session != null) session = PROVIDERS.open("railway", this);
    }

    @Override public void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putUUID("Console", id);
        tag.putLong("Home", worldPosition.asLong());
        tag.putString("Scope", scope);
        tag.putString("ScopeUid", scopeUid);
        tag.putString("Layout", preset);
    }

    @Override public void load(CompoundTag tag) {
        super.load(tag);
        if (tag.hasUUID("Console") && tag.getLong("Home") == worldPosition.asLong()) {   // a copied block gets a new identity and needs setup
            id = tag.getUUID("Console");
            scope = tag.getString("Scope");
            scopeUid = tag.getString("ScopeUid");
            String layout = tag.getString("Layout");
            if (layout.matches("[0-5]{3}")) preset = layout;
        }
    }

    @Override public boolean owns(ServerPlayer player) {
        return seat != null && !seat.isRemoved() && player.getVehicle() == seat && player.level() == level
                && player.distanceToSqr(Vec3.atCenterOf(worldPosition)) < 9 && !isRemoved();
    }

    public void sit(ServerPlayer player) {
        if (player.isPassenger() || player.isSpectator() || !player.isAlive()) return;
        if (!RailwayConsole.mayUse(player, scope, scopeUid)) {
            player.displayClientMessage(Component.translatable("railwaylink.console.restricted"), true);
            return;
        }
        if (occupied()) {
            player.displayClientMessage(Component.translatable("railwaylink.console.occupied"), true);
            return;
        }
        var frame = layout();
        for (var p : ConsoleLayout.Part.values()) {
            if (!level.isLoaded(frame.at(p)) || level.getBlockState(frame.at(p)) != getBlockState().setValue(ConsoleBlock.PART, p)) return;
        }
        release();
        seat = new ConsoleSeat(Content.SEAT.get(), level);
        seat.anchor(worldPosition);
        Vec3 loc = frame.world(new Vec3(24, 1.28, 29.5));
        seat.setPos(loc.x, loc.y, loc.z);
        if (!level.addFreshEntity(seat) || !player.startRiding(seat, true)) { release(); return; }
        seat.positionRider(player);
        session = PROVIDERS.open("railway", this);
    }

    public void release() {
        if (seat != null) seat.discard();
        seat = null;
        session = null;
    }

    @Override public void update(ServerPlayer player) {
        if (owns(player)) session.tick(player);
    }

    /** The selection of the seated operator's session (test seam). */
    public String selectionOf(ServerPlayer player) { return session instanceof io.github.alexpitcher.railwaylink.console.RailwayConsole r ? r.selection() : ""; }

    public void handle(ServerPlayer player, int mount, String action, String arg) {
        if (owns(player) && seat.getId() == mount && player.isAlive()) session.handle(player, action, arg);
    }
}
