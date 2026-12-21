package io.github.alexpitcher.railwaylink.bind;

import io.github.alexpitcher.railwaylink.Authority;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity;
import io.github.alexpitcher.railwaylink.block.WorkstationBlockEntity;
import io.github.alexpitcher.railwaylink.core.bind.StationPick;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Operator;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * The one place that binds a workstation to an operator or a station board to a station. Used by the in-world setup screen and by the
 * slash commands, so both follow the same rules: the server checks the player is at the block, that the player may change what is
 * there now (rebind protection), and that they may bind to the target; every change is audited. Commands keep their own look-at lookup.
 */
public final class BindService {
    /** How far a board's station may be from the block, and how close a player must stand to bind. */
    public static final int STATION_REACH = 32;
    public static final double PLAYER_REACH_SQ = 64;

    public record Outcome(boolean ok, String message) {
        public static Outcome done(String message) { return new Outcome(true, message); }
        public static Outcome refused(String message) { return new Outcome(false, message); }
    }

    private BindService() {}

    private static OperatorRegistry reg() { return ServerState.operators(); }

    /** Operators the player belongs to, for the first-bind list of a workstation, sorted by id. */
    public static List<Operator> operatorChoices(ServerPlayer p) {
        return reg().operatorsOf(p.getUUID()).stream().sorted(java.util.Comparator.comparing(Operator::id)).toList();
    }

    /** The station a board at this position would show, or empty when none is within reach. */
    public static Optional<MtrNetwork.StationInfo> stationFor(ServerPlayer p, BlockPos pos) {
        String dim = dimension(p);
        var area = StationPick.nearest(MtrNetwork.stationAreas(dim), pos.getX(), pos.getZ(), STATION_REACH);
        if (area.isEmpty()) return Optional.empty();
        return MtrNetwork.stations(dim).stream().filter(s -> s.ref().mtrId() == area.get().id()).findFirst();
    }

    public static boolean inReach(ServerPlayer p, BlockPos pos) {
        return p.level().isLoaded(pos) && p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= PLAYER_REACH_SQ;
    }

    /** Binds (operator id) or, with null, unbinds the workstation. */
    public static Outcome bindWorkstation(ServerPlayer p, WorkstationBlockEntity ws, String operator) {
        if (!inReach(p, ws.getBlockPos())) return Outcome.refused("Stand next to the workstation to set it up.");
        UUID actor = p.getUUID();
        boolean admin = Authority.isAdmin(p);
        String label = p.getGameProfile().getName();
        String where = ws.getBlockPos().toShortString();
        long now = System.currentTimeMillis();
        String current = ws.operator();
        if (operator == null) {
            if (current != null && !reg().canManage(actor, admin, current)) return Outcome.refused("Only an administrator of " + current + " (or a server admin) can unbind it.");
            ws.bind(null);
            reg().log(label, "workstation", "unbound " + where, now);
            return Outcome.done("Workstation unbound.");
        }
        if (reg().get(operator).isEmpty()) return Outcome.refused("Unknown operator " + operator + ".");
        if (current != null && !current.equals(operator) && reg().get(current).isPresent() && !reg().canManage(actor, admin, current)) {
            reg().log(label, "denied", "rebind workstation " + where + " from " + current, now);
            return Outcome.refused("This workstation belongs to " + current + "; only its administrator (or a server admin) can rebind it.");
        }
        if (!reg().canManage(actor, admin, operator)) return Outcome.refused("Only an administrator of " + operator + " (or a server admin) can bind a workstation to it.");
        ws.bind(operator, reg().get(operator).map(Operator::uid).orElse(null));
        reg().log(label, "workstation", "bound " + where + " to " + operator, now);
        return Outcome.done("This workstation now belongs to " + operator + ": only its staff can use it, and it shows only " + operator + ".");
    }

    /**
     * Binds the board to {@code chosen}, or, when null, to the station it stands in. With {@code bind} false it unbinds the board. Needs
     * administration of the station's operator (or a server admin).
     */
    public static Outcome bindBoard(ServerPlayer p, StationBoardBlockEntity board, boolean bind, MtrNetwork.StationInfo chosen) {
        if (!inReach(p, board.getBlockPos())) return Outcome.refused("Stand next to the board to set it up.");
        UUID actor = p.getUUID();
        boolean admin = Authority.isAdmin(p);
        String label = p.getGameProfile().getName();
        String where = board.getBlockPos().toShortString();
        long now = System.currentTimeMillis();
        if (board.bound()) {
            var current = new AssetRef(AssetRef.Kind.STATION, dimension(p), board.stationId());
            var curOwner = reg().ownerOf(current);
            boolean mayChange = admin || curOwner.map(o -> reg().canManage(actor, false, o.id())).orElse(false);
            if (!mayChange) {
                reg().log(label, "denied", (bind ? "rebind" : "unbind") + " board " + where, now);
                return Outcome.refused("This board shows " + board.stationName() + (curOwner.isPresent() ? ", which belongs to " + curOwner.get().id() : "") + "; only that operator's administrator (or a server admin) can " + (bind ? "rebind" : "unbind") + " it.");
            }
        }
        if (!bind) {
            board.unbind();
            reg().log(label, "board", "unbound " + where, now);
            return Outcome.done("Board unbound.");
        }
        MtrNetwork.StationInfo station = chosen != null ? chosen : stationFor(p, board.getBlockPos()).orElse(null);
        if (station == null) return Outcome.refused("No station within " + STATION_REACH + " blocks of this board.");
        var owner = reg().ownerOf(station.ref());
        boolean allowed = admin || owner.map(o -> reg().canManage(actor, false, o.id())).orElse(false);
        if (!allowed) return Outcome.refused("Only an administrator of " + owner.map(Operator::id).orElse("the server") + " (or a server admin) can put a board on " + station.name() + ".");
        board.bind(station.ref().mtrId(), station.name());
        reg().log(label, "board", "bound " + where + " to " + station.name(), now);
        return Outcome.done("Board bound to " + station.name() + ".");
    }

    /** The operator that owns the station a board would show, or "unassigned" / "the server" wording for the setup screen. */
    public static String ownerLabel(ServerPlayer p, BlockPos pos) {
        return stationFor(p, pos).flatMap(s -> reg().ownerOf(s.ref())).map(Operator::id).orElse("unassigned");
    }

    static String dimension(ServerPlayer p) {
        return MtrNetwork.dimensionId(p.level().dimension().location().toString());
    }
}
