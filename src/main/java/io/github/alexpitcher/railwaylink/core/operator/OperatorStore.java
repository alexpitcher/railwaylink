package io.github.alexpitcher.railwaylink.core.operator;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.platform.SafeFileIo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reads and writes an {@link OperatorRegistry} as JSON with crash-safe replacement. */
public final class OperatorStore {
    public static final int VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private OperatorStore() {}

    public static void save(Path file, OperatorRegistry registry) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        JsonArray ops = new JsonArray();
        for (Operator op : registry.all()) {
            JsonObject o = new JsonObject();
            o.addProperty("id", op.id());
            o.addProperty("name", op.name());
            o.addProperty("uid", op.uid());
            if (op.colour >= 0) o.addProperty("colour", op.colour);
            if (!op.country.isEmpty()) o.addProperty("country", op.country);
            JsonObject members = new JsonObject();
            op.members().forEach((u, r) -> members.addProperty(u.toString(), r.name()));
            o.add("members", members);
            JsonArray assets = new JsonArray();
            for (AssetRef a : op.assets()) {
                JsonObject j = new JsonObject();
                j.addProperty("kind", a.kind().name());
                j.addProperty("dimension", a.dimension());
                j.addProperty("mtrId", a.mtrId());
                assets.add(j);
            }
            o.add("assets", assets);
            ops.add(o);
        }
        root.add("operators", ops);
        JsonArray agreements = new JsonArray();
        for (Agreement a : registry.agreements()) {
            JsonObject j = new JsonObject();
            j.addProperty("id", a.id());
            j.addProperty("agreementKind", a.kind().name());
            j.addProperty("grantor", a.grantor());
            j.addProperty("grantee", a.grantee());
            j.addProperty("kind", a.station().kind().name());
            j.addProperty("dimension", a.station().dimension());
            j.addProperty("mtrId", a.station().mtrId());
            j.addProperty("expires", a.expiresMillis());
            j.addProperty("revoked", a.revoked());
            j.addProperty("created", a.createdMillis());
            agreements.add(j);
        }
        root.add("agreements", agreements);
        root.addProperty("agreementCounter", registry.agreementCounter());
        JsonArray rqs = new JsonArray();
        for (AccessRequest q : registry.requests()) {
            JsonObject j = new JsonObject();
            j.addProperty("id", q.id()); j.addProperty("agreementKind", q.kind().name()); j.addProperty("requester", q.requester()); j.addProperty("owner", q.owner());
            j.addProperty("kind", q.target().kind().name()); j.addProperty("dimension", q.target().dimension()); j.addProperty("mtrId", q.target().mtrId());
            j.addProperty("hours", q.hours()); j.addProperty("created", q.createdMillis());
            rqs.add(j);
        }
        root.add("requests", rqs);
        root.addProperty("requestCounter", registry.requestCounter());
        root.addProperty("scheduledCounter", registry.scheduledCounter());
        root.addProperty("interchangeCounter", registry.interchangeCounter());
        JsonArray ics = new JsonArray();
        for (Interchange i : registry.interchanges()) {
            JsonObject j = new JsonObject();
            j.addProperty("id", i.id());
            j.addProperty("dimension", i.a().dimension());
            j.addProperty("a", i.a().mtrId());
            j.addProperty("b", i.b().mtrId());
            j.addProperty("walk", i.walkSeconds());
            ics.add(j);
        }
        root.add("interchanges", ics);
        JsonArray langs = new JsonArray();
        for (var e : registry.languages().entrySet()) {
            JsonObject j = new JsonObject();
            j.addProperty("dimension", e.getKey().dimension()); j.addProperty("station", e.getKey().mtrId()); j.addProperty("lang", e.getValue());
            langs.add(j);
        }
        root.add("languages", langs);
        JsonArray sched = new JsonArray();
        for (ScheduledOp s : registry.scheduledHistory()) {
            JsonObject j = new JsonObject();
            j.addProperty("id", s.id());
            j.addProperty("kind", s.depot().kind().name());
            j.addProperty("dimension", s.depot().dimension());
            j.addProperty("mtrId", s.depot().mtrId());
            j.addProperty("op", s.op().name());
            j.addProperty("runAt", s.runAtMillis());
            if (s.operator() != null) j.addProperty("operator", s.operator());
            if (s.operatorUid() != null) j.addProperty("operatorUid", s.operatorUid());
            if (s.creator() != null) j.addProperty("creator", s.creator().toString());
            j.addProperty("staff", s.creatorWasStaff());
            j.addProperty("status", s.status().name());
            if (s.result() != null) j.addProperty("result", s.result());
            j.addProperty("createdBy", s.createdBy());
            sched.add(j);
        }
        root.add("scheduled", sched);
        JsonArray audit = new JsonArray();
        for (AuditEntry e : registry.audit()) {
            JsonObject j = new JsonObject();
            j.addProperty("t", e.timeMillis());
            j.addProperty("actor", e.actor());
            j.addProperty("action", e.action());
            j.addProperty("detail", e.detail());
            audit.add(j);
        }
        root.add("audit", audit);
        byte[] bytes = GSON.toJson(root).getBytes(StandardCharsets.UTF_8);
        SafeFileIo.writeAtomic(file, bytes, OperatorStore::isValid);
    }

    /** Loads the registry; a missing file gives an empty one. A damaged file falls back to the backup. */
    public static OperatorRegistry load(Path file) {
        OperatorRegistry reg = new OperatorRegistry();
        var read = SafeFileIo.readValid(file, OperatorStore::isValid);
        if (read.isEmpty()) return reg;
        JsonObject root = JsonParser.parseString(new String(read.get().data(), StandardCharsets.UTF_8)).getAsJsonObject();
        for (var el : root.getAsJsonArray("operators")) {
            JsonObject o = el.getAsJsonObject();
            Operator op = o.has("uid") ? new Operator(o.get("id").getAsString(), o.get("name").getAsString(), o.get("uid").getAsString()) : new Operator(o.get("id").getAsString(), o.get("name").getAsString());
            if (o.has("colour")) op.colour = o.get("colour").getAsInt();
            if (o.has("country")) op.country = o.get("country").getAsString();
            for (Map.Entry<String, com.google.gson.JsonElement> m : o.getAsJsonObject("members").entrySet()) {
                op.members.put(UUID.fromString(m.getKey()), Role.valueOf(m.getValue().getAsString()));
            }
            for (var a : o.getAsJsonArray("assets")) {
                JsonObject j = a.getAsJsonObject();
                if (j.get("kind").getAsString().equals("RAIL")) continue;   // track is shared infrastructure now; ownership saved by an older version is dropped
                op.assets.add(new AssetRef(AssetRef.Kind.valueOf(j.get("kind").getAsString()), j.get("dimension").getAsString(), j.get("mtrId").getAsLong()));
            }
            reg.restore(op);
        }
        List<AuditEntry> audit = new ArrayList<>();
        for (var el : root.getAsJsonArray("audit")) {
            JsonObject j = el.getAsJsonObject();
            audit.add(new AuditEntry(j.get("t").getAsLong(), j.get("actor").getAsString(), j.get("action").getAsString(), j.get("detail").getAsString()));
        }
        reg.restoreAudit(audit);
        List<Agreement> agreements = new ArrayList<>();
        if (root.has("agreements")) for (var el : root.getAsJsonArray("agreements")) {
            JsonObject j = el.getAsJsonObject();
            if (j.has("agreementKind") && j.get("agreementKind").getAsString().equals("TRACK_ACCESS")) continue;   // no longer a thing: nobody owns track
            agreements.add(new Agreement(j.get("id").getAsString(), j.has("agreementKind") ? Agreement.Kind.valueOf(j.get("agreementKind").getAsString()) : Agreement.Kind.HOLD, j.get("grantor").getAsString(), j.get("grantee").getAsString(),
                    new AssetRef(AssetRef.Kind.valueOf(j.get("kind").getAsString()), j.get("dimension").getAsString(), j.get("mtrId").getAsLong()),
                    j.get("expires").getAsLong(), j.get("revoked").getAsBoolean(), j.get("created").getAsLong()));
        }
        reg.restoreAgreements(agreements, root.has("agreementCounter") ? root.get("agreementCounter").getAsInt() : agreements.size());
        List<AccessRequest> rq = new ArrayList<>();
        if (root.has("requests")) for (var el : root.getAsJsonArray("requests")) {
            JsonObject j = el.getAsJsonObject();
            if (j.get("agreementKind").getAsString().equals("TRACK_ACCESS")) continue;
            rq.add(new AccessRequest(j.get("id").getAsString(), Agreement.Kind.valueOf(j.get("agreementKind").getAsString()), j.get("requester").getAsString(), j.get("owner").getAsString(),
                    new AssetRef(AssetRef.Kind.valueOf(j.get("kind").getAsString()), j.get("dimension").getAsString(), j.get("mtrId").getAsLong()), j.get("hours").getAsInt(), j.get("created").getAsLong()));
        }
        reg.restoreRequests(rq, root.has("requestCounter") ? root.get("requestCounter").getAsInt() : rq.size());
        List<ScheduledOp> sched = new ArrayList<>();
        if (root.has("scheduled")) for (var el : root.getAsJsonArray("scheduled")) {
            JsonObject j = el.getAsJsonObject();
            sched.add(new ScheduledOp(j.get("id").getAsString(), new AssetRef(AssetRef.Kind.valueOf(j.get("kind").getAsString()), j.get("dimension").getAsString(), j.get("mtrId").getAsLong()),
                    io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp.valueOf(j.get("op").getAsString()), j.get("runAt").getAsLong(), j.has("operator") ? j.get("operator").getAsString() : null,
                    j.has("operatorUid") ? j.get("operatorUid").getAsString() : null, j.get("createdBy").getAsString(), j.has("creator") ? java.util.UUID.fromString(j.get("creator").getAsString()) : null,
                    j.has("staff") && j.get("staff").getAsBoolean(), j.has("status") ? ScheduledOp.Status.valueOf(j.get("status").getAsString()) : ScheduledOp.Status.PENDING, j.has("result") ? j.get("result").getAsString() : null));
        }
        reg.restoreScheduled(sched, root.has("scheduledCounter") ? root.get("scheduledCounter").getAsInt() : sched.size());
        List<Interchange> ics = new ArrayList<>();
        if (root.has("interchanges")) for (var el : root.getAsJsonArray("interchanges")) {
            JsonObject j = el.getAsJsonObject();
            String dim = j.get("dimension").getAsString();
            ics.add(new Interchange(j.get("id").getAsString(), new AssetRef(AssetRef.Kind.STATION, dim, j.get("a").getAsLong()), new AssetRef(AssetRef.Kind.STATION, dim, j.get("b").getAsLong()), j.get("walk").getAsInt()));
        }
        var langs = new java.util.HashMap<AssetRef, String>();
        if (root.has("languages")) for (var el : root.getAsJsonArray("languages")) {
            JsonObject j = el.getAsJsonObject();
            langs.put(new AssetRef(AssetRef.Kind.STATION, j.get("dimension").getAsString(), j.get("station").getAsLong()), j.get("lang").getAsString());
        }
        reg.restoreLanguages(langs);
        reg.restoreInterchanges(ics, root.has("interchangeCounter") ? root.get("interchangeCounter").getAsInt() : ics.size());
        return reg;
    }

    /** Whether the bytes are a complete file we can read back; used to decide what is worth keeping as the backup. */
    static boolean isValid(byte[] bytes) {
        try {
            JsonObject root = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            return root.has("version") && root.get("version").getAsInt() <= VERSION && root.has("operators") && root.has("audit");
        } catch (RuntimeException e) {
            return false;
        }
    }
}
