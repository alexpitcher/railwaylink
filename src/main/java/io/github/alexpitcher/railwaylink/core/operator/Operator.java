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
    final Map<UUID, Role> members = new LinkedHashMap<>();
    final Set<AssetRef> assets = new LinkedHashSet<>();

    Operator(String id, String name) { this(id, name, UUID.randomUUID().toString()); }

    Operator(String id, String name, String uid) { this.id = id; this.name = name; this.uid = uid; }

    public String uid() { return uid; }

    public String id() { return id; }
    public String name() { return name; }
    public Map<UUID, Role> members() { return Map.copyOf(members); }
    public Set<AssetRef> assets() { return Set.copyOf(assets); }
}
