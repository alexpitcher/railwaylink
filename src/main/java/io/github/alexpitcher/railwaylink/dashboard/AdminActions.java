package io.github.alexpitcher.railwaylink.dashboard;

import io.github.alexpitcher.railwaylink.core.operator.Agreement;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.Result;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Establishing and managing the railway world from the administration block: create or delete a company, manage its staff, assign or release
 * existing MTR depots and stations. Same registry, checks and audit trail as the commands; the viewer's authority is decided on the server
 * ({@code Viewer.serverAdmin}, scope) and never read from the request.
 */
public final class AdminActions {
    /** Resolves player names for staff management. Installed by the server glue; tests install their own. */
    public interface Players {
        Optional<UUID> uuidOf(String name);
        String nameOf(UUID id);
    }

    private static volatile Players players = new Players() {
        public Optional<UUID> uuidOf(String name) { return Optional.empty(); }
        public String nameOf(UUID id) { return id.toString(); }
    };

    private AdminActions() {}

    public static void players(Players p) { players = p; }

    public static String nameOf(UUID id) { return players.nameOf(id); }

    private static JsonObject result(boolean ok, String message) {
        JsonObject j = new JsonObject();
        j.addProperty("ok", ok);
        j.addProperty("message", message);
        return j;
    }

    /** The unscoped administration block only: a bound workstation is a dispatch console, not the place to build the company. */
    private static String refusal(DashboardService.Viewer v, boolean adminOnly, String operator) {
        if (v.scope() != null) return "This workstation is for dispatching. Use a Railway Administration block to manage companies.";
        var reg = ServerState.operators();
        if (adminOnly ? !v.powerful() : !reg.canManage(v.id(), v.powerful(), operator)) {
            return adminOnly ? "Only a server administrator can do that." : "Only an administrator of " + operator + " can do that.";
        }
        return null;
    }

    /** Claiming for a company: its administrator, or a server admin in admin view. */
    private static String claimRefusal(DashboardService.Viewer v, String operator) {
        if (v.scope() != null) return "This workstation is for dispatching. Use a Railway Administration block to manage companies.";
        if (!ServerState.operators().canManage(v.id(), v.powerful(), operator)) return "Only an administrator of " + operator + " can claim for it.";
        return null;
    }

    /** Tests install their own. */
    public static final java.util.concurrent.atomic.AtomicReference<java.util.function.Supplier<net.minecraft.server.MinecraftServer>> SERVER = new java.util.concurrent.atomic.AtomicReference<>(net.minecraftforge.server.ServerLifecycleHooks::getCurrentServer);

    /** The BorderLink country with this id, when BorderLink is present. */
    static java.util.Optional<io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.Country> country(String id) {
        var dir = io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.directory();
        if (id == null || id.isEmpty() || !dir.available()) return java.util.Optional.empty();
        return dir.all(SERVER.get().get()).stream().filter(c -> c.id().equals(id)).findFirst();
    }

    /** May this viewer put a company in (or move it to) this BorderLink country? "" (no country) is the server administrator's alone to set. */
    /**
     * Who may found a company: a server admin; anyone when BorderLink is absent (unclaimed space is open to all); with BorderLink, an administrator of
     * at least one country, who must found it in that country.
     */
    static boolean mayFound(DashboardService.Viewer v) {
        if (v.id() == null) return false;
        if (v.powerful()) return true;
        var dir = io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.directory();
        return !dir.available() || !v.countries().isEmpty();
    }

    private static String countryRefusal(DashboardService.Viewer v, String country) {
        if (country.isEmpty()) return v.powerful() ? null : "Only a server administrator can remove a company's country.";
        if (country(country).isEmpty()) return "BorderLink has no country " + country + ".";
        if (!v.powerful() && !v.countries().contains(country)) return "You do not administer " + country + " in BorderLink.";
        return null;
    }

