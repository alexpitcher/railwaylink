package io.github.alexpitcher.railwaylink.console;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.alexpitcher.railwaylink.Authority;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.block.ConsoleDesk;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import io.github.alexpitcher.railwaylink.network.DashboardNet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

import java.util.Locale;

/**
 * The railway domain behind a control-room console. It owns nothing: the data is {@link DashboardService#snapshot} and every
 * command goes through {@link DashboardService#act}, scoped to the desk's company, so authority, audit and stale-click
 * protection are exactly those of the dashboard. A private, bounded view goes only to the seated, authorised player.
 */
public final class RailwayConsole implements ConsoleProvider {
    static final int ROWS = 7;
    private final ConsoleDesk desk;
    private final String scope;
    private int depPage, trainPage;
    private String selected = "";      // hex:sid:index of the selected departure (stable between snapshots)
    private final java.util.Map<String, long[]> shown = new java.util.HashMap<>();   // key -> {dep, due} exactly as last shown to the operator
    private String confirmTrain = "";  // a withdraw needs a second press on the same train
    private String notice = "";
    private long noticeUntil, lastSend;
    private CompoundTag sent;
    private boolean muted;

    private final String presetOverride;

    private RailwayConsole(String preset, String scope) { this.desk = null; this.scope = scope; this.presetOverride = preset; }

    public RailwayConsole(ConsoleDesk desk) {
        this.presetOverride = null;
        this.desk = desk;
        this.scope = desk.scope();
    }

    /** The company a new desk is most likely meant for: the only one the placer administers or staffs. */
    public static String suggest(ServerPlayer placer, BlockPos anchor) {
        var reg = ServerState.operators();
        var mine = reg.all().stream().filter(o -> o.members().containsKey(placer.getUUID())).toList();
        return mine.size() == 1 ? mine.get(0).id() : "";
    }

    /** May this player sit at a desk set up for {@code scope} (checked again every second while seated)? */
    public static boolean mayUse(ServerPlayer p, String scope, String uid) { return mayUse(p.getUUID(), Authority.isAdmin(p), scope, uid); }

    public static boolean mayUse(java.util.UUID player, boolean admin, String scope, String uid) {
        var reg = ServerState.operators();
        var op = reg.get(scope);
        if (op.isEmpty() || (!uid.isEmpty() && !uid.equals(op.get().uid()))) return false;
        return admin || op.get().members().containsKey(player);
    }

    private DashboardService.Viewer viewer(ServerPlayer p) { return DashboardNet.viewerOf(p, scope); }

    @Override
    public void tick(ServerPlayer operator) {
        if (!mayUse(operator, scope, desk.scopeUid())) { operator.stopRiding(); return; }
        long now = operator.level().getGameTime();
        if (noticeUntil != 0 && now > noticeUntil) { notice = ""; noticeUntil = 0; sent = null; }
        if (now - lastSend < 20) return;
        lastSend = now;
        push(operator);
    }

