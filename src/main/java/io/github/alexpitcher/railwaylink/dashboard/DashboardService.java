package io.github.alexpitcher.railwaylink.dashboard;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.core.control.OperationControls;
import io.github.alexpitcher.railwaylink.core.control.ServiceControls;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.Agreement;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Operator;
import io.github.alexpitcher.railwaylink.mtr.Cancellations;
import io.github.alexpitcher.railwaylink.mtr.Events;
import io.github.alexpitcher.railwaylink.mtr.Holds;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import io.github.alexpitcher.railwaylink.mtr.ServiceActions;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * What the Railway Administration block shows and does, with no Minecraft UI types so it can be tested directly. The server builds
 * a snapshot scoped to what the viewer may see, and every action goes through the same checks, controls, audit trail and service
 * events as the commands. Nothing here is cached or invented: services, vehicles and dwell come from MTR at the moment of the call.
 */
public final class DashboardService {
    public static final int SCHEMA = 1;
    private static final int SERVICES_PER_DEPOT = 24;

    /** @param dimension the MTR dimension id the viewer is in; the dashboard shows that dimension's network */
    /** @param adminView a server admin looking at every company (true) or only their own (false); it is what lets an op run a line without everyone elses in the way */
    public record Viewer(UUID id, String label, boolean serverAdmin, String dimension, String scope, java.util.Set<String> countries, boolean adminView) {
        public Viewer { countries = java.util.Set.copyOf(countries); }
        public Viewer(UUID id, String label, boolean serverAdmin, String dimension, String scope, java.util.Set<String> countries) { this(id, label, serverAdmin, dimension, scope, countries, serverAdmin); }
        public Viewer(UUID id, String label, boolean serverAdmin, String dimension, String scope) { this(id, label, serverAdmin, dimension, scope, java.util.Set.of()); }
        /** Server-admin authority over companies that are not theirs: only while in admin view. */
        public boolean powerful() { return serverAdmin && adminView; }
        public Viewer inDimension(String dim) { return new Viewer(id, label, serverAdmin, dim, scope, countries, adminView); }
        public Viewer(UUID id, String label, boolean serverAdmin, String dimension) { this(id, label, serverAdmin, dimension, null); }
        ServiceActions.Actor actor() { return new ServiceActions.Actor(id, label, powerful()); }
    }

    private DashboardService() {}

    // ---- snapshot ------------------------------------------------------------------------------------------------