    /** What the form may offer: whether BorderLink is present, and the countries this viewer may put a company in. */
    static JsonObject borderlink(DashboardService.Viewer v) {
        var dir = io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.directory();
        JsonObject j = new JsonObject();
        j.addProperty("available", dir.available());
        JsonArray cs = new JsonArray();
        if (dir.available()) for (var c : dir.all(SERVER.get().get())) {
            if (!v.powerful() && !v.countries().contains(c.id())) continue;
            JsonObject o = new JsonObject(); o.addProperty("id", c.id()); o.addProperty("name", c.name()); o.addProperty("colour", c.colour()); cs.add(o);
        }
        j.add("countries", cs);
        JsonArray bs = new JsonArray();
        if (dir.available()) {
            var names = new java.util.HashMap<String, String>(); var cols = new java.util.HashMap<String, Integer>();
            for (var c : dir.all(SERVER.get().get())) { names.put(c.id(), c.name()); cols.put(c.id(), c.colour()); }
            String mcDim = v.dimension().replace('/', ':');
            for (var b : dir.borders(SERVER.get().get(), mcDim, 512)) {
                JsonObject o = new JsonObject();
                o.addProperty("country", b.country()); o.addProperty("name", names.getOrDefault(b.country(), b.country())); o.addProperty("colour", cols.getOrDefault(b.country(), 0x888888));
                o.addProperty("minX", b.minX()); o.addProperty("minZ", b.minZ()); o.addProperty("maxX", b.maxX()); o.addProperty("maxZ", b.maxZ());
                bs.add(o);
            }
        }
        j.add("borders", bs);
        return j;
    }

