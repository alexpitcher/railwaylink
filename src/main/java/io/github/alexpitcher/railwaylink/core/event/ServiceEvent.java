package io.github.alexpitcher.railwaylink.core.event;

/**
 * One thing that happened to a railway service, in the vocabulary other systems (station PA, PIDS, web portal, passenger
 * simulation, border control) consume. {@code REQUESTED} means an operator asked for it; {@code CONFIRMED} means MTR's own
 * simulation has actually done it. Systems that show passengers something must act on CONFIRMED only.
 *
 * @param subject  the asset acted on, e.g. {@code depot:1a2b} or {@code station:3c4d} (MTR ids in hex)
 * @param operator owning operator id at the time, or null
 * @param delayMillis for a released departure, how long after its scheduled time it actually started, measured from MTR's own clock; -1 when not known or not applicable
 */
public record ServiceEvent(long sequence, long timeMillis, Type type, Status status, String dimension, String subject,
                           long sidingId, int departureIndex, String operator, String actor, String detail, long delayMillis) {

    public enum Type { DEPARTURE_CANCELLED, DEPARTURE_REINSTATED, DEPARTURE_HELD, DEPARTURE_HOLD_WITHDRAWN, DEPARTURE_RELEASED, DEPARTURE_BLOCKED, TRAIN_WITHDRAWN, DEPOT_GENERATED, DEPOT_CLEARED, DEPOT_DEPLOYED, STATION_DWELL_CHANGED, AGREEMENT_EXPIRING, AGREEMENT_EXPIRED, CONTROL_EXPIRED }

    public enum Status { REQUESTED, CONFIRMED }

    /** A not-yet-numbered event; the log assigns sequence and time. */
    public static ServiceEvent of(Type type, Status status, String dimension, String subject, long sidingId, int departureIndex, String operator, String actor, String detail) {
        return new ServiceEvent(0, 0, type, status, dimension, subject, sidingId, departureIndex, operator, actor, detail, -1);
    }

    /** Like {@link #of} for an event that carries a measured delay. */
    public static ServiceEvent late(Type type, Status status, String dimension, String subject, long sidingId, int departureIndex, String operator, String actor, String detail, long delayMillis) {
        return new ServiceEvent(0, 0, type, status, dimension, subject, sidingId, departureIndex, operator, actor, detail, delayMillis);
    }

    public String toJson() {
        var o = new com.google.gson.JsonObject();
        o.addProperty("schema", 1);
        o.addProperty("sequence", sequence);
        o.addProperty("time", timeMillis);
        o.addProperty("type", type.name());
        o.addProperty("status", status.name());
        o.addProperty("dimension", dimension);
        o.addProperty("subject", subject);
        if (sidingId != -1) o.addProperty("sidingId", sidingId); // -1 means none; MTR ids are random longs, about half negative
        if (departureIndex >= 0) o.addProperty("departureIndex", departureIndex);
        if (operator != null) o.addProperty("operator", operator);
        if (actor != null) o.addProperty("actor", actor);
        if (detail != null) o.addProperty("detail", detail);
        if (delayMillis >= 0) o.addProperty("delayMillis", delayMillis);   // additive in schema 1: consumers that do not know it ignore it
        return o.toString();
    }
}