    public static JsonObject snapshot(Viewer v) {
        var reg = ServerState.operators();
        JsonObject root = new JsonObject();
        root.addProperty("schema", SCHEMA);
        root.addProperty("dimension", v.dimension());
        root.addProperty("serverAdmin", v.serverAdmin());
        if (v.serverAdmin() && io.github.alexpitcher.railwaylink.compat.BorderLinkApprovals.source().available()) root.addProperty("enforceApprovals", io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.ENFORCE_APPROVALS.get());
        if (v.serverAdmin()) root.addProperty("publicAnnouncements", io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.PUBLIC_ANNOUNCEMENTS.get());
        root.addProperty("mtrAvailable", MtrNetwork.isAvailable(v.dimension()));
        boolean administers = v.powerful() && v.scope() == null;
        boolean manages = v.scope() == null && reg.all().stream().anyMatch(o -> reg.canManage(v.id(), false, o.id()));
        root.addProperty("adminView", v.adminView());
        root.addProperty("canAdminister", administers);
        if (administers) {   // the server-wide audit trail is for server administrators only: newest first, latest 40
            JsonArray au = new JsonArray();
            var all = reg.audit();
            for (int i = all.size() - 1; i >= 0 && au.size() < 40; i--) { var e = all.get(i); JsonObject aj = new JsonObject(); aj.addProperty("t", e.timeMillis()); aj.addProperty("actor", e.actor()); aj.addProperty("action", e.action()); aj.addProperty("detail", e.detail()); au.add(aj); }
            root.add("audit", au);
        }
        boolean canFound = v.scope() == null && AdminActions.mayFound(v);
        root.addProperty("canCreate", canFound);
        root.addProperty("canClaim", v.scope() == null && (administers || manages));
        root.add("borderlink", AdminActions.borderlink(v));
        root.add("map", MapData.build(v));
        if (v.scope() == null && (v.powerful() || manages)) root.add("directory", directory(v));
        if (administers || manages || canFound) root.add("unassigned", AdminActions.unassigned(v));
        List<Operator> visible = reg.all().stream().filter(o -> v.scope() != null ? o.id().equals(v.scope()) : (v.powerful() || o.members().containsKey(v.id()))).toList();
        if (v.scope() != null) root.addProperty("scope", v.scope());
        var depots = MtrNetwork.depots(v.dimension());
        var stations = MtrNetwork.stations(v.dimension());
        JsonArray ops = new JsonArray();
        var routeScope = new RouteScope(v.dimension());
        for (Operator o : visible) {
            JsonObject j = new JsonObject();
            j.addProperty("id", o.id());
            j.addProperty("name", o.name());
            j.addProperty("colour", o.colour());
            j.addProperty("country", o.country());
            AdminActions.country(o.country()).ifPresent(c -> j.addProperty("countryName", c.name()));
            var role = o.members().get(v.id());
            j.addProperty("role", role == null ? "SERVER_ADMIN" : role.name());
            j.addProperty("canManage", v.scope() == null && reg.canManage(v.id(), v.powerful(), o.id()));
            j.addProperty("members", o.members().size());
            JsonArray staff = new JsonArray();
            o.members().forEach((uuid, memberRole) -> { JsonObject m = new JsonObject(); m.addProperty("name", AdminActions.nameOf(uuid)); m.addProperty("uid", uuid.toString()); m.addProperty("role", memberRole.name()); staff.add(m); });
            j.add("staff", staff);
            JsonArray ds = new JsonArray();
            for (var d : depots) if (o.assets().contains(d.ref())) ds.add(depot(v, d, null));
            j.add("depots", ds);
            JsonArray ss = new JsonArray();
            for (var s : stations) if (o.assets().contains(s.ref())) ss.add(station(v, s));
            j.add("stations", ss);
            JsonArray rs = new JsonArray();
            for (var r : MtrNetwork.routes(v.dimension())) if (o.assets().contains(r.ref())) { JsonObject rj = new JsonObject(); rj.addProperty("hex", r.hexId()); rj.addProperty("name", r.name()); routeScope.describe(rj, r.ref().mtrId()); routeScope.approvals(rj, r.ref().mtrId(), reg.canControl(v.id(), v.powerful(), r.ref())); rs.add(rj); }
            j.add("routes", rs);
            JsonArray rin = new JsonArray(), rout = new JsonArray();
            for (var q : reg.requests()) {
                if (!q.owner().equals(o.id()) && !q.requester().equals(o.id())) continue;
                if (!q.target().dimension().equals(v.dimension())) continue;   // answered where it was asked: the same station name can exist in another dimension
                JsonObject qj = new JsonObject();
                qj.addProperty("id", q.id());
                qj.addProperty("kind", "platform");
                qj.addProperty("hours", q.hours());
                String what = stations.stream().filter(s -> s.ref().equals(q.target())).map(s -> s.name()).findFirst().orElse("a station");
                qj.addProperty("what", what);
                qj.addProperty("dimension", q.target().dimension());
                stations.stream().filter(s -> s.ref().equals(q.target())).findFirst().ifPresent(s -> qj.addProperty("station", s.hexId()));
                if (q.owner().equals(o.id())) { qj.addProperty("who", reg.get(q.requester()).map(x -> x.name()).orElse(q.requester())); rin.add(qj); }
                else { qj.addProperty("who", reg.get(q.owner()).map(x -> x.name()).orElse(q.owner())); rout.add(qj); }
            }
            j.add("requestsIn", rin);
            j.add("requestsOut", rout);
            ops.add(j);
        }
        root.add("operators", ops);
        // Visiting services a station operator may hold or release under an agreement.
        JsonArray visiting = new JsonArray();
        long visitNow = System.currentTimeMillis();
        for (var d : depots) {
            for (Agreement a : ServiceActions.holdAuthorities(d.ref(), v.dimension())) {
                Operator grantee = reg.get(a.grantee()).orElse(null);
                if (grantee == null || !(v.powerful() || grantee.members().containsKey(v.id())) || (v.scope() != null && !grantee.id().equals(v.scope()))) continue;
                if (ServiceActions.covers(a, d.ref(), v.dimension(), visitNow)) { visiting.add(depot(v, d, a)); break; }
            }
        }
        root.add("visiting", visiting);
        JsonArray ags = new JsonArray();
        for (Agreement a : reg.agreements()) {
            boolean mine = io.github.alexpitcher.railwaylink.core.operator.Visibility.agreement(a, io.github.alexpitcher.railwaylink.core.operator.Visibility.operatorsOf(reg, v.id(), v.powerful(), v.scope()), v.dimension());
            if (!mine) continue;
            JsonObject j = new JsonObject();
            j.addProperty("id", a.id());
            j.addProperty("kind", a.kind().name());
            j.addProperty("grantor", a.grantor());
            j.addProperty("grantee", a.grantee());
            j.addProperty("station", stationName(stations, a.station()));
            stations.stream().filter(st -> st.ref().equals(a.station())).findFirst().ifPresent(st -> j.addProperty("stationHex", st.hexId()));
            j.addProperty("state", a.revoked() ? "revoked" : a.activeAt(System.currentTimeMillis()) ? "active" : "expired");
            j.addProperty("leftMillis", a.expiresMillis() == 0 ? -1 : Math.max(0, a.expiresMillis() - System.currentTimeMillis()));
            j.addProperty("canRevoke", v.scope() == null && reg.canManage(v.id(), v.powerful(), a.grantor()));
            ags.add(j);
        }
        root.add("agreements", ags);
        JsonArray evs = new JsonArray();
        var seeing = io.github.alexpitcher.railwaylink.core.operator.Visibility.operatorsOf(reg, v.id(), v.powerful(), v.scope());
        for (ServiceEvent e : Events.log().recent(8, e -> io.github.alexpitcher.railwaylink.core.operator.Visibility.event(reg, e, seeing, v.dimension()))) evs.add(com.google.gson.JsonParser.parseString(e.toJson()));
        root.add("events", evs);
        return root;
    }