    public static JsonObject act(DashboardService.Viewer v, String type, JsonObject req) {
        var reg = ServerState.operators();
        long now = System.currentTimeMillis();
        String actor = v.label();
        String touched = req.has("operator") ? str(req, "operator") : req.has("grantor") ? str(req, "grantor") : req.has("id") ? str(req, "id") : "";
        if (v.powerful() && !touched.isEmpty() && reg.get(touched).map(o -> !o.members().containsKey(v.id())).orElse(false)) actor += " (as server admin)";
        switch (type) {
            case "operator_create" -> {
                String country = req.has("country") ? str(req, "country") : "";
                String bad = v.scope() != null ? refusal(v, true, null) : null;
                if (bad == null && !mayFound(v)) bad = "You can found a company only in a country you administer in BorderLink.";
                if (bad == null && !v.powerful() && country.isEmpty() && io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.directory().available()) bad = "Choose the BorderLink country this company is founded in.";
                if (bad == null && !country.isEmpty()) bad = countryRefusal(v, country);
                if (bad != null) return result(false, bad);
                String id = str(req, "id"), name = str(req, "name");
                Result r = reg.create(actor, id, name, now);
                if (r == Result.OK && req.has("colour")) reg.edit(actor, id, name, req.get("colour").getAsInt(), now);
                if (r == Result.OK && !country.isEmpty()) reg.setCountry(actor, id, country, now);
                if (r == Result.INVALID_ID) return result(false, "The id must be 2-24 characters: lowercase letters, digits, - or _. The name cannot be empty.");
                if (r == Result.ALREADY_EXISTS) return result(false, "An operator called " + id + " already exists.");
                if (v.id() != null) reg.setMember(actor, id, v.id(), Role.ADMIN, now); // the creator runs it; they can still add others
                return result(true, "Founded " + name + ". Now claim what it runs on the map.");
            }
            case "operator_delete" -> {
                String id = str(req, "operator");
                String bad = refusal(v, false, id);   // the company's own administrators (and a server admin in admin view)
                if (bad != null) return result(false, bad);
                return result(reg.delete(actor, id, now) == Result.OK, reg.get(id).isEmpty() ? "Deleted " + id + "; its assets are unowned again." : "No such operator.");
            }
            case "operator_edit" -> {
                String id = str(req, "operator");
                if (reg.get(id).isEmpty()) return result(false, "No such operator.");
                String bad = refusal(v, false, id);
                if (bad != null) return result(false, bad);
                if (req.has("country")) { String cb = countryRefusal(v, str(req, "country")); if (cb != null) return result(false, cb); }
                Result r = reg.edit(actor, id, str(req, "name"), req.has("colour") ? req.get("colour").getAsInt() : -1, now);
                if (r == Result.OK && req.has("country")) reg.setCountry(actor, id, str(req, "country"), now);
                return result(r == Result.OK, message(r, "Saved " + id + "."));
            }
            case "member_set", "member_remove" -> {
                String id = str(req, "operator");
                if (reg.get(id).isEmpty()) return result(false, "No such operator.");
                String bad = refusal(v, false, id);
                if (bad != null) return result(false, bad);
                // A row action names the member by the id the dashboard was sent, never by a display name that could resolve to someone else.
                // Only adding a new person goes by name; changing or removing needs someone already on the staff.
                java.util.Optional<java.util.UUID> uuid;
                String name;
                if (req.has("uid")) {
                    try { uuid = java.util.Optional.of(java.util.UUID.fromString(str(req, "uid"))); } catch (IllegalArgumentException e) { return result(false, "That person could not be identified."); }
                    if (!reg.get(id).get().members().containsKey(uuid.get())) return result(false, "That person is not on the staff of " + id + ".");
                    name = nameOf(uuid.get());
                } else {
                    name = str(req, "player");
                    uuid = players.uuidOf(name);
                    if (uuid.isEmpty()) return result(false, "No player called " + name + " is known to this server.");
                }
                if (type.equals("member_remove")) { Result rr = reg.removeMember(actor, id, uuid.get(), now); return result(rr == Result.OK, message(rr, "Removed " + name + " from " + id + ".")); }
                Role role;
                try { role = Role.valueOf(str(req, "role").toUpperCase(Locale.ROOT)); } catch (IllegalArgumentException e) { return result(false, "Role must be admin or dispatcher."); }
                Result r = reg.setMember(actor, id, uuid.get(), role, now);
                return result(r == Result.OK, message(r, name + " is now " + role.name().toLowerCase(Locale.ROOT) + " of " + id + "."));
            }
            case "member_leave" -> {
                // A member may always leave, without being an administrator; the only thing that stops them is being the last one.
                String id = str(req, "operator");
                var op = reg.get(id);
                if (op.isEmpty()) return result(false, "No such operator.");
                if (v.scope() != null) return result(false, "This workstation is for dispatching. Use a Railway Administration block to manage companies.");
                if (v.id() == null || !op.get().members().containsKey(v.id())) return result(false, "You are not on the staff of " + op.get().name() + ".");
                Result r = reg.removeMember(actor, id, v.id(), now);
                return result(r == Result.OK, r == Result.LAST_ADMIN ? "You are the last administrator of " + op.get().name() + ". Give another member administrator rights first, or delete the company."
                        : message(r, "You left " + op.get().name() + "."));
            }
            case "announce" -> {
                // the server-wide switch for telling every player about confirmed cancellations, holds and late departures; staff notices are unaffected
                if (!v.serverAdmin()) return result(false, "Only a server administrator may change public announcements.");
                boolean on = req.has("on") && req.get("on").getAsBoolean();
                io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.PUBLIC_ANNOUNCEMENTS.set(on);
                io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.SPEC.save();
                reg.log(actor, "announce", on ? "public announcements on" : "public announcements off", now);
                return result(true, "Public announcements are " + (on ? "on" : "off") + ". Operator staff always get operational notices.");
            }
            case "asset_assign", "asset_unassign" -> {
                String id = str(req, "operator");
                if (reg.get(id).isEmpty()) return result(false, "No such operator.");
                // Taking an existing asset into a company, or releasing it, is the administrator's decision, as with /railwaylink operator assign.
                String bad = type.equals("asset_assign") ? claimRefusal(v, id) : refusal(v, false, id);
                if (bad != null) return result(false, bad);
                AssetRef ref = assetOf(v, str(req, "kind"), str(req, "hex"));
                if (ref == null) return result(false, "No such depot or station in this dimension.");
                if (type.equals("asset_assign")) { String why = new Claims(v).refusal(ref); if (why != null) return result(false, why); }
                Result r = type.equals("asset_assign") ? reg.assign(actor, id, ref, now) : reg.unassign(actor, id, ref, now);
                return result(r == Result.OK, message(r, (type.equals("asset_assign") ? "Claimed for " : "Released from ") + reg.get(id).map(o -> o.name()).orElse(id) + "."));
            }
            case "asset_adopt", "asset_adopt_all" -> {
                // One decision instead of many clicks: a route with the depots and stations it needs, or everything still unassigned here.
                String id = str(req, "operator");
                var op = reg.get(id);
                if (op.isEmpty()) return result(false, "No such operator.");
                String bad = claimRefusal(v, id);
                if (bad != null) return result(false, bad);
                java.util.LinkedHashSet<AssetRef> refs = new java.util.LinkedHashSet<>();
                if (type.equals("asset_adopt")) {
                    AssetRef route = assetOf(v, "route", str(req, "hex"));
                    if (route == null) return result(false, "No such route in this dimension.");
                    String whyNot = new Claims(v).refusal(route);
                    if (whyNot != null) return result(false, whyNot);
                    refs.add(route);
                    refs.addAll(MtrNetwork.relatedToRoute(v.dimension(), route.mtrId()));
                } else {
                    for (var d : MtrNetwork.depots(v.dimension())) refs.add(d.ref());
                    for (var s : MtrNetwork.stations(v.dimension())) refs.add(s.ref());
                    for (var r : MtrNetwork.routes(v.dimension())) refs.add(r.ref());
                }
                int taken = 0;
                var claims = new Claims(v);
                var skipped = new java.util.LinkedHashMap<String, Integer>();   // why each item was left alone, so a partial claim is not reported as complete
                for (AssetRef ref : refs) {
                    String why = claims.refusal(ref);
                    boolean dry = req.has("dryRun") && req.get("dryRun").getAsBoolean();   // a preview: say what would happen, change nothing
                    if (why == null && (dry || reg.assign(actor, id, ref, now) == Result.OK)) taken++;
                    else if (why != null && type.equals("asset_adopt")) skipped.merge(why, 1, Integer::sum);   // a route's own dependencies; "everything" skips what is simply not available
                }
                int left = skipped.values().stream().mapToInt(Integer::intValue).sum();
                String tail = left == 0 ? "" : " Skipped " + left + ": " + skipped.entrySet().stream().limit(3).map(e -> e.getKey() + (e.getValue() > 1 ? " (" + e.getValue() + ")" : "")).collect(java.util.stream.Collectors.joining("; ")) + ".";
                boolean preview = req.has("dryRun") && req.get("dryRun").getAsBoolean();
                return result(taken > 0, taken == 0 ? "Nothing unclaimed to take." + tail : (preview ? "This claims " : "Claimed ") + taken + " item" + (taken == 1 ? "" : "s") + " for " + op.get().name() + "." + tail);
            }
            case "enforce_approvals" -> {
                if (!v.serverAdmin()) return result(false, "Only a server administrator may change whether approvals are enforced.");
                boolean on = req.has("on") && req.get("on").getAsBoolean();
                io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.ENFORCE_APPROVALS.set(on);
                io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.SPEC.save();
                reg.log(actor, "enforce", on ? "country approvals enforced" : "country approvals not enforced", now);
                return result(true, on ? "International routes now wait for every country's approval." : "Approvals are shown but no longer stop departures.");
            }
            case "route_request_approval" -> {
                AssetRef route = assetOf(v, "route", str(req, "a"));
                if (route == null) return result(false, "Choose a route in this dimension.");
                if (!reg.canControl(v.id(), v.powerful(), route)) return result(false, "Only the company that runs this route (or a server admin) can ask for its approvals.");
                var src = io.github.alexpitcher.railwaylink.compat.BorderLinkApprovals.source();
                if (!src.available()) return result(false, "BorderLink is not installed, or is too old to hold approvals.");
                var required = new RouteScope(v.dimension()).requiredCountries(route.mtrId());
                if (required == null) return result(false, "Only a fully known international route has countries to ask. This route is domestic, or part of it lies outside every country.");
                var asked = src.request(SERVER.get().get(), RouteScope.serviceId(v.dimension(), route.mtrId()), required, actor);
                reg.log(actor, "approval", "requested approvals for " + route + " from " + required.size() + " countries", now);
                if (!asked.complete()) return result(false, "Not every country could be asked (" + (asked.unknown().size() + asked.notStored().size()) + " were not). The route is not approved.");
                return result(true, asked.changed() == 0 ? "Every country has already been asked or has answered." : "Asked " + required.size() + " countries. Their administrators answer in BorderLink.");
            }
            case "station_language" -> {
                AssetRef st = assetOf(v, "station", str(req, "a"));
                if (st == null) return result(false, "Choose a station in this dimension.");
                String code = str(req, "lang");
                if (code.equals("auto")) {
                    boolean ok = reg.setLanguage(actor, v.id(), v.powerful(), st, null, now);
                    return result(ok, ok ? "This station's announcements now follow its country's language." : "Only an administrator of the company that owns this station (or a server admin) can set its language.");
                }
                var lang = io.github.alexpitcher.railwaylink.core.announce.Lang.of(code);
                if (!lang.code().equals(code)) return result(false, "That language is not available.");
                boolean ok = reg.setLanguage(actor, v.id(), v.powerful(), st, lang.code(), now);
                return result(ok, ok ? "Announcements at this station are now in " + lang.label() + "." : "Only an administrator of the company that owns this station (or a server admin) can set its language.");
            }
            case "interchange_add" -> {
                AssetRef a = assetOf(v, "station", str(req, "a")), b = assetOf(v, "station", str(req, "b"));
                if (a == null || b == null) return result(false, "Choose two stations in this dimension.");
                int seconds = req.has("seconds") ? req.get("seconds").getAsInt() : 60;
                var r = reg.addInterchange(actor, v.id(), v.powerful(), a, b, seconds, now);
                return result(r == OperatorRegistry.InterchangeResult.OK, switch (r) {
                    case OK -> "Walking link added.";
                    case DENIED -> "Only an administrator of a company that owns one of those stations (or a server admin) can link them.";
                    case DUPLICATE -> "Those stations are already linked; remove the link first to change the walking time.";
                    case BAD_WALK_TIME -> "Walking time must be " + OperatorRegistry.MIN_WALK_SECONDS + " to " + OperatorRegistry.MAX_WALK_SECONDS + " seconds.";
                    default -> "A link joins two different stations in the same dimension.";
                });
            }
            case "interchange_remove" -> {
                var r = reg.removeInterchangeById(actor, v.id(), v.powerful(), str(req, "id"), now);
                return result(r == OperatorRegistry.InterchangeResult.OK, switch (r) {
                    case OK -> "Walking link removed.";
                    case DENIED -> "Only an administrator of a company that owns one of its stations (or a server admin) can remove that link.";
                    default -> "No such link.";
                });
            }
            case "agreement_grant" -> {
                String grantor = str(req, "grantor"), grantee = str(req, "grantee"), kind = str(req, "kind");
                if (reg.get(grantor).isEmpty() || reg.get(grantee).isEmpty()) return result(false, "No such operator.");
                String bad = refusal(v, false, grantor);
                if (bad != null) return result(false, bad);
                int hours = req.has("hours") ? req.get("hours").getAsInt() : 0;
                if (hours < 0 || hours > 24 * 365) return result(false, "Hours must be between 0 (until revoked) and 8760.");
                long expires = hours == 0 ? 0 : now + hours * 3_600_000L;
                AssetRef station = assetOf(v, "station", str(req, "station"));
                if (station == null) return result(false, "Choose a station in this dimension.");
                var g = switch (kind) {
                    case "hold" -> reg.grantHold(actor, grantor, grantee, station, expires, now);
                    case "platform" -> reg.grantPlatformAccess(actor, grantor, grantee, station, expires, now);
                    default -> null;
                };
                if (g == null) return result(false, "Kind must be hold or platform.");
                return switch (g.result()) {
                    case OK -> result(true, "Agreement " + g.id() + " created" + (hours == 0 ? ", until revoked." : " for " + hours + " hours."));
                    case SAME_OPERATOR -> result(false, "An agreement needs two different companies.");
                    case STATION_NOT_OWNED_BY_GRANTEE -> result(false, "For a hold agreement the station must belong to " + grantee + ".");
                    case STATION_NOT_OWNED_BY_GRANTOR -> result(false, "The station must belong to " + grantor + ".");
                    default -> result(false, "Could not create the agreement: " + g.result());
                };
            }
            case "access_request" -> {
                String requester = str(req, "requester"), kind = str(req, "kind");
                if (reg.get(requester).isEmpty()) return result(false, "No such operator.");
                String bad = refusal(v, false, requester);
                if (bad != null) return result(false, bad);
                int hours = req.has("hours") ? req.get("hours").getAsInt() : 720;
                if (hours < 0 || hours > 24 * 365) return result(false, "Hours must be between 0 (until revoked) and 8760.");
                AssetRef station = null; String owner;
                if (kind.equals("platform")) {
                    station = assetOf(v, "station", str(req, "station"));
                    if (station == null) return result(false, "Choose a station in this dimension.");
                    var so = reg.ownerOf(station);
                    if (so.isEmpty()) return result(false, "Nobody owns that station, so it is open to everyone.");
                    owner = so.get().id();
                } else return result(false, "Kind must be platform.");
                var r = reg.requestAccess(actor, requester, owner, Agreement.Kind.PLATFORM_ACCESS, station, v.dimension(), hours, now);
                String ownerName = reg.get(owner).map(o -> o.name()).orElse(owner);
                return switch (r.result()) {
                    case OK -> result(true, "Asked " + ownerName + " for station access. They will see it under Access.");
                    case ALREADY_PENDING -> result(false, "You already asked " + ownerName + " for that. It is waiting for their answer.");
                    case ALREADY_ACTIVE -> result(false, "You already have that access.");
                    case SAME_OPERATOR -> result(false, "Your own assets never need access.");
                    default -> result(false, "Could not ask: " + r.result());
                };
            }
            case "access_approve", "access_decline" -> {
                String id = str(req, "id");
                var rq = reg.requests().stream().filter(x -> x.id().equals(id)).findFirst().orElse(null);
                if (rq == null) return result(false, "No such request. It may have been answered already.");
                if (!rq.target().dimension().equals(v.dimension())) return result(false, "That request is for " + rq.target().dimension() + ". Answer it from there.");
                String bad = refusal(v, false, rq.owner());
                if (bad != null) return result(false, bad);
                if (type.equals("access_decline")) { reg.closeRequest(actor, id, true, now); return result(true, "Declined."); }
                int hours = req.has("hours") ? req.get("hours").getAsInt() : -1;
                if (hours > 24 * 365) return result(false, "Hours must be between 0 (until revoked) and 8760.");
                var g = reg.approveRequest(actor, id, hours, now);
                return g.result() == io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.GrantResult.OK ? result(true, "Approved. " + reg.get(rq.requester()).map(o -> o.name()).orElse(rq.requester()) + " now has access.")
                        : result(false, "Could not approve: " + g.result());
            }
            case "access_withdraw" -> {
                String id = str(req, "id");
                var rq = reg.requests().stream().filter(x -> x.id().equals(id)).findFirst().orElse(null);
                if (rq == null) return result(false, "No such request.");
                if (!rq.target().dimension().equals(v.dimension())) return result(false, "That request is for " + rq.target().dimension() + ". Answer it from there.");
                String bad = refusal(v, false, rq.requester());
                if (bad != null) return result(false, bad);
                reg.closeRequest(actor, id, false, now);
                return result(true, "Withdrawn.");
            }
            case "agreement_revoke" -> {
                String id = str(req, "id");
                var ag = reg.agreements().stream().filter(a -> a.id().equals(id)).findFirst().orElse(null);
                if (ag == null) return result(false, "No such agreement.");
                String bad = refusal(v, false, ag.grantor());
                if (bad != null) return result(false, bad);
                var r = reg.revokeAgreement(actor, id, now);
                return result(r == io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.GrantResult.OK, r == io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.GrantResult.OK ? "Revoked " + id + "." : "Already revoked.");
            }
            default -> { return result(false, "Unknown action " + type); }
        }
    }

