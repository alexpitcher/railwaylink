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
import net.minecraft.nbt.StringTag;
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
    private String selected = "";      // what is selected: "d:hex:sid:index" a departure, "t:hex:sid:vid" a train, "p:hex" a depot, "s:hex" a station
    private int zoom, panX, panZ;  // the map view: zoom steps (each halves the width) and pan in half-view steps; kept across updates and selections
    private long pinDep, pinDue;       // the occurrence of a selected departure exactly as it was when clicked: never silently retargeted to the next daily run
    private final java.util.Map<String, long[]> shown = new java.util.HashMap<>();   // key -> {dep, due} exactly as last shown to the operator
    private String confirmTrain = "";  // a withdraw needs a second press on the same train
    private String notice = "";
    private long noticeUntil, lastSend;
    private CompoundTag sent;
    private boolean muted;

    private final String presetOverride;

    private boolean standalone;   // a desk-less session for tests: same handling and view, nothing sent to a client

    private RailwayConsole(String preset, String scope) { this.desk = null; this.scope = scope; this.presetOverride = preset; }

    /** A session with no physical desk, for tests: every operation is handled exactly as at a desk (including authority), and {@link #view} returns what the screens would be sent. */
    public static RailwayConsole standalone(String preset, String scope) { var c = new RailwayConsole(preset, scope); c.standalone = true; return c; }

    public CompoundTag view(ServerPlayer p) { return build(p); }

    private String uid() { return desk == null ? "" : desk.scopeUid(); }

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
        if (!mayUse(operator, scope, uid())) return;
        if (shown.isEmpty()) build(operator);   // a click before the first update still pins the run that was on screen
        switch (op) {
            case "dep-" -> depPage = Math.max(0, depPage - 1);
            case "dep+" -> depPage++;
            case "trn-" -> trainPage = Math.max(0, trainPage - 1);
            case "trn+" -> trainPage++;
            case "mute" -> muted = !muted;
            case "select" -> select(arg);
            case "mzoom+" -> { zoom = Math.min(3, zoom + 1); }
            case "mzoom-" -> { zoom = Math.max(0, zoom - 1); if (zoom == 0) { panX = 0; panZ = 0; } }
            case "mfit" -> { zoom = 0; panX = 0; panZ = 0; }
            case "mpan" -> { if (zoom > 0) { switch (arg) { case "l" -> panX = Math.max(-4, panX - 1); case "r" -> panX = Math.min(4, panX + 1); case "u" -> panZ = Math.max(-4, panZ - 1); case "d" -> panZ = Math.min(4, panZ + 1); default -> { } } } }
            case "hold", "release", "cancel", "reinstate" -> service(operator, op);
            case "generate", "clear", "deploy" -> depot(operator, op, arg);
            case "wdask" -> confirmTrain = arg;
            case "withdraw" -> { if (arg.equals(confirmTrain)) withdraw(operator, arg); confirmTrain = ""; }
            default -> { return; }
        }
        sent = null;
        if (!standalone) push(operator);
    }

    private void say(ServerPlayer p, JsonObject result) {
        notice = result.get("message").getAsString();
        noticeUntil = p.level().getGameTime() + 100;
    }

    /** A raw departure key (three fields, from older callers) is a departure; everything else carries its kind. */
    /** What is selected now, as the key the client sent (test seam). */
    public String selection() { return selected; }

    private void select(String arg) {
        String a = arg == null ? "" : arg;
        if (a.length() > 2 && a.charAt(1) == ':' && "dtps".indexOf(a.charAt(0)) >= 0) selected = a;
        else if (a.split(":").length == 3) selected = "d:" + a;
        else selected = "";
        pinDep = pinDue = 0;
        if (selected.startsWith("d:")) { long[] seen = shown.get(selected.substring(2)); if (seen != null) { pinDep = seen[0]; pinDue = seen[1]; } }
    }

    private void service(ServerPlayer p, String action) {
        String[] f = selected.startsWith("d:") ? selected.substring(2).split(":") : new String[0];
        long[] seen = f.length == 3 && pinDep != 0 ? new long[] {pinDep, pinDue} : null;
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

    static final int MAP = 1000, MAX_LINES = 24, MAX_SEGMENTS = 700, MAX_PINS = 40, MAX_TRAINS = 60;

    /**
     * The company's own patch of the map, flattened to a 0..1000 square for the Map screen: network lines clipped to the view, and its stations and depots as pins.
     * The view is the bounding box of the company's assets (padded, kept square); with no assets there is nothing to draw. Bounded in every direction.
     */
    static final double ASPECT = 620.0 / 326.0;   // the map area on the screen, wide, not a square

    /** Liang-Barsky: the part of segment (ax,az)-(bx,bz) inside the rectangle, or null. */
    private static double[] clip(double ax, double az, double bx, double bz, double x0, double z0, double x1, double z1) {
        double t0 = 0, t1 = 1, dx = bx - ax, dz = bz - az;
        double[] p = {-dx, dx, -dz, dz}, q = {ax - x0, x1 - ax, az - z0, z1 - az};
        for (int i = 0; i < 4; i++) {
            if (p[i] == 0) { if (q[i] < 0) return null; }
            else {
                double r = q[i] / p[i];
                if (p[i] < 0) { if (r > t1) return null; if (r > t0) t0 = r; }
                else { if (r < t0) return null; if (r < t1) t1 = r; }
            }
        }
        return new double[] {ax + t0 * dx, az + t0 * dz, ax + t1 * dx, az + t1 * dz};
    }

    /**
     * The company's patch of the map for the centre screen, in a wide window (0..1000 across, 0..1000 down, scaled by the client): its stations and depots,
     * MTR's own head position of every running train of its depots, and the network's lines clipped to the window. The window fits everything the company
     * has (assets and its running trains) and is then zoomed and panned by the operator. Bounded in every direction; with nothing assigned there is nothing to draw.
     */
    private static CompoundTag map(JsonObject snap, String scope, java.util.List<JsonObject> liveTrains, int zoom, int panX, int panZ) {
        var out = new CompoundTag();
        JsonObject m = snap.has("map") && snap.get("map").isJsonObject() ? snap.getAsJsonObject("map") : new JsonObject();
        java.util.List<JsonObject> mine = new java.util.ArrayList<>();
        for (JsonElement e : arr(m, "assets")) { var a = e.getAsJsonObject(); if (s(a, "owner").equals(scope) && a.has("minX")) mine.add(a); }
        if (mine.isEmpty()) return out;
        double x0 = Double.MAX_VALUE, z0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, z1 = -Double.MAX_VALUE;
        for (var a : mine) {
            x0 = Math.min(x0, a.get("minX").getAsInt()); z0 = Math.min(z0, a.get("minZ").getAsInt());
            x1 = Math.max(x1, a.get("maxX").getAsInt()); z1 = Math.max(z1, a.get("maxZ").getAsInt());
        }
        for (var tr : liveTrains) { double x = tr.get("x").getAsInt(), z = tr.get("z").getAsInt(); x0 = Math.min(x0, x); x1 = Math.max(x1, x); z0 = Math.min(z0, z); z1 = Math.max(z1, z); }
        double w = Math.max(x1 - x0, 48), h = Math.max(z1 - z0, 48);
        double pad = Math.max(24, Math.max(w, h * ASPECT) * 0.08);
        double sw = Math.max(w + 2 * pad, (h + 2 * pad) * ASPECT);
        double sh = sw / ASPECT;
        double cx = (x0 + x1) / 2, cz = (z0 + z1) / 2;
        if (zoom > 0) { sw = Math.max(32, sw / (1 << zoom)); sh = sw / ASPECT; cx += panX * sw / 2; cz += panZ * sh / 2; }
        double ox = cx - sw / 2, oz = cz - sh / 2;
        out.putInt("zoom", zoom); out.putInt("span", (int) sw);
        ListTag segs = new ListTag();
        int total = 0;
        for (JsonElement le : arr(m, "lines")) {
            if (segs.size() >= MAX_LINES * 4 || total >= MAX_SEGMENTS) break;
            var l = le.getAsJsonObject();
            var xz = arr(l, "xz");
            java.util.List<Integer> pts = new java.util.ArrayList<>();
            for (int i = 0; i + 3 < xz.size() && total < MAX_SEGMENTS; i += 2) {
                var c = clip(xz.get(i).getAsDouble(), xz.get(i + 1).getAsDouble(), xz.get(i + 2).getAsDouble(), xz.get(i + 3).getAsDouble(), ox, oz, ox + sw, oz + sh);
                if (c == null) continue;
                pts.add((int) ((c[0] - ox) * MAP / sw)); pts.add((int) ((c[1] - oz) * MAP / sh)); pts.add((int) ((c[2] - ox) * MAP / sw)); pts.add((int) ((c[3] - oz) * MAP / sh));
                total++;
            }
            if (!pts.isEmpty()) segs.add(lineTag(l.has("rgb") ? l.get("rgb").getAsInt() : 0x8899aa, pts));
        }
        out.put("lines", segs);
        ListTag pins = new ListTag();
        for (var a : mine) {
            if (pins.size() >= MAX_PINS) break;
            double mx = (a.get("minX").getAsInt() + a.get("maxX").getAsInt()) / 2.0, mz = (a.get("minZ").getAsInt() + a.get("maxZ").getAsInt()) / 2.0;
            if (mx < ox || mx > ox + sw || mz < oz || mz > oz + sh) continue;   // outside the window: not drawn, still the company's
            var p = new CompoundTag();
            p.putBoolean("depot", s(a, "kind").equals("depot"));
            p.putInt("x", (int) ((mx - ox) * MAP / sw)); p.putInt("y", (int) ((mz - oz) * MAP / sh));
            p.putString("name", s(a, "name"));
            p.putString("key", (s(a, "kind").equals("depot") ? "p:" : "s:") + s(a, "hex"));
            pins.add(p);
        }
        out.put("pins", pins);
        ListTag live = new ListTag();
        for (var tr : liveTrains) {   // MTR's own position of each running train; those outside the window are simply not drawn
            double x = tr.get("x").getAsInt(), z = tr.get("z").getAsInt();
            if (x < ox || x > ox + sw || z < oz || z > oz + sh || live.size() >= MAX_TRAINS) continue;
            var c = new CompoundTag();
            c.putInt("x", (int) ((x - ox) * MAP / sw)); c.putInt("y", (int) ((z - oz) * MAP / sh));
            c.putString("key", "t:" + s(tr, "depotHex") + ":" + s(tr, "sid") + ":" + s(tr, "vid"));
            c.putString("route", s(tr, "route")); c.putString("state", s(tr, "state")); c.putString("next", s(tr, "next"));
            live.add(c);
        }
        out.put("trains", live);
        return out;
    }

    private static CompoundTag lineTag(int rgb, java.util.List<Integer> pts) {
        var c = new CompoundTag();
        c.putInt("rgb", rgb);
        c.putIntArray("p", pts);
        return c;
    }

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
        java.util.List<JsonObject> allDepots = new java.util.ArrayList<>();
        java.util.Set<String> seenDepots = new java.util.HashSet<>();
        for (JsonElement de : arr(mine, "depots")) { var d = de.getAsJsonObject(); if (seenDepots.add(s(d, "hex"))) allDepots.add(d); }
        for (JsonElement de : arr(snap, "visiting")) { var d = de.getAsJsonObject(); if (seenDepots.add(s(d, "hex"))) allDepots.add(d); }   // services of another company this one may hold or release by agreement
        java.util.List<JsonObject> liveTrains = new java.util.ArrayList<>();
        java.util.Map<String, CompoundTag> selInfo = new java.util.HashMap<>();
        for (JsonObject d : allDepots) {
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
                x.putBoolean("visiting", d.has("via"));
                x.putString("route", s(sv, "route")); x.putString("to", s(sv, "destination"));
                shownNow.put(key, new long[] {sv.get("dep").getAsLong(), sv.get("due").getAsLong()});
                if (s(sv, "state").startsWith("hold")) hold++;
                if (s(sv, "state").equals("cancelled")) cancelled++;
                if (deps.size() < 64) deps.add(x);
            }
            for (JsonElement te : arr(d, "trains")) {
                var tr = te.getAsJsonObject();
                if (s(tr, "state").equals("parked") || d.has("via")) continue;
                if (tr.has("x") && liveTrains.size() < 60) { var lt = tr.deepCopy(); lt.addProperty("depotHex", hex); liveTrains.add(lt); }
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
                // a held or cancelled departure can drop out of the upcoming list, so the control itself keeps it findable (and releasable) at the desk
                x.putString("key", hex + ":" + s(c, "sid") + ":" + c.get("index").getAsInt());
                x.putString("cstate", s(c, "kind").equals("cancelled") ? "cancelled" : "hold-" + s(c, "state").replace(' ', '_'));
                x.putLong("in", c.has("inSeconds") ? c.get("inSeconds").getAsLong() : -1);
                if (controls.size() < 32) controls.add(x);
            }
        }
        if (desk != null || standalone) { shown.clear(); shown.putAll(shownNow); }
        t.put("deps", deps); t.put("trains", trains); t.put("depots", depots); t.put("controls", controls);
        t.putInt("holds", hold); t.putInt("cancelled", cancelled);
        t.putInt("depPage", Math.max(0, Math.min(depPage, Math.max(0, (deps.size() - 1) / ROWS))));
        t.putInt("trainPage", Math.max(0, Math.min(trainPage, Math.max(0, (trains.size() - 1) / ROWS))));
        depPage = t.getInt("depPage"); trainPage = t.getInt("trainPage");
        t.putString("selected", selected);
        t.put("map", map(snap, scope, liveTrains, zoom, panX, panZ));   // before the selection: a station is described from its pin on the map
        t.put("sel", describe(t, shownNow));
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

    /** What the right-hand screen shows for the current selection, taken only from what is already in this view. Empty when nothing is selected or it no longer exists. */
    private CompoundTag describe(CompoundTag v, java.util.Map<String, long[]> shownNow) {
        var out = new CompoundTag();
        if (selected.length() < 3) return out;
        String kind = selected.substring(0, 1), key = selected.substring(2);
        out.putString("kind", kind);
        switch (kind) {
            case "d" -> {
                for (var e : v.getList("deps", 10)) {
                    var d = (CompoundTag) e;
                    if (!d.getString("key").equals(key)) continue;
                    out.putString("title", d.getString("depot")); out.putString("route", d.getString("route")); out.putString("to", d.getString("to"));
                    out.putLong("in", d.getLong("in")); out.putString("state", d.getString("state")); out.putString("hex", d.getString("hex")); out.putBoolean("visiting", d.getBoolean("visiting"));
                    long[] now = shownNow.get(key);
                    out.putBoolean("stale", pinDep != 0 && now != null && now[0] != pinDep);   // the run that was clicked has gone; a later one has the same key
                    return out;
                }
                for (var e : v.getList("controls", 10)) {   // not in the upcoming list any more, but still held or cancelled: it stays here, releasable, as the run that was clicked
                    var c = (CompoundTag) e;
                    if (!c.getString("key").equals(key) || pinDep == 0) continue;
                    out.putString("title", c.getString("depot")); out.putString("state", c.getString("cstate")); out.putLong("in", c.getLong("in"));
                    out.putString("hex", key.split(":")[0]); out.putBoolean("controlOnly", true);
                    return out;
                }
                out.putBoolean("gone", true);
            }
            case "t" -> {
                for (var e : v.getList("trains", 10)) {
                    var d = (CompoundTag) e;
                    if (!d.getString("key").equals(key)) continue;
                    out.putString("title", d.getString("route").isEmpty() ? "Train leaving depot" : d.getString("route")); out.putString("depot", d.getString("depot"));
                    out.putString("at", d.getString("at")); out.putString("next", d.getString("next")); out.putString("state", d.getString("state"));
                    return out;
                }
                out.putBoolean("gone", true);
            }
            case "p" -> {
                for (var e : v.getList("depots", 10)) {
                    var d = (CompoundTag) e;
                    if (!d.getString("hex").equals(key)) continue;
                    out.putString("title", d.getString("name")); out.putInt("vehicles", d.getInt("vehicles")); out.putString("generation", d.getString("generation")); out.putString("hex", key);
                    out.putBoolean("visiting", d.getBoolean("visiting"));
                    return out;
                }
                out.putBoolean("gone", true);
            }
            case "s" -> {
                for (var e : v.getCompound("map").getList("pins", 10)) {
                    var d = (CompoundTag) e;
                    if (!d.getString("key").equals(selected)) continue;
                    String nm = d.getString("name");
                    out.putString("title", nm);
                    // what MTR shows is happening at this station right now: this company's trains stopped here or heading here, and its departures bound here
                    var here = new ListTag();
                    for (var e2 : v.getList("trains", 10)) {
                        var tr = (CompoundTag) e2;
                        if (here.size() < 4 && (tr.getString("at").equals(nm) || tr.getString("next").equals(nm)))
                            here.add(StringTag.valueOf((tr.getString("route").isEmpty() ? "Train" : tr.getString("route")) + (tr.getString("at").equals(nm) ? "  /  at the platform" : "  /  arriving")));
                    }
                    out.put("here", here);
                    int bound = 0;
                    for (var e2 : v.getList("deps", 10)) if (((CompoundTag) e2).getString("to").equals(nm)) bound++;
                    out.putInt("bound", bound);
                    return out;
                }
                out.putBoolean("gone", true);
            }
            default -> out.putBoolean("gone", true);
        }
        return out;
    }
}