    private static String stationName(List<MtrNetwork.StationInfo> stations, AssetRef ref) {
        for (var s : stations) if (s.ref().equals(ref)) return s.name();
        return "station " + Long.toHexString(ref.mtrId());
    }

    /** The stable identity of a departure: its siding by id and the time of day it is scheduled for. The ordinal and index alone shift when the timetable or sidings are edited. */
    private static void stamp(JsonObject j, Viewer v, MtrNetwork.DepotInfo d, long sidingId, int index) {
        j.addProperty("sid", Long.toHexString(sidingId));
        long dep = -1;
        for (var s : d.sidings()) if (s.id() == sidingId && index >= 0 && index < s.departures().length) dep = s.departures()[index];
        j.addProperty("dep", dep);
    }

    private static void stampOrdinal(JsonObject j, Viewer v, MtrNetwork.DepotInfo d, int ordinal, int index) {
        for (var s : d.sidings()) if (s.ordinal() == ordinal) { stamp(j, v, d, s.id(), index); return; }
        j.addProperty("sid", ""); j.addProperty("dep", -1);
    }

    static final String STALE = "That timetable has changed since your list was loaded. It has been refreshed; check it and try again.";

    /** Finds the siding the request means by id, and confirms the departure at that index is still the one the viewer saw. Null when it is not. */
    private static MtrNetwork.SidingInfo resolveSiding(MtrNetwork.DepotInfo depot, JsonObject req, boolean mayBeOutOfTimetable) {
        if (!req.has("sid") || !req.has("dep")) return null;
        long sid;
        try { sid = Long.parseUnsignedLong(req.get("sid").getAsString(), 16); } catch (NumberFormatException e) { return null; }
        int index = req.get("index").getAsInt();
        long dep = req.get("dep").getAsLong();
        for (var s : depot.sidings()) {
            if (s.id() != sid) continue;
            if (index >= 0 && index < s.departures().length) return s.departures()[index] == dep ? s : null;
            return mayBeOutOfTimetable && dep == -1 ? s : null;
        }
        return null;
    }

