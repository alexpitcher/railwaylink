package io.github.alexpitcher.railwaylink.command;

import io.github.alexpitcher.railwaylink.Authority;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.core.control.ServiceControls;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Operator;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.mtr.Cancellations;
import io.github.alexpitcher.railwaylink.mtr.Holds;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.mtr.Events;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import io.github.alexpitcher.railwaylink.mtr.ServiceActions;
import io.github.alexpitcher.railwaylink.mtr.ServiceActions.Action;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * {@code /railwaylink ...}. Everything is resolved in the dimension the command is run from. Server operators
 * (permission level 2, including the console) manage operators and may control any depot; everyone else may only
 * control depots owned by an operator they belong to.
 */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID)
public final class RailwayCommands {
    private static final SimpleCommandExceptionType FAIL = new SimpleCommandExceptionType(Component.literal("failed"));

    private RailwayCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent e) { register(e.getDispatcher()); }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        // See docs/permissions.md. Creating, deleting and assigning are server-wide and need vanilla permission 2; an operator's own
        // administrators may list/inspect it and manage its staff without it (checked per operator in the handlers).
        LiteralArgumentBuilder<CommandSourceStack> admin = Commands.literal("operator").requires(s -> Authority.isAdmin(s) || s.getEntity() instanceof net.minecraft.server.level.ServerPlayer);
        admin.then(Commands.literal("create").requires(s -> Authority.isAdmin(s)).then(Commands.argument("id", StringArgumentType.word())
                .then(Commands.argument("name", StringArgumentType.greedyString()).executes(c -> create(c)))));
        admin.then(Commands.literal("delete").requires(s -> Authority.isAdmin(s)).then(Commands.argument("id", StringArgumentType.word()).executes(c -> delete(c))));
        admin.then(Commands.literal("list").executes(c -> list(c)));
        admin.then(Commands.literal("info").then(Commands.argument("id", StringArgumentType.word()).executes(c -> info(c))));
        admin.then(Commands.literal("member").then(Commands.argument("id", StringArgumentType.word())
                .then(Commands.literal("add").then(Commands.argument("player", GameProfileArgument.gameProfile())
                        .then(Commands.literal("admin").executes(c -> member(c, Role.ADMIN)))
                        .then(Commands.literal("dispatcher").executes(c -> member(c, Role.DISPATCHER)))))
                .then(Commands.literal("remove").then(Commands.argument("player", GameProfileArgument.gameProfile()).executes(c -> unmember(c))))));
        for (AssetRef.Kind kind : AssetRef.Kind.values()) {
            if (kind == AssetRef.Kind.RAIL) continue; // track is claimed by area (claimtrack), not by name
            String word = kind.name().toLowerCase(Locale.ROOT);
            admin.then(Commands.literal("assign").requires(s -> Authority.isAdmin(s)).then(Commands.argument("id", StringArgumentType.word())
                    .then(Commands.literal(word).then(Commands.argument("name", StringArgumentType.string()).executes(c -> assign(c, kind, true))))));
            admin.then(Commands.literal("unassign").requires(s -> Authority.isAdmin(s)).then(Commands.argument("id", StringArgumentType.word())
                    .then(Commands.literal(word).then(Commands.argument("name", StringArgumentType.string()).executes(c -> assign(c, kind, false))))));
        }
        admin.then(Commands.literal("claimtrack").requires(s -> Authority.isAdmin(s)).then(Commands.argument("id", StringArgumentType.word())
                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 2000)).executes(c -> claimTrack(c, true))))
                .then(Commands.literal("release").then(Commands.argument("radius", IntegerArgumentType.integer(1, 2000)).executes(c -> claimTrack(c, false)))));
        LiteralArgumentBuilder<CommandSourceStack> agreement = Commands.literal("agreement");
        agreement.then(Commands.literal("list").executes(c -> agreementList(c)));
        agreement.then(Commands.literal("revoke").then(Commands.argument("id", StringArgumentType.word()).executes(c -> agreementRevoke(c))));
        agreement.then(Commands.literal("track").then(Commands.argument("trackOperator", StringArgumentType.word())
                .then(Commands.argument("trainOperator", StringArgumentType.word()).executes(c -> agreementTrack(c, 0))
                        .then(Commands.argument("hours", IntegerArgumentType.integer(1, 24 * 365)).executes(c -> agreementTrack(c, IntegerArgumentType.getInteger(c, "hours")))))));
        agreement.then(Commands.literal("access").then(Commands.argument("stationOperator", StringArgumentType.word())
                .then(Commands.argument("trainOperator", StringArgumentType.word())
                        .then(Commands.argument("station", StringArgumentType.string()).executes(c -> agreementAccess(c, 0))
                                .then(Commands.argument("hours", IntegerArgumentType.integer(1, 24 * 365)).executes(c -> agreementAccess(c, IntegerArgumentType.getInteger(c, "hours"))))))));
        agreement.then(Commands.literal("grant").then(Commands.argument("grantor", StringArgumentType.word())
                .then(Commands.argument("grantee", StringArgumentType.word())
                        .then(Commands.argument("station", StringArgumentType.string()).executes(c -> agreementGrant(c, 0))
                                .then(Commands.argument("hours", IntegerArgumentType.integer(1, 24 * 365)).executes(c -> agreementGrant(c, IntegerArgumentType.getInteger(c, "hours"))))))));

        LiteralArgumentBuilder<CommandSourceStack> depot = Commands.literal("depot");
        for (var op : io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp.values())
            depot.then(Commands.literal(op.name().toLowerCase(Locale.ROOT)).then(Commands.argument("depot", StringArgumentType.string()).executes(c -> depotOp(c, op))));

        d.register(Commands.literal("railwaylink")
                .then(admin)
                .then(agreement)
                .then(depot)
                .then(Commands.literal("schedule")
                        .then(Commands.literal("list").executes(c -> scheduleList(c)))
                        .then(Commands.literal("cancel").then(Commands.argument("id", StringArgumentType.word()).executes(c -> scheduleCancel(c))))
                        .then(Commands.literal("depot").then(Commands.argument("op", StringArgumentType.word()).then(Commands.argument("minutes", IntegerArgumentType.integer(1, 7 * 24 * 60))
                                .then(Commands.argument("depot", StringArgumentType.string()).executes(c -> scheduleDepot(c)))))))
                .then(Commands.literal("interchange")
                        .then(Commands.literal("list").executes(c -> interchangeList(c)))
                        .then(Commands.literal("add").then(Commands.argument("a", StringArgumentType.string()).then(Commands.argument("b", StringArgumentType.string()).then(Commands.argument("seconds", IntegerArgumentType.integer(1, 3600)).executes(c -> interchangeEdit(c, true))))))
                        .then(Commands.literal("delete").then(Commands.argument("id", StringArgumentType.word()).executes(c -> interchangeDelete(c))))
                        .then(Commands.literal("remove").then(Commands.argument("a", StringArgumentType.string()).then(Commands.argument("b", StringArgumentType.string()).executes(c -> interchangeEdit(c, false))))))
                .then(Commands.literal("connections").then(Commands.argument("station", StringArgumentType.string()).executes(c -> connections(c))))
                .then(Commands.literal("announce").requires(s -> Authority.isAdmin(s))
                        .then(Commands.literal("on").executes(c -> announce(c, true)))
                        .then(Commands.literal("off").executes(c -> announce(c, false))))
                .then(Commands.literal("events").executes(c -> events(c)).then(Commands.argument("count", IntegerArgumentType.integer(1, 100)).executes(c -> events(c))))
                .then(Commands.literal("board").then(Commands.literal("bind").then(Commands.argument("station", StringArgumentType.string()).executes(c -> bindBoard(c, true))))
                        .then(Commands.literal("unbind").executes(c -> bindBoard(c, false))))
                .then(Commands.literal("workstation").then(Commands.literal("bind").then(Commands.argument("operator", StringArgumentType.word()).executes(c -> bindWorkstation(c, true))))
                        .then(Commands.literal("unbind").executes(c -> bindWorkstation(c, false))))
                .then(Commands.literal("train").then(Commands.literal("withdraw").then(Commands.argument("depot", StringArgumentType.string())
                        .then(Commands.argument("siding", IntegerArgumentType.integer(1, 64)).then(Commands.argument("index", IntegerArgumentType.integer(0)).executes(c -> withdraw(c)))))))
                .then(Commands.literal("trains").then(Commands.argument("depot", StringArgumentType.string()).executes(c -> trains(c))))
                .then(Commands.literal("dwell").then(Commands.argument("station", StringArgumentType.string())
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 600)).executes(c -> dwell(c)))))
                .then(Commands.literal("depots").executes(c -> depots(c)))
                .then(Commands.literal("routes").executes(c -> routes(c)))
                .then(Commands.literal("services").then(Commands.argument("depot", StringArgumentType.string()).executes(c -> services(c))))
                .then(Commands.literal("cancel").then(Commands.argument("depot", StringArgumentType.string())
                        .then(Commands.argument("siding", IntegerArgumentType.integer(1))
                                .then(Commands.argument("index", IntegerArgumentType.integer(0)).executes(c -> control(c, Action.CANCEL))))))
                .then(Commands.literal("reinstate").then(Commands.argument("depot", StringArgumentType.string())
                        .then(Commands.argument("siding", IntegerArgumentType.integer(1))
                                .then(Commands.argument("index", IntegerArgumentType.integer(0)).executes(c -> control(c, Action.REINSTATE))))))
                .then(Commands.literal("hold").then(Commands.argument("depot", StringArgumentType.string())
                        .then(Commands.argument("siding", IntegerArgumentType.integer(1))
                                .then(Commands.argument("index", IntegerArgumentType.integer(0)).executes(c -> control(c, Action.HOLD))))))
                .then(Commands.literal("release").then(Commands.argument("depot", StringArgumentType.string())
                        .then(Commands.argument("siding", IntegerArgumentType.integer(1))
                                .then(Commands.argument("index", IntegerArgumentType.integer(0)).executes(c -> control(c, Action.RELEASE))))))
                .then(Commands.literal("audit").requires(s -> Authority.isAdmin(s)).executes(c -> audit(c))));
    }

    // ---- helpers -------------------------------------------------------------------------------------------------

    private static OperatorRegistry reg() { return ServerState.operators(); }

    private static String dim(CommandContext<CommandSourceStack> c) {
        return MtrNetwork.dimensionId(c.getSource().getLevel().dimension().location().toString());
    }

    private static UUID actorId(CommandSourceStack s) {
        return s.getEntity() != null ? s.getEntity().getUUID() : new UUID(0, 0);
    }

    private static String actorLabel(CommandSourceStack s) {
        return s.getEntity() != null ? s.getEntity().getUUID().toString() : "console";
    }

    private static int say(CommandContext<CommandSourceStack> c, String msg) {
        c.getSource().sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }

    private static int fail(CommandContext<CommandSourceStack> c, String msg) throws CommandSyntaxException {
        c.getSource().sendFailure(Component.literal(msg));
        throw FAIL.create();
    }

    private static long now() { return System.currentTimeMillis(); }

    private static <T> List<T> matching(List<T> all, String name, java.util.function.Function<T, String> nameOf, java.util.function.Function<T, String> hexOf) {
        String want = name.startsWith("#") ? name.substring(1) : name;
        List<T> byHex = all.stream().filter(t -> hexOf.apply(t).equalsIgnoreCase(want)).toList();
        if (name.startsWith("#")) return byHex;
        return all.stream().filter(t -> nameOf.apply(t).equalsIgnoreCase(name)).toList();
    }

    private static MtrNetwork.DepotInfo oneDepot(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        if (!MtrNetwork.isAvailable(dim(c))) fail(c, "MTR has no data for this dimension yet.");
        var hits = matching(MtrNetwork.depots(dim(c)), name, MtrNetwork.DepotInfo::name, MtrNetwork.DepotInfo::hexId);
        if (hits.isEmpty()) fail(c, "No depot named \"" + name + "\" in this dimension. Use /railwaylink depots.");
        if (hits.size() > 1) fail(c, hits.size() + " depots are called \"" + name + "\"; use its id, e.g. #" + hits.get(0).hexId());
        return hits.get(0);
    }

    private static String ownerLabel(AssetRef ref) { return reg().ownerOf(ref).map(Operator::id).orElse("unassigned"); }

    // ---- operator management (permission level 2) ----------------------------------------------------------------

    private static int create(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var r = reg().create(actorLabel(c.getSource()), StringArgumentType.getString(c, "id"), StringArgumentType.getString(c, "name").trim(), now());
        if (r != OperatorRegistry.Result.OK) fail(c, "Could not create operator: " + r + " (ids are 1-32 of a-z 0-9 _ -)");
        return say(c, "Created operator " + StringArgumentType.getString(c, "id") + ".");
    }

    private static int delete(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var r = reg().delete(actorLabel(c.getSource()), StringArgumentType.getString(c, "id"), now());
        if (r != OperatorRegistry.Result.OK) fail(c, "Could not delete: " + r);
        return say(c, "Deleted operator. Its depots and routes are now unassigned.");
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        var s = c.getSource();
        var all = reg().all().stream().filter(o -> Authority.isAdmin(s) || o.members().containsKey(actorId(s))).toList();
        if (all.isEmpty()) return say(c, Authority.isAdmin(s) ? "No operators yet. /railwaylink operator create <id> <name>" : "You are not a member of any operator.");
        for (Operator o : all) say(c, o.id() + ": " + o.name() + " (" + o.members().size() + " members, " + o.assets().size() + " assets)");
        return all.size();
    }

    private static int info(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var op = reg().get(StringArgumentType.getString(c, "id")).orElse(null);
        if (op == null || (!Authority.isAdmin(c.getSource()) && !op.members().containsKey(actorId(c.getSource())))) fail(c, "Unknown operator.");
        say(c, op.id() + ": " + op.name());
        op.members().forEach((u, r) -> say(c, "  " + r.name().toLowerCase(Locale.ROOT) + " " + name(c, u)));
        op.assets().stream().filter(a -> a.kind() != AssetRef.Kind.RAIL).forEach(a -> say(c, "  " + a.kind().name().toLowerCase(Locale.ROOT) + " " + assetName(a)));
        long rails = op.assets().stream().filter(a -> a.kind() == AssetRef.Kind.RAIL).count();
        if (rails > 0) say(c, "  " + rails + " rails");
        return 1;
    }

    private static String name(CommandContext<CommandSourceStack> c, UUID u) {
        return c.getSource().getServer().getProfileCache().get(u).map(GameProfile::getName).orElse(u.toString());
    }

    private static String assetName(AssetRef a) {
        if (a.kind() == AssetRef.Kind.DEPOT) {
            for (var d : MtrNetwork.depots(a.dimension())) if (d.ref().equals(a)) return d.name() + " #" + d.hexId();
        } else if (a.kind() == AssetRef.Kind.STATION) {
            return stationName(a);
        } else {
            for (var r : MtrNetwork.routes(a.dimension())) if (r.ref().equals(a)) return r.name() + " #" + r.hexId();
        }
        return a.dimension() + " id " + a.mtrId();
    }

    /** A server admin, or an administrator of the operator named in the command, may manage that operator's staff; anyone else is refused and audited. */
    private static void requireManager(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var s = c.getSource();
        String id = StringArgumentType.getString(c, "id");
        if (reg().canManage(actorId(s), Authority.isAdmin(s), id)) return;
        reg().log(actorLabel(s), "denied", "manage members of " + id, now());
        fail(c, "Only an administrator of that operator (or a server admin) can manage its staff.");
    }

    private static int member(CommandContext<CommandSourceStack> c, Role role) throws CommandSyntaxException {
        requireManager(c);
        int n = 0;
        for (GameProfile p : GameProfileArgument.getGameProfiles(c, "player")) {
            var r = reg().setMember(actorLabel(c.getSource()), StringArgumentType.getString(c, "id"), p.getId(), role, now());
            if (r != OperatorRegistry.Result.OK) fail(c, "Could not set " + p.getName() + ": " + r);
            n++;
            say(c, p.getName() + " is now " + role.name().toLowerCase(Locale.ROOT) + " of " + StringArgumentType.getString(c, "id") + ".");
        }
        return n;
    }

    private static int unmember(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        requireManager(c);
        int n = 0;
        for (GameProfile p : GameProfileArgument.getGameProfiles(c, "player")) {
            var r = reg().removeMember(actorLabel(c.getSource()), StringArgumentType.getString(c, "id"), p.getId(), now());
            if (r != OperatorRegistry.Result.OK) fail(c, "Could not remove " + p.getName() + ": " + r);
            n++;
            say(c, "Removed " + p.getName() + ".");
        }
        return n;
    }

    private static int assign(CommandContext<CommandSourceStack> c, AssetRef.Kind kind, boolean add) throws CommandSyntaxException {
        String name = StringArgumentType.getString(c, "name");
        String id = StringArgumentType.getString(c, "id");
        if (!MtrNetwork.isAvailable(dim(c))) fail(c, "MTR has no data for this dimension yet.");
        AssetRef ref;
        if (kind == AssetRef.Kind.DEPOT) ref = oneDepot(c, name).ref();
        else if (kind == AssetRef.Kind.STATION) ref = oneStation(c, name).ref();
        else {
            var hits = matching(MtrNetwork.routes(dim(c)), name, MtrNetwork.RouteInfo::name, MtrNetwork.RouteInfo::hexId);
            if (hits.isEmpty()) fail(c, "No route named \"" + name + "\" in this dimension.");
            if (hits.size() > 1) fail(c, hits.size() + " routes are called \"" + name + "\"; use its id, e.g. #" + hits.get(0).hexId());
            ref = hits.get(0).ref();
        }
        var r = add ? reg().assign(actorLabel(c.getSource()), id, ref, now()) : reg().unassign(actorLabel(c.getSource()), id, ref, now());
        if (r != OperatorRegistry.Result.OK) fail(c, (add ? "Could not assign: " : "Could not unassign: ") + r);
        return say(c, (add ? "Assigned " : "Unassigned ") + kind.name().toLowerCase(Locale.ROOT) + " " + name + (add ? " to " : " from ") + id + ".");
    }


    /** Assigns (or releases) every unowned (or owned) rail with a node within the radius of the caller to an operator. */
    private static int claimTrack(CommandContext<CommandSourceStack> c, boolean claim) throws CommandSyntaxException {
        if (!MtrNetwork.isAvailable(dim(c))) fail(c, "MTR has no data for this dimension yet.");
        var pos = c.getSource().getPosition();
        int radius = IntegerArgumentType.getInteger(c, "radius");
        String id = claim ? StringArgumentType.getString(c, "id") : null;
        int changed = 0;
        for (long key : MtrNetwork.railsNear(dim(c), pos.x, pos.y, pos.z, radius)) {
            var ref = new AssetRef(AssetRef.Kind.RAIL, dim(c), key);
            if (claim) {
                if (reg().ownerOf(ref).isPresent()) continue;
                if (reg().assign(actorLabel(c.getSource()), id, ref, now()) == OperatorRegistry.Result.OK) changed++;
            } else {
                var owner = reg().ownerOf(ref);
                if (owner.isPresent() && reg().unassign(actorLabel(c.getSource()), owner.get().id(), ref, now()) == OperatorRegistry.Result.OK) changed++;
            }
        }
        return say(c, (claim ? "Assigned " + changed + " unowned rail(s) within " + radius + " blocks to " + id + "." : "Released " + changed + " rail(s) within " + radius + " blocks."));
    }

    private static MtrNetwork.StationInfo oneStation(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        if (!MtrNetwork.isAvailable(dim(c))) fail(c, "MTR has no data for this dimension yet.");
        var hits = matching(MtrNetwork.stations(dim(c)), name, MtrNetwork.StationInfo::name, MtrNetwork.StationInfo::hexId);
        if (hits.isEmpty()) fail(c, "No station named \"" + name + "\" in this dimension.");
        if (hits.size() > 1) fail(c, hits.size() + " stations are called \"" + name + "\"; use its id, e.g. #" + hits.get(0).hexId());
        return hits.get(0);
    }

    private static String stationName(AssetRef a) {
        for (var s : MtrNetwork.stations(a.dimension())) if (s.ref().equals(a)) return s.name();
        return a.dimension() + " id " + a.mtrId();
    }

    private static int agreementGrant(CommandContext<CommandSourceStack> c, int hours) throws CommandSyntaxException {
        String grantor = StringArgumentType.getString(c, "grantor"), grantee = StringArgumentType.getString(c, "grantee");
        var s = c.getSource();
        if (!reg().canManageAgreement(actorId(s), Authority.isAdmin(s), grantor)) fail(c, "Only an administrator of " + grantor + " (or a server admin) can grant rights over its services.");
        var station = oneStation(c, StringArgumentType.getString(c, "station"));
        long expires = hours == 0 ? 0 : now() + hours * 3_600_000L;
        var g = reg().grantHold(actorLabel(s), grantor, grantee, station.ref(), expires, now());
        switch (g.result()) {
            case OK -> { return say(c, "Agreement " + g.id() + ": staff of " + grantee + " may hold and release " + grantor + "'s departures that serve " + station.name()
                    + (hours == 0 ? ", until revoked." : " for " + hours + " hours.")); }
            case STATION_NOT_OWNED_BY_GRANTEE -> fail(c, station.name() + " is not owned by " + grantee + ". Assign it first: /railwaylink operator assign " + grantee + " station \"" + station.name() + "\"");
            default -> fail(c, "Could not create the agreement: " + g.result());
        }
        return 0;
    }

    private static int agreementAccess(CommandContext<CommandSourceStack> c, int hours) throws CommandSyntaxException {
        String stationOp = StringArgumentType.getString(c, "stationOperator"), trainOp = StringArgumentType.getString(c, "trainOperator");
        var s = c.getSource();
        if (!reg().canManageAgreement(actorId(s), Authority.isAdmin(s), stationOp)) fail(c, "Only an administrator of " + stationOp + " (or a server admin) can let others use its platforms.");
        var station = oneStation(c, StringArgumentType.getString(c, "station"));
        long expires = hours == 0 ? 0 : now() + hours * 3_600_000L;
        var g = reg().grantPlatformAccess(actorLabel(s), stationOp, trainOp, station.ref(), expires, now());
        switch (g.result()) {
            case OK -> { return say(c, "Agreement " + g.id() + ": routes of " + trainOp + " may stop at " + station.name() + (hours == 0 ? ", until revoked." : " for " + hours + " hours.")); }
            case STATION_NOT_OWNED_BY_GRANTOR -> fail(c, station.name() + " is not owned by " + stationOp + ".");
            default -> fail(c, "Could not create the agreement: " + g.result());
        }
        return 0;
    }

    private static int announce(CommandContext<CommandSourceStack> c, boolean on) {
        io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.PUBLIC_ANNOUNCEMENTS.set(on);
        io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.SPEC.save();
        return say(c, "Public announcements of confirmed cancellations, holds and late departures are " + (on ? "on" : "off") + ". Operator staff always get operational notices.");
    }

    private static int agreementTrack(CommandContext<CommandSourceStack> c, int hours) throws CommandSyntaxException {
        String trackOp = StringArgumentType.getString(c, "trackOperator"), trainOp = StringArgumentType.getString(c, "trainOperator");
        var s = c.getSource();
        if (!reg().canManageAgreement(actorId(s), Authority.isAdmin(s), trackOp)) fail(c, "Only an administrator of " + trackOp + " (or a server admin) can let others run over its track.");
        long expires = hours == 0 ? 0 : now() + hours * 3_600_000L;
        var g = reg().grantTrackAccess(actorLabel(s), trackOp, trainOp, dim(c), expires, now());
        if (g.result() != io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.GrantResult.OK) fail(c, "Could not create the agreement: " + g.result());
        return say(c, "Agreement " + g.id() + ": services of " + trainOp + " may run over " + trackOp + "'s track in this dimension" + (hours == 0 ? ", until revoked." : " for " + hours + " hours."));
    }

    private static int agreementRevoke(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        String id = StringArgumentType.getString(c, "id");
        var s = c.getSource();
        var ag = reg().agreements().stream().filter(a -> a.id().equals(id)).findFirst().orElse(null);
        if (ag == null) fail(c, "No agreement " + id + ".");
        boolean allowed = Authority.isAdmin(s) || reg().canManageAgreement(actorId(s), false, ag.grantor()) || reg().canManageAgreement(actorId(s), false, ag.grantee());
        if (!allowed) fail(c, "Only an administrator of " + ag.grantor() + " or " + ag.grantee() + " can revoke it.");
        var r = reg().revokeAgreement(actorLabel(s), id, now());
        if (r != OperatorRegistry.GrantResult.OK) fail(c, "Could not revoke " + id + ": " + r);
        return say(c, "Revoked " + id + ". It takes effect immediately; holds already placed stay until released.");
    }

    private static int agreementList(CommandContext<CommandSourceStack> c) {
        var s = c.getSource();
        var seeing = io.github.alexpitcher.railwaylink.core.operator.Visibility.operatorsOf(reg(), actorId(s), Authority.isAdmin(s), null);
        var list = reg().agreements().stream().filter(a -> io.github.alexpitcher.railwaylink.core.operator.Visibility.agreement(a, seeing, seeing == null ? null : dim(c))).toList();
        if (list.isEmpty()) return say(c, "No agreements.");
        for (var a : list) {
            String state = a.revoked() ? "revoked" : a.activeAt(now()) ? "active" : "expired";
            say(c, a.id() + " [" + state + "] " + a.grantor() + " -> " + a.grantee() + ": " + (switch (a.kind()) { case HOLD -> "hold/release at " + stationName(a.station()); case PLATFORM_ACCESS -> "platform access at " + stationName(a.station()); case TRACK_ACCESS -> "track access in " + a.station().dimension(); }));
        }
        return list.size();
    }

    private static int trains(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var depot = oneDepot(c, StringArgumentType.getString(c, "depot"));
        var list = MtrNetwork.trains(dim(c), depot.ref().mtrId());
        say(c, depot.name() + " (operator: " + ownerLabel(depot.ref()) + "), " + list.size() + " vehicle(s):");
        for (var t : list) say(c, "  siding " + t.sidingOrdinal() + (t.departureIndex() >= 0 ? " #" + t.departureIndex() : "") + (t.onRoute() ? (t.moving() ? " running " : " stopped ") + t.route() + ": " + t.at() + " -> " + t.next() : " parked in depot"));
        return list.size();
    }

    /** Binds (or unbinds) the control-room workstation the caller is looking at. An operator administrator, or a server admin. */
    private static int bindWorkstation(CommandContext<CommandSourceStack> c, boolean bind) throws CommandSyntaxException {
        var s = c.getSource();
        var player = s.getPlayerOrException();
        var hit = player.pick(6.0, 0f, false);
        if (!(hit instanceof net.minecraft.world.phys.BlockHitResult bh) || !(player.level().getBlockEntity(bh.getBlockPos()) instanceof io.github.alexpitcher.railwaylink.block.WorkstationBlockEntity ws))
            fail(c, "Look at a Control Room Workstation (within 6 blocks).");
        var bh2 = (net.minecraft.world.phys.BlockHitResult) hit;
        var ws2 = (io.github.alexpitcher.railwaylink.block.WorkstationBlockEntity) player.level().getBlockEntity(bh2.getBlockPos());
        if (!bind) {
            String current = ws2.operator();
            if (current != null && !reg().canManage(actorId(s), Authority.isAdmin(s), current)) fail(c, "Only an administrator of " + current + " (or a server admin) can unbind it.");
            ws2.bind(null);
            reg().log(actorLabel(s), "workstation", "unbound " + bh2.getBlockPos().toShortString(), now());
            return say(c, "Workstation unbound.");
        }
        String op = StringArgumentType.getString(c, "operator");
        if (reg().get(op).isEmpty()) fail(c, "Unknown operator " + op + ".");
        String existing = ws2.operator();
        if (existing != null && !existing.equals(op) && reg().get(existing).isPresent() && !reg().canManage(actorId(s), Authority.isAdmin(s), existing)) {
            reg().log(actorLabel(s), "denied", "rebind workstation " + bh2.getBlockPos().toShortString() + " from " + existing, now());
            fail(c, "This workstation belongs to " + existing + "; only its administrator (or a server admin) can rebind it.");
        }
        if (!reg().canManage(actorId(s), Authority.isAdmin(s), op)) fail(c, "Only an administrator of " + op + " (or a server admin) can bind a workstation to it.");
        ws2.bind(op, reg().get(op).map(Operator::uid).orElse(null));
        reg().log(actorLabel(s), "workstation", "bound " + bh2.getBlockPos().toShortString() + " to " + op, now());
        return say(c, "This workstation now belongs to " + op + ": only its staff can use it, and it shows only " + op + ".");
    }

    /** Binds (or unbinds) the departure board the caller is looking at to a station: its operator's administrator, or a server admin. */
    private static int bindBoard(CommandContext<CommandSourceStack> c, boolean bind) throws CommandSyntaxException {
        var s = c.getSource();
        var player = s.getPlayerOrException();
        var hit = player.pick(6.0, 0f, false);
        if (!(hit instanceof net.minecraft.world.phys.BlockHitResult bh) || !(player.level().getBlockEntity(bh.getBlockPos()) instanceof io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity board))
            fail(c, "Look at a Station Departure Board (within 6 blocks).");
        var board2 = (io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity) player.level().getBlockEntity(((net.minecraft.world.phys.BlockHitResult) hit).getBlockPos());
        if (board2.bound()) {
            var current = new AssetRef(AssetRef.Kind.STATION, dim(c), board2.stationId());
            var curOwner = reg().ownerOf(current);
            boolean mayChange = Authority.isAdmin(s) || curOwner.map(o -> reg().canManage(actorId(s), false, o.id())).orElse(false);
            if (!mayChange) {
                reg().log(actorLabel(s), "denied", (bind ? "rebind" : "unbind") + " board " + board2.getBlockPos().toShortString(), now());
                fail(c, "This board shows " + board2.stationName() + (curOwner.isPresent() ? ", which belongs to " + curOwner.get().id() : "") + "; only that operator's administrator (or a server admin) can " + (bind ? "rebind" : "unbind") + " it.");
            }
        }
        if (!bind) {
            board2.unbind();
            reg().log(actorLabel(s), "board", "unbound " + board2.getBlockPos().toShortString(), now());
            return say(c, "Board unbound.");
        }
        var station = oneStation(c, StringArgumentType.getString(c, "station"));
        var owner = reg().ownerOf(station.ref());
        boolean allowed = Authority.isAdmin(s) || owner.map(o -> reg().canManage(actorId(s), false, o.id())).orElse(false);
        if (!allowed) fail(c, "Only an administrator of " + owner.map(Operator::id).orElse("the server") + " (or a server admin) can put a board on " + station.name() + ".");
        board2.bind(station.ref().mtrId(), station.name());
        reg().log(actorLabel(s), "board", "bound " + board2.getBlockPos().toShortString() + " to " + station.name(), now());
        return say(c, "This board now shows " + station.name() + "'s predicted services.");
    }

    private static int interchangeEdit(CommandContext<CommandSourceStack> c, boolean add) throws CommandSyntaxException {
        var s = c.getSource();
        var a = oneStation(c, StringArgumentType.getString(c, "a")).ref();
        var b = oneStation(c, StringArgumentType.getString(c, "b")).ref();
        var result = add ? reg().addInterchange(actorLabel(s), actorId(s), Authority.isAdmin(s), a, b, IntegerArgumentType.getInteger(c, "seconds"), now())
                : reg().removeInterchange(actorLabel(s), actorId(s), Authority.isAdmin(s), a, b, now());
        switch (result) {
            case OK -> { return say(c, (add ? "Interchange added: " : "Interchange removed: ") + stationName(a) + " <-> " + stationName(b) + "."); }
            case DENIED -> fail(c, "Only an administrator of an operator that owns one of those stations (or a server admin) can change that interchange.");
            case DUPLICATE -> fail(c, "Those stations are already linked; remove the link first to change the walking time.");
            case BAD_WALK_TIME -> fail(c, "Walking time must be " + OperatorRegistry.MIN_WALK_SECONDS + " to " + OperatorRegistry.MAX_WALK_SECONDS + " seconds.");
            case UNKNOWN -> fail(c, "No such interchange.");
            default -> fail(c, "Interchanges join two stations in the same dimension.");
        }
        return 0;
    }

    /** Removes a link by its durable id, which works even when MTR no longer has one of its stations. */
    private static int interchangeDelete(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var s = c.getSource();
        String id = StringArgumentType.getString(c, "id");
        switch (reg().removeInterchangeById(actorLabel(s), actorId(s), Authority.isAdmin(s), id, now())) {
            case OK -> { return say(c, "Interchange " + id + " removed."); }
            case DENIED -> fail(c, "Only an administrator of an operator that owns one of its stations (or a server admin) can remove " + id + ".");
            default -> fail(c, "No interchange " + id + ".");
        }
        return 0;
    }

    private static int interchangeList(CommandContext<CommandSourceStack> c) {
        int n = 0;
        for (var i : reg().interchanges()) { say(c, i.id() + " [" + i.a().dimension() + "]: " + stationName(i.a()) + " <-> " + stationName(i.b()) + ", " + i.walkSeconds() + " s"); n++; }
        if (n == 0) say(c, "No interchanges defined.");
        return n;
    }

    /** For trains arriving at a station, the onward services reachable at linked stations after the walking time. */
    private static int connections(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var station = oneStation(c, StringArgumentType.getString(c, "station"));
        var links = reg().interchangesOf(station.ref());
        if (links.isEmpty()) { say(c, station.name() + " has no interchanges. Define one with /railwaylink interchange add."); return 0; }
        var wanted = new java.util.LinkedHashSet<Long>();
        wanted.add(station.ref().mtrId());
        for (var link : links) wanted.add(link.other(station.ref()).mtrId());
        var board = MtrNetwork.arrivalsFor(station.ref().dimension(), wanted, 12); // one pass: every time shares one basis
        var arrivals = board.getOrDefault(station.ref().mtrId(), List.of());
        int n = 0;
        for (var link : links) {
            var other = link.other(station.ref());
            String otherName = other.equals(station.ref()) ? station.name() + " (platform change)" : stationName(other);
            var plan = io.github.alexpitcher.railwaylink.core.interchange.Connections.plan(arrivals, otherName, link.walkSeconds(), board.getOrDefault(other.mtrId(), List.of()));
            for (var k : plan) {
                say(c, k.from().routeName() + " (arrives in " + k.from().arrivalSeconds() + " s) -> walk " + k.walkSeconds() + " s to " + otherName + " -> " + k.change().routeName() + " to " + k.change().destination() + " in " + k.change().secondsAway() + " s (wait " + k.waitSeconds() + " s)");
                n++;
            }
        }
        if (n == 0) say(c, "No catchable connections right now.");
        return n;
    }

    private static int scheduleDepot(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var s = c.getSource();
        io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp op;
        try { op = io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp.valueOf(StringArgumentType.getString(c, "op").toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException e) { fail(c, "Operation must be generate, clear or deploy."); return 0; }
        var depot = oneDepot(c, StringArgumentType.getString(c, "depot"));
        if (!reg().canControl(actorId(s), Authority.isAdmin(s), depot.ref())) {
            reg().log(actorLabel(s), "denied", "schedule " + op.name().toLowerCase() + " " + depot.ref(), now());
            fail(c, "You may not control " + depot.name() + ": it belongs to " + ownerLabel(depot.ref()) + ".");
        }
        int minutes = IntegerArgumentType.getInteger(c, "minutes");
        String id = reg().schedule(actorLabel(s), s.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp ? sp.getUUID() : null, depot.ref(), op, now() + minutes * 60_000L, now());
        return say(c, "Scheduled " + id + ": " + op.name().toLowerCase(Locale.ROOT) + " " + depot.name() + " in " + minutes + " minute(s). Cancel with /railwaylink schedule cancel " + id + ".");
    }

    private static int scheduleList(CommandContext<CommandSourceStack> c) {
        var s = c.getSource();
        int n = 0;
        for (var so : reg().scheduledHistory()) {
            if (!Authority.isAdmin(s) && !reg().canControl(actorId(s), false, so.depot())) continue;
            long mins = Math.max(0, (so.runAtMillis() - now()) / 60_000L);
            say(c, so.id() + ": " + so.op().name().toLowerCase(Locale.ROOT) + " " + assetName(so.depot()) + " " + (so.pending() ? "in " + mins + " min (" + ownerLabel(so.depot()) + ")" : so.status().name().toLowerCase(Locale.ROOT) + (so.result() == null ? "" : ": " + so.result())));
            n++;
        }
        if (n == 0) say(c, "Nothing scheduled.");
        return n;
    }

    private static int scheduleCancel(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var s = c.getSource();
        String id = StringArgumentType.getString(c, "id");
        if (!reg().cancelScheduled(actorLabel(s), actorId(s), Authority.isAdmin(s), id, now())) fail(c, "No scheduled operation " + id + " that you may cancel.");
        return say(c, "Cancelled " + id + ".");
    }

    private static int withdraw(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var s = c.getSource();
        var depot = oneDepot(c, StringArgumentType.getString(c, "depot"));
        int siding = IntegerArgumentType.getInteger(c, "siding"), index = IntegerArgumentType.getInteger(c, "index");
        var r = io.github.alexpitcher.railwaylink.core.control.OperationControls.withdraw(reg(), actorLabel(s), actorId(s), Authority.isAdmin(s), depot.ref(), siding, index, now());
        if (r != io.github.alexpitcher.railwaylink.core.control.OperationControls.Result.ACCEPTED)
            fail(c, "You may not withdraw trains of " + depot.name() + ": it belongs to " + ownerLabel(depot.ref()) + ".");
        boolean running = MtrNetwork.trains(dim(c), depot.ref().mtrId()).stream().anyMatch(t -> t.sidingOrdinal() == siding && t.departureIndex() == index && t.onRoute());
        if (!running) fail(c, "No running train at siding " + siding + " #" + index + " of " + depot.name() + " (see /railwaylink trains).");
        MtrNetwork.withdrawVehicle(dim(c), depot.ref().mtrId(), siding, index, actorLabel(s), n -> {});
        return say(c, "Withdrawing siding " + siding + " #" + index + " of " + depot.name() + " from service. Passengers aboard are not carried.");
    }

    private static int depotOp(CommandContext<CommandSourceStack> c, io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp op) throws CommandSyntaxException {
        var s = c.getSource();
        var depot = oneDepot(c, StringArgumentType.getString(c, "depot"));
        var r = io.github.alexpitcher.railwaylink.core.control.OperationControls.depot(reg(), actorLabel(s), actorId(s), Authority.isAdmin(s), depot.ref(), op, now());
        if (r != io.github.alexpitcher.railwaylink.core.control.OperationControls.Result.ACCEPTED)
            fail(c, "You may not " + op.name().toLowerCase(Locale.ROOT) + " " + depot.name() + ": it belongs to " + ownerLabel(depot.ref()) + ".");
        Events.publish(ServiceEvent.of(switch (op) { case GENERATE -> ServiceEvent.Type.DEPOT_GENERATED; case CLEAR -> ServiceEvent.Type.DEPOT_CLEARED; case DEPLOY -> ServiceEvent.Type.DEPOT_DEPLOYED; },
                ServiceEvent.Status.REQUESTED, dim(c), "depot:" + depot.hexId(), -1, -1, Events.ownerOf(depot.ref()), actorLabel(s), "requested"));
        MtrNetwork.depotOperation(dim(c), depot.ref().mtrId(), op);
        return say(c, switch (op) {
            case GENERATE -> "Regenerating " + depot.name() + " in MTR. It finishes in the background; see its status with /railwaylink depots.";
            case CLEAR -> "Clearing every vehicle of " + depot.name() + ". Passengers aboard are not carried; MTR removes the trains at once.";
            case DEPLOY -> "Instantly deploying " + depot.name() + ": MTR places vehicles on route as if the timetable had been running.";
        });
    }

    private static int dwell(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var s = c.getSource();
        var station = oneStation(c, StringArgumentType.getString(c, "station"));
        int seconds = IntegerArgumentType.getInteger(c, "seconds");
        var r = io.github.alexpitcher.railwaylink.core.control.OperationControls.dwell(reg(), actorLabel(s), actorId(s), Authority.isAdmin(s), station.ref(), seconds, now());
        if (r != io.github.alexpitcher.railwaylink.core.control.OperationControls.Result.ACCEPTED)
            fail(c, "You may not change " + station.name() + ": it belongs to " + ownerLabel(station.ref()) + ".");
        var out = c.getSource();
        MtrNetwork.setStationDwell(dim(c), station.ref().mtrId(), seconds * 1000L, n -> out.sendSuccess(() -> Component.literal("Dwell time at " + station.name() + " is now " + seconds + " s on " + n + " platform(s)."), false));
        return say(c, "Setting dwell time at " + station.name() + " to " + seconds + " s.");
    }


    private static int events(CommandContext<CommandSourceStack> c) {
        int count; try { count = IntegerArgumentType.getInteger(c, "count"); } catch (IllegalArgumentException ex) { count = 10; }
        var s = c.getSource();
        var seeing = io.github.alexpitcher.railwaylink.core.operator.Visibility.operatorsOf(reg(), actorId(s), Authority.isAdmin(s), null);
        String only = seeing == null ? null : dim(c);
        var list = Events.log().recent(count, e -> io.github.alexpitcher.railwaylink.core.operator.Visibility.event(reg(), e, seeing, only));
        if (list.isEmpty()) return say(c, "No service events yet.");
        for (var e : list) say(c, "#" + e.sequence() + " " + e.status().name().toLowerCase(Locale.ROOT) + " " + e.type().name().toLowerCase(Locale.ROOT).replace('_', ' ')
                + " " + e.subject() + (e.departureIndex() >= 0 ? " #" + e.departureIndex() : "") + (e.operator() == null ? "" : " [" + e.operator() + "]") + " - " + e.detail());
        return list.size();
    }
    private static int audit(CommandContext<CommandSourceStack> c) {
        var all = reg().audit();
        for (var e : all.subList(Math.max(0, all.size() - 15), all.size())) {
            say(c, java.time.Instant.ofEpochMilli(e.timeMillis()) + " " + e.actor() + " " + e.action() + " " + e.detail());
        }
        return all.size();
    }

    // ---- inventory and controls ----------------------------------------------------------------------------------

    private static int depots(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        if (!MtrNetwork.isAvailable(dim(c))) fail(c, "MTR has no data for this dimension yet.");
        var all = MtrNetwork.depots(dim(c));
        for (var d : all) say(c, d.name() + " #" + d.hexId() + " - " + d.sidings().size() + " siding(s), operator: " + ownerLabel(d.ref()));
        if (all.isEmpty()) say(c, "No depots in this dimension.");
        return all.size();
    }

    private static int routes(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        if (!MtrNetwork.isAvailable(dim(c))) fail(c, "MTR has no data for this dimension yet.");
        var all = MtrNetwork.routes(dim(c));
        for (var r : all) say(c, r.name() + " #" + r.hexId() + " - operator: " + ownerLabel(r.ref()));
        if (all.isEmpty()) say(c, "No routes in this dimension.");
        return all.size();
    }

    private static int services(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var depot = oneDepot(c, StringArgumentType.getString(c, "depot"));
        var ups = MtrNetwork.upcoming(dim(c), depot.ref().mtrId(), 12);
        say(c, depot.name() + " (operator: " + ownerLabel(depot.ref()) + ") - next departures:");
        for (var u : ups) {
            var key = new CancellationBook.Key(dim(c), u.sidingId(), u.index());
            var st = Cancellations.book().stateOf(key);
            var hs = Holds.book().stateOf(key);
            String tag = st != null ? "  [CANCELLED, " + st.name().toLowerCase(Locale.ROOT).replace('_', ' ') + "]"
                    : hs != null ? "  [HOLD, " + hs.name().toLowerCase(Locale.ROOT) + "]" : "";
            say(c, "  siding " + u.sidingOrdinal() + " #" + u.index() + " in " + (u.inMillis() / 1000) + "s" + tag);
        }
        if (ups.isEmpty()) say(c, "  none scheduled (has the depot generated its timetable?)");
        var listed = ups.stream().map(u -> u.sidingId() + ":" + u.index()).collect(java.util.stream.Collectors.toSet());
        for (var a : io.github.alexpitcher.railwaylink.mtr.ActiveControls.of(dim(c), depot.ref().mtrId())) {
            if (listed.contains(a.sidingId() + ":" + a.index())) continue;
            say(c, "  in force: " + a.kind() + " (" + a.state() + ") siding " + a.sidingOrdinal() + " #" + a.index() + (a.inMillis() < 0 ? " - no longer in the timetable" : " in " + a.inMillis() / 1000 + "s"));
        }
        return ups.size();
    }

    private static int control(CommandContext<CommandSourceStack> c, Action act) throws CommandSyntaxException {
        var s = c.getSource();
        var depot = oneDepot(c, StringArgumentType.getString(c, "depot"));
        int ordinal = IntegerArgumentType.getInteger(c, "siding");
        int index = IntegerArgumentType.getInteger(c, "index");
        var siding = depot.sidings().stream().filter(x -> x.ordinal() == ordinal).findFirst().orElse(null);
        // Authorisation first, so a stranger learns nothing about the depot's sidings or departures.
        boolean admin = Authority.isAdmin(s);
        var who = new ServiceActions.Actor(actorId(s), actorLabel(s), admin);
        var via = ServiceActions.authority(act, who, depot.ref(), dim(c));
        if (via == null && !reg().canControl(actorId(s), admin, depot.ref())) {
            ServiceActions.apply(act, who, depot.ref(), dim(c), -1, -1, null); // records the refusal
            fail(c, "You may not control " + depot.name() + ": it belongs to " + ownerLabel(depot.ref()) + ".");
        }
        if (siding == null) fail(c, depot.name() + " has no siding " + ordinal + " (1-" + depot.sidings().size() + ").");
        if (index >= siding.departures().length) fail(c, "Siding " + ordinal + " has departures #0-#" + (siding.departures().length - 1) + ".");
        var res = ServiceActions.apply(act, who, depot.ref(), dim(c), siding.id(), index, via);
        String where = depot.name() + " siding " + ordinal + " #" + index;
        return switch (res) {
            case PENDING -> say(c, "Cancelled " + where + ". It will not run the next time it is due (pending until then).");
            case ALREADY_PENDING -> say(c, where + " is already cancelled.");
            case REINSTATED -> say(c, "Reinstated " + where + ".");
            case NOT_CANCELLED -> say(c, where + " was not cancelled.");
            case TOO_LATE_IN_PROGRESS -> fail(c, where + " is being applied right now; try again in a moment.");
            case DENIED -> fail(c, "Not permitted.");
            case HOLD_PENDING -> say(c, "Holding " + where + ". It waits when it falls due, and leaves late once you release it.");
            case ALREADY_HELD -> say(c, where + " is already held.");
            case RELEASING -> say(c, "Released " + where + ". Its vehicle leaves late, at the next scheduler tick.");
            case HOLD_WITHDRAWN -> say(c, "Hold on " + where + " withdrawn before it fell due; nothing was delayed.");
            case ALREADY_RELEASING -> say(c, where + " is already released.");
            case NOT_HELD -> say(c, where + " was not held.");
            case IS_CANCELLED -> fail(c, where + " is cancelled; reinstate it first if you want to hold it instead.");
            case CANCELLED_WHILE_HELD -> say(c, "Cancelled " + where + " while it was held: the vehicle stays parked and the hold is dropped.");
        };
    }
}
