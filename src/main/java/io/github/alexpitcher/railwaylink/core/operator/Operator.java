package io.github.alexpitcher.railwaylink.core.operator;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Mutable state of one operator; only {@link OperatorRegistry} changes it. */
public final class Operator {
    final String id;
    /** Never reused, unlike the id an administrator can type again after deleting an operator. Everything that must not outlive an operator keys on this. */
    final String uid;
    String name;
    /** Map colour as RGB; -1 means "not chosen", and a stable colour is derived from the uid. */
    int colour = -1;
    /** Optional BorderLink country id this operator belongs to; "" when none. Only a label: BorderLink is never required. */
    String country = "";
    final Map<UUID, Role> members = new LinkedHashMap<>();
    final Set<AssetRef> assets = new LinkedHashSet<>();

    Operator(String id, String name) { this(id, name, UUID.randomUUID().toString()); }

    Operator(String id, String name, String uid) { this.id = id; this.name = name; this.uid = uid; }

    public String uid() { return uid; }

    public String id() { return id; }
    public String name() { return name; }
    public String country() { return country; }
    /** The colour this operator is drawn in on maps: the chosen one, else a stable pick from a fixed palette. */
    public int colour() { return colour >= 0 ? colour : PALETTE[Math.floorMod(uid.hashCode(), PALETTE.length)]; }
    public static final int[] PALETTE = {0xE5484D, 0x4FA3FF, 0x46C46E, 0xF5A524, 0xA974FF, 0x2EC4B6, 0xFF7AB6, 0x9AA5B1};
    public Map<UUID, Role> members() { return Map.copyOf(members); }
    public Set<AssetRef> assets() { return Set.copyOf(assets); }
}