    private static JsonObject depot(Viewer v, MtrNetwork.DepotInfo d, Agreement via) {
        JsonObject j = new JsonObject();
        j.addProperty("hex", d.hexId());
        j.addProperty("name", d.name());
        j.addProperty("vehicles", MtrNetwork.vehicleCount(v.dimension(), d.ref().mtrId()));
        j.addProperty("generation", String.valueOf(MtrNetwork.generationStatus(v.dimension(), d.ref().mtrId())));
        j.addProperty("operator", Events.ownerOf(d.ref()));
        if (via != null) j.addProperty("via", via.id());
        JsonArray later = new JsonArray();   // this depot's scheduled operations: pending first, then the most recent finished ones
        long nowMs = System.currentTimeMillis(); int finished = 0;
        var hist = new java.util.ArrayList<>(ServerState.operators().scheduledHistory()); java.util.Collections.reverse(hist);
        for (var so : hist) {
            if (!so.depot().equals(d.ref())) continue;
            if (!so.pending() && finished++ >= 3) continue;
            JsonObject sj = new JsonObject();
            sj.addProperty("id", so.id()); sj.addProperty("op", so.op().name().toLowerCase(Locale.ROOT)); sj.addProperty("state", so.status().name().toLowerCase(Locale.ROOT));
            sj.addProperty("by", so.createdBy() == null ? "console" : so.createdBy());
            sj.addProperty("inMinutes", Math.max(0, (so.runAtMillis() - nowMs + 59_999L) / 60_000L));
            if (so.result() != null) sj.addProperty("result", so.result());
            later.add(sj);
        }
        j.add("scheduled", later);
        JsonArray services = new JsonArray();
        for (var u : MtrNetwork.upcoming(v.dimension(), d.ref().mtrId(), SERVICES_PER_DEPOT)) {
            JsonObject s = new JsonObject();
            s.addProperty("siding", u.sidingOrdinal());
            stamp(s, v, d, u.sidingId(), u.index());
            s.addProperty("index", u.index());
            s.addProperty("inSeconds", u.inMillis() / 1000);
            if (!u.route().isEmpty()) s.addProperty("route", u.route());   // only when the depot serves a single route, so it is certain
            if (!u.destination().isEmpty()) s.addProperty("destination", u.destination());
            s.addProperty("due", System.currentTimeMillis() + u.inMillis());   // absolute occurrence: the next game-day repeat of the same time of day is a different one
            var key = new CancellationBook.Key(v.dimension(), u.sidingId(), u.index());
            var c = Cancellations.book().stateOf(key);
            var h = Holds.book().stateOf(key);
            s.addProperty("state", c != null ? "cancelled" : h != null ? "hold-" + h.name().toLowerCase(Locale.ROOT) : "scheduled");
            if (c != null) s.addProperty("confirmed", c == CancellationBook.State.IN_PROGRESS);   // PENDING is only requested: it takes effect when the departure falls due
            services.add(s);
        }
        j.add("services", services);
        JsonArray controls = new JsonArray();
        for (var c : io.github.alexpitcher.railwaylink.mtr.ActiveControls.of(v.dimension(), d.ref().mtrId())) {
            JsonObject x = new JsonObject();
            x.addProperty("siding", c.sidingOrdinal());
            stamp(x, v, d, c.sidingId(), c.index());
            x.addProperty("index", c.index());
            x.addProperty("inSeconds", c.inMillis() < 0 ? -1 : c.inMillis() / 1000);
            x.addProperty("kind", c.kind());
            x.addProperty("state", c.state());
            controls.add(x);
        }
        j.add("controls", controls);
        JsonArray trains = new JsonArray();
        for (var t : MtrNetwork.trains(v.dimension(), d.ref().mtrId())) {
            JsonObject x = new JsonObject();
            x.addProperty("siding", t.sidingOrdinal());
            stampOrdinal(x, v, d, t.sidingOrdinal(), (int) t.departureIndex());
            x.addProperty("index", t.departureIndex());
            x.addProperty("vid", Long.toHexString(t.vehicleId()));
            x.addProperty("state", !t.onRoute() ? "parked" : t.moving() ? "running" : "stopped");
            x.addProperty("route", t.route());
            x.addProperty("at", t.at());
            x.addProperty("next", t.next());
            if (t.hasPosition()) { x.addProperty("x", t.x()); x.addProperty("z", t.z()); }
            trains.add(x);
        }
        j.add("trains", trains);
        return j;
    }

