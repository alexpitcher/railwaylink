package io.github.alexpitcher.railwaylink.core.operator;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Operators, their members and the MTR assets they own. Pure Java, thread-safe, no Minecraft or MTR types, so it can be
 * unit tested and later lifted into a shared library. An asset belongs to at most one operator.
 *
 * <p>Server operators ("admins" in the vanilla sense) are not modelled here: callers pass {@code serverAdmin=true}
 * to bypass membership. Ownership is enforced only for RailwayLink's own controls, not for MTR's native editing.
 */
public final class OperatorRegistry {
    public static final int AUDIT_LIMIT = 500;
    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,32}");

    public enum Result { OK, UNKNOWN_OPERATOR, UNKNOWN_MEMBER, ALREADY_EXISTS, INVALID_ID, ASSET_OWNED_BY_OTHER, NOT_ASSIGNED, LAST_ADMIN }

    private final Map<String, Operator> operators = new TreeMap<>();
    private final List<AuditEntry> audit = new ArrayList<>();
    private final List<Agreement> agreements = new ArrayList<>();
    private int agreementCounter;
    private boolean dirty;

    public synchronized Result create(String actor, String id, String name, long now) {
        if (id == null || !ID.matcher(id).matches() || name == null || name.isBlank()) return Result.INVALID_ID;
        if (operators.containsKey(id)) return Result.ALREADY_EXISTS;
        operators.put(id, new Operator(id, name));
        record(now, actor, "create", id + " (" + name + ")");
        return Result.OK;
    }

    /** Rename an operator and/or set its map colour (-1 leaves it). The id never changes. */
    public synchronized Result edit(String actor, String id, String name, int colour, long now) {
        Operator op = operators.get(id);
        if (op == null) return Result.UNKNOWN_OPERATOR;
        if (name == null || name.isBlank()) return Result.INVALID_ID;
        op.name = name.trim();
        if (colour >= 0) op.colour = colour & 0xFFFFFF;
        record(now, actor, "edit", id + " (" + op.name + ")");
        return Result.OK;
    }

    public synchronized Result setCountry(String actor, String id, String country, long now) {
        Operator op = operators.get(id);
        if (op == null) return Result.UNKNOWN_OPERATOR;
        op.country = country == null ? "" : country;
        record(now, actor, "country", id + " -> " + (op.country.isEmpty() ? "none" : op.country));
        return Result.OK;
    }

    public synchronized Result delete(String actor, String id, long now) {
        if (operators.remove(id) == null) return Result.UNKNOWN_OPERATOR;
        // Nothing that named the operator may outlive it: a new operator reusing the id must not inherit its agreements or queued work.
        int ag = 0, sc = 0;
        for (Agreement a : List.copyOf(agreements)) if (a.grantor().equals(id) || a.grantee().equals(id)) { agreements.remove(a); ag++; }
        for (ScheduledOp s : List.copyOf(scheduled)) if (id.equals(s.operator())) { scheduled.remove(s); sc++; }
        for (AccessRequest q : List.copyOf(requests)) if (q.requester().equals(id) || q.owner().equals(id)) { requests.remove(q); sc++; }
        if (ag + sc > 0) record(now, actor, "cleanup", id + ": removed " + ag + " agreement(s) and " + sc + " scheduled operation(s)");
        record(now, actor, "delete", id);
        return Result.OK;
    }

    public synchronized Result setMember(String actor, String id, UUID player, Role role, long now) {
        Operator op = operators.get(id);
        if (op == null) return Result.UNKNOWN_OPERATOR;
        if (op.members.get(player) == Role.ADMIN && role != Role.ADMIN && adminCount(op) == 1) return Result.LAST_ADMIN;
        op.members.put(player, role);
        record(now, actor, "member", id + " " + player + " " + role);
        return Result.OK;
    }

    public synchronized Result removeMember(String actor, String id, UUID player, long now) {
        Operator op = operators.get(id);
        if (op == null) return Result.UNKNOWN_OPERATOR;
        Role r = op.members.get(player);
        if (r == null) return Result.UNKNOWN_MEMBER;
        if (r == Role.ADMIN && adminCount(op) == 1) return Result.LAST_ADMIN;
        op.members.remove(player);
        record(now, actor, "unmember", id + " " + player);
        return Result.OK;
    }

    public synchronized Result assign(String actor, String id, AssetRef asset, long now) {
        Operator op = operators.get(id);
        if (op == null) return Result.UNKNOWN_OPERATOR;
        Optional<Operator> owner = ownerOf(asset);
        if (owner.isPresent() && owner.get() != op) return Result.ASSET_OWNED_BY_OTHER;
        op.assets.add(asset);
        record(now, actor, "assign", id + " " + asset);
        return Result.OK;
    }

    /** An agreement that ended because the station it names stopped belonging to its owner (not because anyone revoked it or it ran out). */
    public record EndedGrant(Agreement agreement, String reason) {}

    private final List<EndedGrant> ended = new ArrayList<>();

    /** The agreements ended by a change of station ownership since the last call, once, so staff of both companies can be told. */
    public synchronized List<EndedGrant> drainEnded() { var out = List.copyOf(ended); ended.clear(); return out; }

    /**
     * A station that stops belonging to its owner (unassigned, deleted in MTR) takes every permission given about it with it: a platform or hold
     * agreement naming it is revoked (kept in the list as history, and in the audit trail) and a pending request for it is cancelled. Whoever
     * owns the station next, including the same company again, needs a fresh agreement. Agreements about other stations are untouched.
     */
    private void retireStationAccess(String actor, AssetRef asset, String reason, long now) {
        if (asset.kind() != AssetRef.Kind.STATION) return;
        for (int i = 0; i < agreements.size(); i++) {
            Agreement a = agreements.get(i);
            if (a.revoked() || !a.station().equals(asset)) continue;
            agreements.set(i, a.withRevoked());
            ended.add(new EndedGrant(a, reason));
            record(now, actor, "revoke", a.id() + " (" + reason + ")");
        }
        for (AccessRequest q : List.copyOf(requests)) {
            if (!q.target().equals(asset)) continue;
            requests.remove(q);
            record(now, actor, "cancel-request", q.id() + " (" + reason + ")");
        }
    }

    /** An asset MTR no longer has stops being owned, so a later asset that reuses its id (rails are keyed by their end points) starts unowned. */
    public synchronized boolean forget(String actor, AssetRef asset, long now) {
        boolean any = false;
        for (Operator o : operators.values()) if (o.assets.remove(asset)) { any = true; record(now, actor, "forget", o.id() + " " + asset + " no longer exists"); retireStationAccess(actor, asset, "the station no longer exists", now); }
        return any;
    }

    /** Every owned asset in a dimension, with its owner. */
    public synchronized List<AssetRef> ownedIn(String dimension) {
        List<AssetRef> out = new ArrayList<>();
        for (Operator o : operators.values()) for (AssetRef a : o.assets) if (a.dimension().equals(dimension)) out.add(a);
        return out;
    }

    public synchronized Result unassign(String actor, String id, AssetRef asset, long now) {
        Operator op = operators.get(id);
        if (op == null) return Result.UNKNOWN_OPERATOR;
        if (!op.assets.remove(asset)) return Result.NOT_ASSIGNED;
        record(now, actor, "unassign", id + " " + asset);
        retireStationAccess(actor, asset, "the station is no longer " + id + "'s", now);
        return Result.OK;
    }

    public synchronized Optional<Operator> get(String id) { return Optional.ofNullable(operators.get(id)); }

    public synchronized List<Operator> all() { return List.copyOf(operators.values()); }

    public synchronized Optional<Operator> ownerOf(AssetRef asset) {
        return operators.values().stream().filter(o -> o.assets.contains(asset)).findFirst();
    }

    /** May this player control services on this asset? Unowned assets are controllable only by server admins. */
    public synchronized boolean canControl(UUID player, boolean serverAdmin, AssetRef asset) {
        if (serverAdmin) return true;
        return ownerOf(asset).map(o -> o.members.containsKey(player)).orElse(false);
    }

    /** May this player manage the operator's members and assets? */
    public synchronized boolean canManage(UUID player, boolean serverAdmin, String id) {
        if (serverAdmin) return true;
        Operator op = operators.get(id);
        return op != null && op.members.get(player) != null && op.members.get(player).canManage();
    }


    // ---- agreements between operators (Phase 3: station authority) ----

    public enum GrantResult { OK, UNKNOWN_OPERATOR, SAME_OPERATOR, NOT_A_STATION, STATION_NOT_OWNED_BY_GRANTEE, STATION_NOT_OWNED_BY_GRANTOR, UNKNOWN_AGREEMENT, ALREADY_REVOKED }

    public record Granted(GrantResult result, String id) {}

    /** The grantee must own the station: a station operator decides who may use it, nobody grants themselves rights over another's. */
    public synchronized Granted grantHold(String actor, String grantor, String grantee, AssetRef station, long expiresMillis, long now) {
        if (!operators.containsKey(grantor) || !operators.containsKey(grantee)) return new Granted(GrantResult.UNKNOWN_OPERATOR, null);
        if (grantor.equals(grantee)) return new Granted(GrantResult.SAME_OPERATOR, null);
        if (station.kind() != AssetRef.Kind.STATION) return new Granted(GrantResult.NOT_A_STATION, null);
        if (ownerOf(station).map(o -> !o.id().equals(grantee)).orElse(true)) return new Granted(GrantResult.STATION_NOT_OWNED_BY_GRANTEE, null);
        String id = "ag" + (++agreementCounter);
        agreements.add(new Agreement(id, Agreement.Kind.HOLD, grantor, grantee, station, expiresMillis, false, now));
        record(now, actor, "agree", id + " " + grantor + " lets " + grantee + " hold services at " + station
                + (expiresMillis == 0 ? "" : " until " + expiresMillis));
        return new Granted(GrantResult.OK, id);
    }

    /** The station's operator lets the grantee's routes stop at the station's platforms. The grantor must own the station. */
    public synchronized Granted grantPlatformAccess(String actor, String stationOperator, String trainOperator, AssetRef station, long expiresMillis, long now) {
        if (!operators.containsKey(stationOperator) || !operators.containsKey(trainOperator)) return new Granted(GrantResult.UNKNOWN_OPERATOR, null);
        if (stationOperator.equals(trainOperator)) return new Granted(GrantResult.SAME_OPERATOR, null);
        if (station.kind() != AssetRef.Kind.STATION) return new Granted(GrantResult.NOT_A_STATION, null);
        if (ownerOf(station).map(o -> !o.id().equals(stationOperator)).orElse(true)) return new Granted(GrantResult.STATION_NOT_OWNED_BY_GRANTOR, null);
        String id = "ag" + (++agreementCounter);
        agreements.add(new Agreement(id, Agreement.Kind.PLATFORM_ACCESS, stationOperator, trainOperator, station, expiresMillis, false, now));
        record(now, actor, "agree", id + " " + stationOperator + " lets " + trainOperator + " use platforms at " + station + (expiresMillis == 0 ? "" : " until " + expiresMillis));
        return new Granted(GrantResult.OK, id);
    }

    /** A track owner lets another operator's services run over all of its track in a dimension. */
    public synchronized Granted grantTrackAccess(String actor, String trackOperator, String trainOperator, String dimension, long expiresMillis, long now) {
        if (!operators.containsKey(trackOperator) || !operators.containsKey(trainOperator)) return new Granted(GrantResult.UNKNOWN_OPERATOR, null);
        if (trackOperator.equals(trainOperator)) return new Granted(GrantResult.SAME_OPERATOR, null);
        String id = "ag" + (++agreementCounter);
        agreements.add(new Agreement(id, Agreement.Kind.TRACK_ACCESS, trackOperator, trainOperator, new AssetRef(AssetRef.Kind.RAIL, dimension, 0), expiresMillis, false, now));
        record(now, actor, "agree", id + " " + trackOperator + " lets " + trainOperator + " run over its track in " + dimension + (expiresMillis == 0 ? "" : " until " + expiresMillis));
        return new Granted(GrantResult.OK, id);
    }

    /** May this operator's services run over track owned by {@code trackOwner}? Its own, or under an active track-access agreement. */
    public synchronized boolean mayRunOverTrackOf(String operatorId, String trackOwner, String dimension, long now) {
        if (trackOwner == null || trackOwner.equals(operatorId)) return true;
        for (Agreement a : agreements) {
            if (a.kind() == Agreement.Kind.TRACK_ACCESS && a.activeAt(now) && a.grantee().equals(operatorId) && a.grantor().equals(trackOwner) && a.station().dimension().equals(dimension)) return true;
        }
        return false;
    }

    /** Is any rail owned by any operator? Lets hot paths skip all track checks on servers that do not use track ownership. */
    public synchronized boolean anyTrackOwned() {
        for (Operator o : operators.values()) for (AssetRef a : o.assets) if (a.kind() == AssetRef.Kind.RAIL) return true;
        return false;
    }

    /** May an operator's routes stop at this station? Yes if it owns it, the station is unowned (legacy), or an active platform-access agreement says so. */
    public synchronized boolean mayUsePlatformsAt(String operatorId, AssetRef station, long now) {
        Optional<Operator> owner = ownerOf(station);
        if (owner.isEmpty() || owner.get().id().equals(operatorId)) return true;
        for (Agreement a : agreements) {
            if (a.kind() == Agreement.Kind.PLATFORM_ACCESS && a.activeAt(now) && a.grantee().equals(operatorId) && a.grantor().equals(owner.get().id()) && a.station().equals(station)) return true;
        }
        return false;
    }

    /** The operators this player belongs to. */
    public synchronized List<Operator> operatorsOf(UUID player) {
        return operators.values().stream().filter(o -> o.members.containsKey(player)).toList();
    }

    public synchronized GrantResult revokeAgreement(String actor, String id, long now) {
        for (int i = 0; i < agreements.size(); i++) {
            Agreement a = agreements.get(i);
            if (!a.id().equals(id)) continue;
            if (a.revoked()) return GrantResult.ALREADY_REVOKED;
            agreements.set(i, a.withRevoked());
            record(now, actor, "revoke", id);
            return GrantResult.OK;
        }
        return GrantResult.UNKNOWN_AGREEMENT;
    }

    public synchronized List<Agreement> agreements() { return List.copyOf(agreements); }

    // ---- access requests: the operator asks, the owner decides ----

    public enum RequestResult { OK, UNKNOWN_OPERATOR, SAME_OPERATOR, NOT_A_STATION, NOT_OWNED_BY_OWNER, ALREADY_ACTIVE, ALREADY_PENDING, UNKNOWN_REQUEST, BAD_KIND }

    public record Requested(RequestResult result, String id) {}

    private int requestCounter;
    private final List<AccessRequest> requests = new ArrayList<>();

    /** {@code target} is the owner's station for PLATFORM_ACCESS, or ignored for TRACK_ACCESS (whole dimension). {@code hours} 0 = until revoked. */
    public synchronized Requested requestAccess(String actor, String requester, String owner, Agreement.Kind kind, AssetRef station, String dimension, int hours, long now) {
        if (!operators.containsKey(requester) || !operators.containsKey(owner)) return new Requested(RequestResult.UNKNOWN_OPERATOR, null);
        if (requester.equals(owner)) return new Requested(RequestResult.SAME_OPERATOR, null);
        AssetRef target;
        if (kind == Agreement.Kind.PLATFORM_ACCESS) {
            if (station == null || station.kind() != AssetRef.Kind.STATION) return new Requested(RequestResult.NOT_A_STATION, null);
            if (ownerOf(station).map(o -> !o.id().equals(owner)).orElse(true)) return new Requested(RequestResult.NOT_OWNED_BY_OWNER, null);
            if (mayUsePlatformsAt(requester, station, now)) return new Requested(RequestResult.ALREADY_ACTIVE, null);
            target = station;
        } else if (kind == Agreement.Kind.TRACK_ACCESS) {
            if (mayRunOverTrackOf(requester, owner, dimension, now)) return new Requested(RequestResult.ALREADY_ACTIVE, null);
            target = new AssetRef(AssetRef.Kind.RAIL, dimension, 0);
        } else return new Requested(RequestResult.BAD_KIND, null);
        for (AccessRequest r : requests) if (r.kind() == kind && r.requester().equals(requester) && r.owner().equals(owner) && r.target().equals(target)) return new Requested(RequestResult.ALREADY_PENDING, r.id());
        String id = "rq" + (++requestCounter);
        requests.add(new AccessRequest(id, kind, requester, owner, target, hours, now));
        record(now, actor, "request", id + " " + requester + " asks " + owner + " for " + kind + " " + target);
        return new Requested(RequestResult.OK, id);
    }

    /** The owner approves: the agreement is created with the requested duration unless {@code hours} overrides it (>= 0). */
    public synchronized Granted approveRequest(String actor, String id, int hoursOverride, long now) {
        AccessRequest r = findRequest(id);
        if (r == null) return new Granted(GrantResult.UNKNOWN_AGREEMENT, null);
        if (!operators.containsKey(r.requester()) || !operators.containsKey(r.owner())) { requests.remove(r); return new Granted(GrantResult.UNKNOWN_OPERATOR, null); }
        int hours = hoursOverride >= 0 ? hoursOverride : r.hours();
        long expires = hours == 0 ? 0 : now + hours * 3_600_000L;
        Granted g = r.kind() == Agreement.Kind.PLATFORM_ACCESS
                ? grantPlatformAccess(actor, r.owner(), r.requester(), r.target(), expires, now)
                : grantTrackAccess(actor, r.owner(), r.requester(), r.target().dimension(), expires, now);
        if (g.result() == GrantResult.OK) { requests.remove(r); record(now, actor, "approve", id + " -> " + g.id()); }
        return g;
    }

    /** The owner declines, or the requester withdraws. */
    public synchronized RequestResult closeRequest(String actor, String id, boolean declined, long now) {
        AccessRequest r = findRequest(id);
        if (r == null) return RequestResult.UNKNOWN_REQUEST;
        requests.remove(r);
        record(now, actor, declined ? "decline" : "withdraw", id);
        return RequestResult.OK;
    }

    public synchronized List<AccessRequest> requests() { return List.copyOf(requests); }
    public synchronized int requestCounter() { return requestCounter; }
    public synchronized void restoreRequests(List<AccessRequest> list, int counter) { requests.clear(); requests.addAll(list); requestCounter = counter; }
    private AccessRequest findRequest(String id) { for (AccessRequest r : requests) if (r.id().equals(id)) return r; return null; }

    /** May this operator's side of an agreement be exercised: the grantor must be the depot's owner, the grantee's member must be the player. */
    public synchronized boolean canManageAgreement(UUID player, boolean serverAdmin, String grantor) { return canManage(player, serverAdmin, grantor); }

    /**
     * The agreement, if any, that lets {@code player} hold or release departures of {@code depot}: the depot's owner is the
     * grantor, the player belongs to the grantee, the station is still owned by the grantee, the agreement is active, and
     * the depot's routes really serve that station ({@code servesStation}, answered from live MTR data by the caller).
     */
    public synchronized Optional<Agreement> holdAuthority(UUID player, AssetRef depot, long now, java.util.function.Predicate<AssetRef> servesStation) {
        Optional<Operator> owner = ownerOf(depot);
        if (owner.isEmpty()) return Optional.empty();
        for (Agreement a : agreements) {
            if (a.kind() != Agreement.Kind.HOLD || !a.activeAt(now) || !a.grantor().equals(owner.get().id())) continue;
            if (!a.station().dimension().equals(depot.dimension())) continue; // ids are only unique within a dimension
            Operator grantee = operators.get(a.grantee());
            if (grantee == null || !grantee.members.containsKey(player) || !grantee.assets.contains(a.station())) continue;
            if (servesStation.test(a.station())) return Optional.of(a);
        }
        return Optional.empty();
    }

    /** Used by the store when loading. */
    public synchronized void restoreAgreements(List<Agreement> list, int counter) { agreements.clear(); agreements.addAll(list); agreementCounter = counter; }

    public synchronized int agreementCounter() { return agreementCounter; }

    // ---- interchanges ----
    public static final int MIN_WALK_SECONDS = 15, MAX_WALK_SECONDS = 1800;
    private final List<Interchange> interchanges = new ArrayList<>();
    private int interchangeCounter;

    public enum InterchangeResult { OK, NOT_A_STATION, BAD_WALK_TIME, DENIED, DUPLICATE, UNKNOWN }

    /** Anyone who administers an operator owning either end, or a server admin, may define the link. */
    public synchronized InterchangeResult addInterchange(String actor, java.util.UUID player, boolean serverAdmin, AssetRef a, AssetRef b, int walkSeconds, long now) {
        if (a.kind() != AssetRef.Kind.STATION || b.kind() != AssetRef.Kind.STATION || !a.dimension().equals(b.dimension())) return InterchangeResult.NOT_A_STATION;
        if (walkSeconds < MIN_WALK_SECONDS || walkSeconds > MAX_WALK_SECONDS) return InterchangeResult.BAD_WALK_TIME;
        boolean allowed = serverAdmin || canManageAsset(player, a) || canManageAsset(player, b);
        if (!allowed) { record(now, actor, "denied", "interchange " + a + " <-> " + b); return InterchangeResult.DENIED; }
        for (Interchange i : interchanges) if (i.connects(a, b)) return InterchangeResult.DUPLICATE;
        String id = "ic" + (++interchangeCounter);
        interchanges.add(new Interchange(id, a, b, walkSeconds));
        record(now, actor, "interchange", id + " " + a + " <-> " + b + " " + walkSeconds + "s");
        return InterchangeResult.OK;
    }

    public synchronized InterchangeResult removeInterchange(String actor, java.util.UUID player, boolean serverAdmin, AssetRef a, AssetRef b, long now) {
        for (Interchange i : interchanges) {
            if (!i.connects(a, b)) continue;
            if (!serverAdmin && !canManageAsset(player, a) && !canManageAsset(player, b)) { record(now, actor, "denied", "remove interchange " + i.id()); return InterchangeResult.DENIED; }
            interchanges.remove(i);
            record(now, actor, "interchange", "removed " + i.id());
            return InterchangeResult.OK;
        }
        return InterchangeResult.UNKNOWN;
    }

    public synchronized InterchangeResult removeInterchangeById(String actor, java.util.UUID player, boolean serverAdmin, String id, long now) {
        for (Interchange i : interchanges) {
            if (!i.id().equals(id)) continue;
            if (!serverAdmin && !canManageAsset(player, i.a()) && !canManageAsset(player, i.b())) { record(now, actor, "denied", "remove interchange " + id); return InterchangeResult.DENIED; }
            interchanges.remove(i);
            record(now, actor, "interchange", "removed " + id);
            return InterchangeResult.OK;
        }
        return InterchangeResult.UNKNOWN;
    }

    /** Drops links to a station MTR has confirmed gone. Returns how many. */
    public synchronized int forgetInterchangesOf(AssetRef station, long now) {
        int n = 0;
        for (Interchange i : List.copyOf(interchanges)) if (i.touches(station)) { interchanges.remove(i); record(now, "mtr", "interchange", i.id() + " removed: " + station + " no longer exists"); n++; }
        return n;
    }

    private boolean canManageAsset(java.util.UUID player, AssetRef asset) {
        return ownerOf(asset).map(o -> { Role r = o.members.get(player); return r != null && r.canManage(); }).orElse(false);
    }

    public synchronized List<Interchange> interchanges() { return List.copyOf(interchanges); }

    public synchronized List<Interchange> interchangesOf(AssetRef station) { return interchanges.stream().filter(i -> i.touches(station)).toList(); }

    public synchronized void restoreInterchanges(List<Interchange> list, int counter) { interchanges.clear(); interchanges.addAll(list); interchangeCounter = counter; }

    public synchronized int interchangeCounter() { return interchangeCounter; }

    // ---- scheduled depot operations ----
    private final List<ScheduledOp> scheduled = new ArrayList<>();
    private int scheduledCounter;

    /** Queues a depot operation. The caller has already checked that the actor may control the depot. */
    public synchronized String schedule(String actor, AssetRef depot, io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp op, long runAtMillis, long now) {
        return schedule(actor, null, depot, op, runAtMillis, now);
    }

    /** @param creator the scheduling player, or null for the console */
    public synchronized String schedule(String actor, UUID creator, AssetRef depot, io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp op, long runAtMillis, long now) {
        var owner = ownerOf(depot);
        boolean staff = creator != null && owner.map(o -> o.members.containsKey(creator)).orElse(false);
        String id = "sc" + (++scheduledCounter);
        scheduled.add(new ScheduledOp(id, depot, op, runAtMillis, owner.map(Operator::id).orElse(null), owner.map(Operator::uid).orElse(null), actor, creator, staff, ScheduledOp.Status.PENDING, null));
        record(now, actor, "schedule", id + " " + op.name().toLowerCase() + " " + depot + " at " + runAtMillis);
        return id;
    }

    private static final int FINISHED_KEPT = 30;

    /** Operations still waiting to run. */
    public synchronized List<ScheduledOp> scheduled() { return scheduled.stream().filter(ScheduledOp::pending).toList(); }

    /** Everything, including what already ran, failed or was missed, newest last. */
    public synchronized List<ScheduledOp> scheduledHistory() { return List.copyOf(scheduled); }

    private void replace(ScheduledOp old, ScheduledOp now) { scheduled.set(scheduled.indexOf(old), now); dirty = true; }

    /** Cancels a pending operation if the actor's operator owns it (or is a server admin). */
    public synchronized boolean cancelScheduled(String actor, java.util.UUID player, boolean serverAdmin, String id, long now) {
        for (ScheduledOp s : scheduled) {
            if (!s.id().equals(id) || !s.pending()) continue;
            if (!serverAdmin && !canControl(player, false, s.depot())) { record(now, actor, "denied", "cancel scheduled " + id); return false; }
            replace(s, s.with(ScheduledOp.Status.CANCELLED, "cancelled by " + actor));
            record(now, actor, "unschedule", id);
            trim();
            return true;
        }
        return false;
    }

    /**
     * Marks what has come due as {@code ATTEMPTED} and returns it; the caller must save before asking MTR. An operation that fell due more
     * than {@code graceMillis} ago (the server was down) is recorded as missed, never run late.
     */
    public synchronized List<ScheduledOp> takeDue(long now, long graceMillis) {
        List<ScheduledOp> due = new ArrayList<>();
        for (ScheduledOp s : List.copyOf(scheduled)) {
            if (!s.pending() || s.runAtMillis() > now) continue;
            if (now - s.runAtMillis() > graceMillis) {
                replace(s, s.with(ScheduledOp.Status.MISSED, "the server was not running when it fell due"));
                record(now, "scheduler", "missed", s.id() + " " + s.op().name().toLowerCase() + " " + s.depot() + " (due " + s.runAtMillis() + ")");
            } else {
                var attempted = s.with(ScheduledOp.Status.ATTEMPTED, "asked MTR");
                replace(s, attempted);
                due.add(attempted);
            }
        }
        trim();
        return due;
    }

    /** Records what MTR actually did. */
    public synchronized void finishScheduled(String id, ScheduledOp.Status status, String detail, long now) {
        for (ScheduledOp s : scheduled) if (s.id().equals(id)) {
            replace(s, s.with(status, detail));
            record(now, "scheduler", status.name().toLowerCase(), id + " " + s.op().name().toLowerCase() + " " + s.depot() + ": " + detail);
            trim();
            return;
        }
    }

    private void trim() {
        long finished = scheduled.stream().filter(s -> !s.pending() && s.status() != ScheduledOp.Status.ATTEMPTED).count();
        for (var it = scheduled.iterator(); finished > FINISHED_KEPT && it.hasNext(); ) {
            var s = it.next();
            if (!s.pending() && s.status() != ScheduledOp.Status.ATTEMPTED) { it.remove(); finished--; }
        }
    }


    /**
     * Why a due operation must not run, or null if it may: the depot belongs to someone else now (an operator of the same name created
     * since is a different operator), or the staff member who queued it has left the operator.
     */
    public synchronized String refusalFor(ScheduledOp s) {
        var owner = ownerOf(s.depot());
        if (s.operatorUid() == null ? owner.isPresent() : owner.map(o -> !o.uid().equals(s.operatorUid())).orElse(true)) return "the depot no longer belongs to " + s.operator();
        if (s.creatorWasStaff() && !owner.map(o -> o.members.containsKey(s.creator())).orElse(false)) return "its creator is no longer staff of " + s.operator();
        return null;
    }

    /** Loads saved operations. One that was attempted when the server stopped may or may not have taken effect: it becomes UNKNOWN and is never run again. */
    public synchronized void restoreScheduled(List<ScheduledOp> list, int counter) {
        scheduled.clear();
        for (ScheduledOp s : list) {
            if (s.status() == ScheduledOp.Status.ATTEMPTED) {
                s = s.with(ScheduledOp.Status.UNKNOWN, "the server stopped while it was running; check the depot, it will not be repeated");
                audit.add(new AuditEntry(System.currentTimeMillis(), "scheduler", "unknown", s.id() + " " + s.op().name().toLowerCase() + " " + s.depot() + ": " + s.result()));
            }
            scheduled.add(s);
        }
        scheduledCounter = counter;
    }

    public synchronized int scheduledCounter() { return scheduledCounter; }
    /** Record an action taken elsewhere (e.g. a service control) in the same audit trail. */
    public synchronized void log(String actor, String action, String detail, long now) { record(now, actor, action, detail); }

    public synchronized List<AuditEntry> audit() { return List.copyOf(audit); }

    public synchronized boolean takeDirty() { boolean d = dirty; dirty = false; return d; }

    /** Ask for another save, e.g. after a failed write. */
    public synchronized void markDirty() { dirty = true; }

    /** Used by the store when loading; does not audit or mark dirty. */
    public synchronized void restore(Operator op) { operators.put(op.id, op); }

    public synchronized void restoreAudit(List<AuditEntry> entries) { audit.clear(); audit.addAll(entries); }

    private static long adminCount(Operator op) { return op.members.values().stream().filter(Role::canManage).count(); }

    private void record(long now, String actor, String action, String detail) {
        audit.add(new AuditEntry(now, actor, action, detail));
        while (audit.size() > AUDIT_LIMIT) audit.remove(0);
        dirty = true;
    }
}
