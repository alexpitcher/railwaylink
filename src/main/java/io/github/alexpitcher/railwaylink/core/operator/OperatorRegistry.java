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
    private boolean dirty;

    public synchronized Result create(String actor, String id, String name, long now) {
        if (id == null || !ID.matcher(id).matches() || name == null || name.isBlank()) return Result.INVALID_ID;
        if (operators.containsKey(id)) return Result.ALREADY_EXISTS;
        operators.put(id, new Operator(id, name));
        record(now, actor, "create", id + " (" + name + ")");
        return Result.OK;
    }

    public synchronized Result delete(String actor, String id, long now) {
        if (operators.remove(id) == null) return Result.UNKNOWN_OPERATOR;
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

    public synchronized Result unassign(String actor, String id, AssetRef asset, long now) {
        Operator op = operators.get(id);
        if (op == null) return Result.UNKNOWN_OPERATOR;
        if (!op.assets.remove(asset)) return Result.NOT_ASSIGNED;
        record(now, actor, "unassign", id + " " + asset);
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