    /**
     * Public identity of every company, so a company administrator can pick a partner for an agreement: id, name, colour and the
     * names of its stations in this dimension. Nothing private (staff, depots, events) and bounded.
     */
    private static JsonArray directory(Viewer v) {
        JsonArray out = new JsonArray();
        var reg = ServerState.operators();
        var stations = MtrNetwork.stations(v.dimension());
        int n = 0;
        for (Operator o : reg.all()) {
            if (n++ >= 200) break;
            JsonObject j = new JsonObject();
            j.addProperty("id", o.id()); j.addProperty("name", o.name()); j.addProperty("colour", o.colour());
            JsonArray ss = new JsonArray();
            for (var s : stations) if (reg.ownerOf(s.ref()).map(x -> x.id().equals(o.id())).orElse(false)) { JsonObject sj = new JsonObject(); sj.addProperty("hex", s.hexId()); sj.addProperty("name", s.name()); ss.add(sj); }
            j.add("stations", ss);
            out.add(j);
        }
        return out;
    }

    private static JsonObject station(Viewer v, MtrNetwork.StationInfo s) {
        JsonObject j = new JsonObject();
        j.addProperty("hex", s.hexId());
        j.addProperty("name", s.name());
        long dwell = MtrNetwork.stationDwellMillis(v.dimension(), s.ref().mtrId());
        j.addProperty("dwellSeconds", dwell < 0 ? -1 : dwell / 1000);
        JsonArray ps = new JsonArray();
        for (var p : MtrNetwork.platformsOf(v.dimension(), s.ref().mtrId(), 40)) { JsonObject pj = new JsonObject(); pj.addProperty("name", p.name()); JsonArray rs = new JsonArray(); p.routes().forEach(rs::add); pj.add("routes", rs); JsonArray rh = new JsonArray(); p.routeHexes().forEach(rh::add); pj.add("routeHexes", rh); ps.add(pj); }
        j.add("platforms", ps);
        var eff = io.github.alexpitcher.railwaylink.mtr.StationLanguage.of(v.dimension(), s.ref().mtrId());
        j.addProperty("language", eff.lang().code());
        var fromCountry = io.github.alexpitcher.railwaylink.mtr.StationLanguage.countryDefault(v.dimension(), s.ref().mtrId());
        if (fromCountry != null) j.addProperty("countryLanguage", fromCountry.code());
        j.addProperty("languageFrom", eff.source());   // "set" by a manager, "country" (BorderLink's own list), or "default"
        j.addProperty("canSetLanguage", ServerState.operators().canSetLanguage(v.id(), v.powerful(), s.ref()));
        // walking links to other stations, with whether this viewer may remove each
        JsonArray links = new JsonArray();
        var regs = ServerState.operators();
        var all = MtrNetwork.stations(v.dimension());
        for (var ic : regs.interchangesOf(s.ref())) {
            var other = ic.other(s.ref());
            var o = all.stream().filter(x -> x.ref().equals(other)).findFirst();
            if (o.isEmpty()) continue;   // the station is gone from MTR; the link is left to the owner to delete by id
            JsonObject lj = new JsonObject();
            lj.addProperty("id", ic.id()); lj.addProperty("hex", o.get().hexId());
            lj.addProperty("name", o.get().name()); lj.addProperty("seconds", ic.walkSeconds());
            lj.addProperty("canRemove", regs.canManageInterchange(v.id(), v.powerful(), ic));
            links.add(lj);
        }
        j.add("connections", links);
        return j;
    }

    // ---- actions -------------------------------------------------------------------------------------------------

    public static JsonObject act(Viewer v, JsonObject req) {
        try {
            String type = req.get("type").getAsString();
            return switch (type) {
                case "service" -> service(v, req);
                case "depot" -> depotOp(v, req);
                case "schedule_cancel" -> scheduleCancel(v, req);
                case "station_language" -> AdminActions.act(v, type, req);
                case "route_request_approval" -> AdminActions.act(v, type, req);
                case "dwell" -> dwell(v, req);
                case "connections" -> connections(v, req);
                case "withdraw" -> withdraw(v, req);
                case "announce", "enforce_approvals", "operator_create", "operator_edit", "operator_delete", "member_set", "member_remove", "member_leave", "agreement_grant", "agreement_revoke", "access_request", "access_approve", "access_decline", "access_withdraw", "asset_assign", "asset_unassign", "asset_adopt", "asset_adopt_all", "interchange_add", "interchange_remove" -> AdminActions.act(v, type, req);
                default -> result(false, "Unknown action " + type);
            };
        } catch (RuntimeException e) {
            return result(false, "Malformed request");
        }
    }