    private void push(ServerPlayer p) {
        CompoundTag view = build(p);
        if (view.equals(sent)) return;
        sent = view;
        DashboardNet.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new DashboardNet.ConsoleView(mount(p), view));
    }

    private static int mount(ServerPlayer p) { return p.getVehicle() == null ? -1 : p.getVehicle().getId(); }

    @Override
    public void handle(ServerPlayer operator, String op, String arg) {
        if (!mayUse(operator, scope, desk.scopeUid())) return;
        switch (op) {
            case "dep-" -> depPage = Math.max(0, depPage - 1);
            case "dep+" -> depPage++;
            case "trn-" -> trainPage = Math.max(0, trainPage - 1);
            case "trn+" -> trainPage++;
            case "mute" -> muted = !muted;
            case "select" -> selected = arg;
            case "hold", "release", "cancel", "reinstate" -> service(operator, op);
            case "generate", "clear", "deploy" -> depot(operator, op, arg);
            case "wdask" -> confirmTrain = arg;
            case "withdraw" -> { if (arg.equals(confirmTrain)) withdraw(operator, arg); confirmTrain = ""; }
            default -> { return; }
        }
        sent = null;
        push(operator);
    }

    private void say(ServerPlayer p, JsonObject result) {
        notice = result.get("message").getAsString();
        noticeUntil = p.level().getGameTime() + 100;
    }

    private void service(ServerPlayer p, String action) {
        String[] f = selected.split(":");
        long[] seen = shown.get(selected);
        if (f.length != 3 || seen == null) { notice = "Select a departure first."; noticeUntil = p.level().getGameTime() + 100; return; }
        var q = new JsonObject();
        q.addProperty("type", "service"); q.addProperty("action", action); q.addProperty("depot", f[0]);
        q.addProperty("siding", 0); q.addProperty("sid", f[1]); q.addProperty("index", Integer.parseInt(f[2]));
        q.addProperty("dep", seen[0]); q.addProperty("due", seen[1]);   // the occurrence the operator was looking at, not whatever is next now
        say(p, DashboardService.act(viewer(p), q));
    }

    private void depot(ServerPlayer p, String op, String hex) {
        var q = new JsonObject();
        q.addProperty("type", "depot"); q.addProperty("op", op); q.addProperty("depot", hex);
        say(p, DashboardService.act(viewer(p), q));
    }

    private void withdraw(ServerPlayer p, String arg) {
        String[] f = arg.split(":");
        if (f.length != 3) return;
        var q = new JsonObject();
        q.addProperty("type", "withdraw"); q.addProperty("depot", f[0]); q.addProperty("sid", f[1]); q.addProperty("vid", f[2]);
        say(p, DashboardService.act(viewer(p), q));
    }

    private static String s(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }
    private static JsonArray arr(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray(); }

    /** A bounded, flattened copy of the dashboard snapshot for the three screens. Nothing is invented: absent data stays absent. */
    CompoundTag build(ServerPlayer p) { return build(viewer(p)); }

    /** Test seam: the same flattening for any viewer, with the desk's own scope and a fresh view. */
    public static CompoundTag preview(DashboardService.Viewer viewer, String preset) { return new RailwayConsole(preset, viewer.scope()).build(viewer); }

    CompoundTag build(DashboardService.Viewer viewer) {
        var snap = DashboardService.snapshot(viewer);
        var t = new CompoundTag();
        t.putString("preset", desk == null ? presetOverride : desk.preset());
        t.putString("authority", ServerState.operators().get(scope).map(o -> o.name()).orElse(scope));
        t.putBoolean("muted", muted);
        t.putString("notice", notice);
        t.putBoolean("mtr", snap.has("mtrAvailable") && snap.get("mtrAvailable").getAsBoolean());
        ListTag deps = new ListTag(), trains = new ListTag(), depots = new ListTag(), controls = new ListTag();
        int hold = 0, cancelled = 0;
        java.util.Map<String, long[]> shownNow = new java.util.HashMap<>();
        JsonObject mine = new JsonObject();
        for (JsonElement oe0 : arr(snap, "operators")) if (s(oe0.getAsJsonObject(), "id").equals(scope)) mine = oe0.getAsJsonObject();
        for (JsonElement de : arr(mine, "depots")) {
            var d = de.getAsJsonObject();
            String hex = s(d, "hex"), name = s(d, "name");
            var dt = new CompoundTag();
            dt.putString("hex", hex); dt.putString("name", name); dt.putInt("vehicles", d.get("vehicles").getAsInt()); dt.putString("generation", s(d, "generation"));
            dt.putBoolean("visiting", d.has("via"));
            depots.add(dt);
            for (JsonElement se : arr(d, "services")) {
                var sv = se.getAsJsonObject();
                var x = new CompoundTag();
                x.putString("depot", name); x.putString("hex", hex);
                x.putInt("index", sv.get("index").getAsInt()); x.putString("sid", s(sv, "sid")); x.putLong("dep", sv.get("dep").getAsLong());
                x.putLong("due", sv.get("due").getAsLong()); x.putLong("in", sv.get("inSeconds").getAsLong()); x.putString("state", s(sv, "state"));
                String key = hex + ":" + s(sv, "sid") + ":" + sv.get("index").getAsInt();
                x.putString("key", key);
                shownNow.put(key, new long[] {sv.get("dep").getAsLong(), sv.get("due").getAsLong()});
                if (s(sv, "state").startsWith("hold")) hold++;
                if (s(sv, "state").equals("cancelled")) cancelled++;
                if (deps.size() < 64) deps.add(x);
            }
            for (JsonElement te : arr(d, "trains")) {
                var tr = te.getAsJsonObject();
                if (s(tr, "state").equals("parked") || d.has("via")) continue;
                var x = new CompoundTag();
                x.putString("depot", name); x.putString("route", s(tr, "route")); x.putString("at", s(tr, "at")); x.putString("next", s(tr, "next"));
                x.putString("state", s(tr, "state"));
                x.putString("key", hex + ":" + s(tr, "sid") + ":" + s(tr, "vid"));
                if (trains.size() < 64) trains.add(x);
            }
            for (JsonElement ce : arr(d, "controls")) {
                var c = ce.getAsJsonObject();
                var x = new CompoundTag();
                x.putString("depot", name); x.putString("kind", s(c, "kind")); x.putInt("index", c.get("index").getAsInt()); x.putInt("siding", c.get("siding").getAsInt());
                if (controls.size() < 32) controls.add(x);
            }
        }
        if (desk != null) { shown.clear(); shown.putAll(shownNow); }
        t.put("deps", deps); t.put("trains", trains); t.put("depots", depots); t.put("controls", controls);
        t.putInt("holds", hold); t.putInt("cancelled", cancelled);
        t.putInt("depPage", Math.max(0, Math.min(depPage, Math.max(0, (deps.size() - 1) / ROWS))));
        t.putInt("trainPage", Math.max(0, Math.min(trainPage, Math.max(0, (trains.size() - 1) / ROWS))));
        depPage = t.getInt("depPage"); trainPage = t.getInt("trainPage");
        t.putString("selected", selected);
        t.putString("confirmTrain", confirmTrain);
        ListTag events = new ListTag();
        for (JsonElement ee : arr(snap, "events")) {
            var e = ee.getAsJsonObject();
            var x = new CompoundTag();
            x.putLong("time", e.has("time") ? e.get("time").getAsLong() : -1);
            x.putString("type", s(e, "type").toLowerCase(Locale.ROOT).replace('_', ' ')); x.putString("status", s(e, "status")); x.putString("detail", s(e, "detail"));
            events.add(x);
        }
        t.put("events", events);
        var stations = new ListTag();
        for (JsonElement oe : arr(snap, "operators")) {
            var o = oe.getAsJsonObject();
            if (!s(o, "id").equals(scope)) continue;
            t.putInt("nStations", arr(o, "stations").size()); t.putInt("nRoutes", arr(o, "routes").size()); t.putInt("nStaff", arr(o, "staff").size());
            for (JsonElement se : arr(o, "stations")) { var st = se.getAsJsonObject(); var x = new CompoundTag(); x.putString("name", s(st, "name")); x.putInt("platforms", arr(st, "platforms").size()); if (stations.size() < 16) stations.add(x); }
        }
        t.put("stations", stations);
        return t;
    }
}