    public static boolean handles(String type) { return type.startsWith("operator_") || type.startsWith("member_") || type.startsWith("asset_") || type.startsWith("agreement_"); }


    private static String message(Result r, String ok) {
        return switch (r) {
            case OK -> ok;
            case UNKNOWN_OPERATOR -> "No such operator.";
            case UNKNOWN_MEMBER -> "That player is not on the staff.";
            case ALREADY_EXISTS -> "That already exists.";
            case INVALID_ID -> "Invalid id.";
            case ASSET_OWNED_BY_OTHER -> "Another operator already owns that.";
            case NOT_ASSIGNED -> "That is not assigned to this operator.";
            case LAST_ADMIN -> "An operator must keep at least one administrator.";
        };
    }

    private static String str(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString().trim() : ""; }

    private static AssetRef assetOf(DashboardService.Viewer v, String kind, String hex) {
        if (kind.equals("depot")) for (var d : MtrNetwork.depots(v.dimension())) if (d.hexId().equalsIgnoreCase(hex)) return d.ref();
        if (kind.equals("station")) for (var s : MtrNetwork.stations(v.dimension())) if (s.hexId().equalsIgnoreCase(hex)) return s.ref();
        if (kind.equals("route")) for (var r : MtrNetwork.routes(v.dimension())) if (r.hexId().equalsIgnoreCase(hex)) return r.ref();
        return null;
    }