    /** The onward services a passenger arriving at this station can catch at its linked stations, from MTR's own predictions (nothing is estimated). */
    private static JsonObject connections(Viewer v, JsonObject req) {
        String hex = req.get("station").getAsString();
        var stations = MtrNetwork.stations(v.dimension());
        var station = stations.stream().filter(x -> x.hexId().equalsIgnoreCase(hex)).findFirst();
        if (station.isEmpty()) return result(false, "No such station in this dimension.");
        var reg = ServerState.operators();
        var links = reg.interchangesOf(station.get().ref());
        JsonArray lines = new JsonArray();
        if (!links.isEmpty()) {
            var wanted = new java.util.LinkedHashSet<Long>();
            wanted.add(station.get().ref().mtrId());
            for (var link : links) wanted.add(link.other(station.get().ref()).mtrId());
            var board = MtrNetwork.arrivalsFor(v.dimension(), wanted, 12);   // one pass: every time shares one basis
            var arrivals = board.getOrDefault(station.get().ref().mtrId(), java.util.List.of());
            for (var link : links) {
                var other = link.other(station.get().ref());
                String otherName = stations.stream().filter(x -> x.ref().equals(other)).map(MtrNetwork.StationInfo::name).findFirst().orElse(null);
                if (otherName == null) continue;
                for (var k : io.github.alexpitcher.railwaylink.core.interchange.Connections.plan(arrivals, otherName, link.walkSeconds(), board.getOrDefault(other.mtrId(), java.util.List.of())))
                    lines.add(k.from().routeName() + " (in " + k.from().arrivalSeconds() + " s), walk " + k.walkSeconds() + " s to " + otherName + ", then " + k.change().routeName() + " to " + k.change().destination() + " in " + k.change().secondsAway() + " s (wait " + k.waitSeconds() + " s)");
            }
        }
        JsonObject j = result(true, links.isEmpty() ? "That station has no walking links." : lines.size() == 0 ? "No catchable connections right now." : lines.size() + " catchable connection" + (lines.size() == 1 ? "" : "s") + ".");
        j.addProperty("station", station.get().hexId());
        j.add("connections", lines);
        return j;
    }

    private static JsonObject result(boolean ok, String message) {
        JsonObject j = new JsonObject();
        j.addProperty("ok", ok);
        j.addProperty("message", message);
        return j;
    }

    private static MtrNetwork.DepotInfo depotByHex(Viewer v, String hex) {
        for (var d : MtrNetwork.depots(v.dimension())) if (d.hexId().equalsIgnoreCase(hex)) return d;
        return null;
    }

    /** A workstation is bound to one operator: it may act only on that operator's assets (or, for hold/release, under that operator's agreements). */
    private static boolean outOfScope(Viewer v, AssetRef depot, Agreement via) {
        if (v.scope() == null) return false;
        var owner = ServerState.operators().ownerOf(depot);
        if (owner.isPresent() && owner.get().id().equals(v.scope())) return false;
        return via == null || !via.grantee().equals(v.scope());
    }

    private static JsonObject service(Viewer v, JsonObject req) {
        ServiceActions.Action act = ServiceActions.Action.valueOf(req.get("action").getAsString().toUpperCase(Locale.ROOT));
        var depot = depotByHex(v, req.get("depot").getAsString());
        if (depot == null) return result(false, "No such depot in this dimension.");
        var who = v.actor();
        var resolved = ServiceActions.resolve(act, who, depot.ref(), v.dimension(), v.scope());
        if (!resolved.allowed()) {
            if (resolved.outOfScope()) return result(false, "This workstation belongs to " + v.scope() + ".");
            ServiceActions.apply(act, who, depot.ref(), v.dimension(), -1, -1, null); // records the refusal
            return result(false, "You may not control " + depot.name() + ".");
        }
        var via = resolved.via();
        int index = req.get("index").getAsInt();
        var siding = resolveSiding(depot, req, act == ServiceActions.Action.RELEASE || act == ServiceActions.Action.REINSTATE);
        if (siding == null) return result(false, STALE);
        // A departure that is held right now is named by its siding and index alone: the hold is the one occurrence that exists under that key, and once it has
        // fallen due it is no longer in the upcoming list, so no `due` can be matched against it. Cancelling it needs no other proof of which one is meant.
        boolean cancellingAHeldDeparture = act == ServiceActions.Action.CANCEL && Holds.book().stateOf(new CancellationBook.Key(v.dimension(), siding.id(), index)) != null;
        if ((act == ServiceActions.Action.HOLD || act == ServiceActions.Action.CANCEL) && !cancellingAHeldDeparture) {
            // the click must mean the very occurrence the viewer saw, not the next repeat of the same time of day
            if (!req.has("due")) return result(false, STALE);
            long seen = req.get("due").getAsLong(), now = System.currentTimeMillis();
            var up = MtrNetwork.upcoming(v.dimension(), depot.ref().mtrId(), 500).stream().filter(u -> u.sidingId() == siding.id() && u.index() == index).findFirst().orElse(null);
            if (up == null || Math.abs(now + up.inMillis() - seen) > 45_000L) return result(false, STALE);
        }
        var res = ServiceActions.apply(act, who, depot.ref(), v.dimension(), siding.id(), index, via);
        boolean ok = switch (res) {
            case PENDING, REINSTATED, HOLD_PENDING, RELEASING, HOLD_WITHDRAWN, CANCELLED_WHILE_HELD -> true;
            default -> false;
        };
        return result(ok, describe(res));
    }

    private static String describe(ServiceControls.Result r) {
        return switch (r) {
            case PENDING -> "Cancelled: it will not run when it falls due.";
            case ALREADY_PENDING -> "Already cancelled.";
            case REINSTATED -> "Reinstated.";
            case NOT_CANCELLED -> "It was not cancelled.";
            case TOO_LATE_IN_PROGRESS -> "Too late: that departure is already being applied.";
            case HOLD_PENDING -> "Held: it waits when it falls due, until you release it.";
            case ALREADY_HELD -> "Already held.";
            case RELEASING -> "Released: it leaves late.";
            case HOLD_WITHDRAWN -> "Hold withdrawn before it fell due.";
            case ALREADY_RELEASING -> "Already released.";
            case NOT_HELD -> "It is not held.";
            case IS_CANCELLED -> "It is cancelled; reinstate it first.";
            case CANCELLED_WHILE_HELD -> "Cancelled while held: the vehicle stays parked.";
            case DENIED -> "Not permitted.";
        };
    }

    private static JsonObject depotOp(Viewer v, JsonObject req) {
        var op = OperationControls.DepotOp.valueOf(req.get("op").getAsString().toUpperCase(Locale.ROOT));
        var depot = depotByHex(v, req.get("depot").getAsString());
        if (depot == null) return result(false, "No such depot in this dimension.");
        if (outOfScope(v, depot.ref(), null)) return result(false, "This workstation belongs to " + v.scope() + ".");
        int minutes = req.has("minutes") ? req.get("minutes").getAsInt() : 0;
        if (minutes > 0) {   // later, not now: the same authority the immediate action needs, recorded server-side and run by the scheduler
            if (minutes > 24 * 60) return result(false, "Schedule at most 24 hours ahead.");
            if (!ServerState.operators().canControl(v.id(), v.powerful(), depot.ref())) {
                ServerState.operators().log(v.label(), "denied", "schedule " + op.name().toLowerCase(Locale.ROOT) + " " + depot.ref(), System.currentTimeMillis());
                return result(false, "You may not " + op.name().toLowerCase(Locale.ROOT) + " " + depot.name() + ".");
            }
            long now = System.currentTimeMillis();
            ServerState.operators().schedule(v.label(), v.id(), depot.ref(), op, now + minutes * 60_000L, now);
            return result(true, op.name().charAt(0) + op.name().substring(1).toLowerCase(Locale.ROOT) + " of " + depot.name() + " scheduled in " + minutes + " min.");
        }
        var r = OperationControls.depot(ServerState.operators(), v.label(), v.id(), v.powerful(), depot.ref(), op, System.currentTimeMillis());
        if (r != OperationControls.Result.ACCEPTED) return result(false, "You may not " + op.name().toLowerCase(Locale.ROOT) + " " + depot.name() + ".");
        Events.publish(ServiceEvent.of(switch (op) {
            case GENERATE -> ServiceEvent.Type.DEPOT_GENERATED;
            case CLEAR -> ServiceEvent.Type.DEPOT_CLEARED;
            case DEPLOY -> ServiceEvent.Type.DEPOT_DEPLOYED;
        }, ServiceEvent.Status.REQUESTED, v.dimension(), "depot:" + depot.hexId(), -1, -1, Events.ownerOf(depot.ref()), v.label(), "requested"));
        MtrNetwork.depotOperation(v.dimension(), depot.ref().mtrId(), op);
        return result(true, op.name().charAt(0) + op.name().substring(1).toLowerCase(Locale.ROOT) + " requested for " + depot.name() + ".");
    }