    /** What the unscoped administrator needs in the snapshot: unowned depots and stations of this dimension, and each operator's staff. */
    public static JsonObject unassigned(DashboardService.Viewer v) {
        var claims = new Claims(v);
        JsonObject out = new JsonObject();
        JsonArray ds = new JsonArray(), ss = new JsonArray(), rs = new JsonArray();
        for (var r : MtrNetwork.routes(v.dimension())) if (claims.refusal(r.ref()) == null) { JsonObject j = new JsonObject(); j.addProperty("hex", r.hexId()); j.addProperty("name", r.name()); rs.add(j); }
        for (var d : MtrNetwork.depots(v.dimension())) if (claims.refusal(d.ref()) == null) { JsonObject j = new JsonObject(); j.addProperty("hex", d.hexId()); j.addProperty("name", d.name()); ds.add(j); }
        for (var s : MtrNetwork.stations(v.dimension())) if (claims.refusal(s.ref()) == null) { JsonObject j = new JsonObject(); j.addProperty("hex", s.hexId()); j.addProperty("name", s.name()); JsonArray ps = new JsonArray(); for (var p : MtrNetwork.platformsOf(v.dimension(), s.ref().mtrId(), 40)) { JsonObject pj = new JsonObject(); pj.addProperty("name", p.name()); JsonArray prs = new JsonArray(); p.routes().forEach(prs::add); pj.add("routes", prs); ps.add(pj); } j.add("platforms", ps); ss.add(j); }
        out.add("depots", ds);
        out.add("stations", ss);
        out.add("routes", rs);
        return out;
    }
}