    private static JsonObject scheduleCancel(Viewer v, JsonObject req) {
        boolean ok = ServerState.operators().cancelScheduled(v.label(), v.id(), v.powerful(), req.get("id").getAsString(), System.currentTimeMillis());
        return result(ok, ok ? "Cancelled." : "That scheduled operation is not pending any more, or you may not cancel it.");
    }

    private static JsonObject withdraw(Viewer v, JsonObject req) {
        var depot = depotByHex(v, req.get("depot").getAsString());
        if (depot == null) return result(false, "No such depot in this dimension.");
        if (outOfScope(v, depot.ref(), null)) return result(false, "This workstation belongs to " + v.scope() + ".");
        long sid, vid;
        try { sid = Long.parseUnsignedLong(req.get("sid").getAsString(), 16); vid = Long.parseUnsignedLong(req.get("vid").getAsString(), 16); } catch (RuntimeException e) { return result(false, STALE); }
        var train = MtrNetwork.trains(v.dimension(), depot.ref().mtrId()).stream().filter(t -> t.sidingId() == sid && t.vehicleId() == vid && t.onRoute()).findFirst().orElse(null);
        if (train == null) return result(false, "That train is not running any more.");
        var r = OperationControls.withdraw(ServerState.operators(), v.label(), v.id(), v.powerful(), depot.ref(), train.sidingOrdinal(), train.departureIndex(), System.currentTimeMillis());
        if (r != OperationControls.Result.ACCEPTED) return result(false, "You may not withdraw trains of " + depot.name() + ".");
        MtrNetwork.withdrawVehicleById(v.dimension(), depot.ref().mtrId(), sid, vid, v.label(), n -> {});
        return result(true, "Withdrawing the train on " + train.route() + " from service.");
    }

    private static JsonObject dwell(Viewer v, JsonObject req) {
        String hex = req.get("station").getAsString();
        int seconds = req.get("seconds").getAsInt();
        var station = MtrNetwork.stations(v.dimension()).stream().filter(s -> s.hexId().equalsIgnoreCase(hex)).findFirst().orElse(null);
        if (station == null) return result(false, "No such station in this dimension.");
        if (v.scope() != null && !ServerState.operators().ownerOf(station.ref()).map(o -> o.id().equals(v.scope())).orElse(false)) return result(false, "This workstation belongs to " + v.scope() + ".");
        var r = OperationControls.dwell(ServerState.operators(), v.label(), v.id(), v.powerful(), station.ref(), seconds, System.currentTimeMillis());
        if (r == OperationControls.Result.INVALID) return result(false, "Dwell time must be " + OperationControls.MIN_DWELL_SECONDS + " to " + OperationControls.MAX_DWELL_SECONDS + " seconds.");
        if (r != OperationControls.Result.ACCEPTED) return result(false, "You may not change " + station.name() + ".");
        MtrNetwork.setStationDwell(v.dimension(), station.ref().mtrId(), seconds * 1000L, n -> {});
        return result(true, "Dwell time at " + station.name() + " set to " + seconds + " s.");
    }
}
