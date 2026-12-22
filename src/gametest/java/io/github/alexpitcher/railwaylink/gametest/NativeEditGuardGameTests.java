package io.github.alexpitcher.railwaylink.gametest;

import com.mojang.authlib.GameProfile;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mtr.core.data.ClientData;
import org.mtr.core.data.Depot;
import org.mtr.core.operation.DeleteDataRequest;
import org.mtr.core.operation.UpdateDataRequest;
import org.mtr.core.serializer.JsonReader;
import org.mtr.core.tool.Utilities;
import org.mtr.mapping.holder.MinecraftServer;
import org.mtr.mapping.holder.ServerPlayerEntity;
import org.mtr.mod.packet.PacketDeleteData;
import org.mtr.mod.packet.PacketUpdateData;

/**
 * Issue #6: the server-side veto on MTR's own edit packets, proven with real MTR packets sent as different players (Forge
 * fake players: real ServerPlayers, permission level 0). The same packet classes the dashboard sends are run through MTR's
 * own {@code runServer}, so this exercises the real entry point, not our wrapper.
 */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class NativeEditGuardGameTests {

    private static Depot depotNamed(TwoOperatorFixture f, String name) {
        for (Depot d : f.sim.depots) if (d.getName().equals(name)) return d;
        return null;
    }

    /** An edit request for {@code existing} (same id) carrying a new name, built the way the dashboard does: from a copy. */
    private static UpdateDataRequest rename(Depot existing, String newName) {
        var scratch = new ClientData();
        Depot copy = new Depot(new JsonReader(Utilities.getJsonObjectFromData(existing)), scratch);
        copy.setName(newName);
        return new UpdateDataRequest(scratch).addDepot(copy);
    }

    private static void send(GameTestHelper h, ServerPlayer who, org.mtr.mod.packet.PacketRequestResponseBase packet) {
        packet.runServer(new MinecraftServer(h.getLevel().getServer()), new ServerPlayerEntity(who));
    }

    /** The request the Studio's Save (and MTR's own vehicle selector) sends: a siding carrying a new list of cars. */
    private static UpdateDataRequest newCars(org.mtr.core.data.Siding existing, String vehicleId) {
        var scratch = new ClientData();
        var copy = new org.mtr.core.data.Siding(new JsonReader(Utilities.getJsonObjectFromData(existing)), scratch);
        copy.getVehicleCars().clear();
        copy.getVehicleCars().add(new org.mtr.core.data.VehicleCar(vehicleId, 10, 2, -3, 3, 0.5, 0.5));
        return new UpdateDataRequest(scratch).addSiding(copy);
    }

    private static boolean carries(org.mtr.core.data.Siding siding, String vehicleId) {
        return siding.getVehicleCars().stream().anyMatch(car -> car.getVehicleId().equals(vehicleId));
    }

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void anotherOperatorCannotChangeTheTrainOnASiding(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String op = "gs" + f.suffixDigits();
            ServerPlayer owner = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes("rl227-owner".getBytes()), "rl227_owner"));
            ServerPlayer outsider = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes("rl227-outsider".getBytes()), "rl227_outsider"));
            reg.create("test", op, "Siding owner", 0);
            reg.setMember("test", op, owner.getUUID(), Role.DISPATCHER, 0);
            reg.assign("test", op, new AssetRef(AssetRef.Kind.DEPOT, f.sim.dimension, depotNamed(f, f.alphaDepot).getId()), 0);

            send(h, outsider, new PacketUpdateData(newCars(f.alphaSiding, "rl227_outsider_car")));
            h.runAfterDelay(40, () -> {
                if (carries(f.alphaSiding, "rl227_outsider_car")) { h.fail("another operator's new train on the siding must be vetoed"); return; }
                send(h, owner, new PacketUpdateData(newCars(f.alphaSiding, "rl227_owner_car")));
                h.runAfterDelay(40, () -> {
                    if (!carries(f.alphaSiding, "rl227_owner_car")) { h.fail("the owner's new train on the siding must be applied"); return; }
                    h.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void nativeEditsAreVetoedAcrossOperatorsAndLegacyAssetsStayOpen(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var reg = ServerState.operators();
            String opa = "ga" + f.suffixDigits(), opb = "gb" + f.suffixDigits();
            ServerPlayer alice = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("rl6-alice".getBytes()), "rl6_alice"));
            ServerPlayer bob = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("rl6-bob".getBytes()), "rl6_bob"));
            ServerPlayer carol = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("rl6-carol".getBytes()), "rl6_carol"));
            Depot alpha = depotNamed(f, f.alphaDepot), beta = depotNamed(f, f.betaDepot);
            if (alpha == null || beta == null) { h.fail("fixture depots missing"); return; }
            reg.create("test", opa, "Alpha", 0);
            reg.create("test", opb, "Beta", 0);
            reg.setMember("test", opa, alice.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("test", opb, bob.getUUID(), Role.DISPATCHER, 0);
            reg.assign("test", opa, new AssetRef(AssetRef.Kind.DEPOT, f.sim.dimension, alpha.getId()), 0);
            reg.assign("test", opb, new AssetRef(AssetRef.Kind.DEPOT, f.sim.dimension, beta.getId()), 0);
            String alphaName = f.alphaDepot, hacked = "HACKED " + f.suffixDigits(), renamed = "Alpha renamed " + f.suffixDigits();
            long deniedBefore = reg.audit().stream().filter(e -> e.action().equals("denied") && e.detail().contains(opa)).count();

            // 1. Bob (Beta's operator) renames Alpha's depot: vetoed, nothing changes.
            send(h, bob, new PacketUpdateData(rename(alpha, hacked)));
            h.runAfterDelay(40, () -> {
                if (depotNamed(f, hacked) != null || depotNamed(f, alphaName) == null) { h.fail("Bob's rename of Alpha's depot must be vetoed"); return; }
                // 2. Bob tries to delete Alpha's depot: vetoed, it still exists.
                send(h, bob, new PacketDeleteData(new DeleteDataRequest().addDepotId(alpha.getId())));
                h.runAfterDelay(40, () -> {
                    if (depotNamed(f, alphaName) == null) { h.fail("Bob's delete of Alpha's depot must be vetoed"); return; }
                    // 3. Alice (Alpha's operator) renames Alpha's depot: applied.
                    send(h, alice, new PacketUpdateData(rename(alpha, renamed)));
                    h.runAfterDelay(40, () -> {
                        if (depotNamed(f, renamed) == null) { h.fail("Alice's rename of her own depot must be applied"); return; }
                        // 4. Beta's depot has no operator now (legacy/unassigned): Carol, in no operator, may still edit it.
                        reg.unassign("test", opb, new AssetRef(AssetRef.Kind.DEPOT, f.sim.dimension, beta.getId()), 1);
                        String legacy = "Beta legacy edit " + f.suffixDigits();
                        send(h, carol, new PacketUpdateData(rename(beta, legacy)));
                        h.runAfterDelay(40, () -> {
                            if (depotNamed(f, legacy) == null) { h.fail("an unassigned depot must stay editable (legacy preserved)"); return; }
                            long denied = reg.audit().stream().filter(e -> e.action().equals("denied") && e.detail().contains(opa)).count() - deniedBefore;
                            if (denied != 2) { h.fail("expected exactly the 2 vetoes in the audit log, got " + denied); return; }
                            h.succeed();
                        });
                    });
                });
            });
        });
    }

    private static org.mtr.core.data.Station stationNamed(TwoOperatorFixture f, String name) {
        for (var s : f.sim.stations) if (s.getName().equals(name)) return s;
        return null;
    }

    /** Stations belong to their station operator: another operator's dashboard edit or delete of the station is vetoed, the owner's applied. */
    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void stationEditsAreVetoedForOtherOperators(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var reg = ServerState.operators();
            String opa = "gsa" + f.suffixDigits(), opb = "gsb" + f.suffixDigits();
            ServerPlayer alice = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("rl6s-alice".getBytes()), "rl6s_alice"));
            ServerPlayer bob = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("rl6s-bob".getBytes()), "rl6s_bob"));
            var station = stationNamed(f, f.stationA);
            if (station == null) { h.fail("fixture station missing"); return; }
            reg.create("test", opa, "Alpha", 0);
            reg.create("test", opb, "Station Co", 0);
            reg.setMember("test", opa, alice.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("test", opb, bob.getUUID(), Role.DISPATCHER, 0);
            reg.assign("test", opb, new AssetRef(AssetRef.Kind.STATION, f.sim.dimension, station.getId()), 0);
            String original = f.stationA, hacked = "HACKED " + f.suffixDigits(), renamed = "Renamed " + f.suffixDigits();
            java.util.function.Function<String, UpdateDataRequest> rename = name -> {
                var scratch = new ClientData();
                var copy = new org.mtr.core.data.Station(new JsonReader(Utilities.getJsonObjectFromData(station)), scratch);
                copy.setName(name);
                return new UpdateDataRequest(scratch).addStation(copy);
            };
            send(h, alice, new PacketUpdateData(rename.apply(hacked)));
            h.runAfterDelay(40, () -> {
                if (stationNamed(f, hacked) != null || stationNamed(f, original) == null) { h.fail("Alice's rename of Station Co's station must be vetoed"); return; }
                send(h, alice, new PacketDeleteData(new DeleteDataRequest().addStationId(station.getId())));
                h.runAfterDelay(40, () -> {
                    if (stationNamed(f, original) == null) { h.fail("Alice's delete of the station must be vetoed"); return; }
                    send(h, bob, new PacketUpdateData(rename.apply(renamed)));
                    h.runAfterDelay(40, () -> {
                        if (stationNamed(f, renamed) == null) { h.fail("the station operator's own rename must be applied"); return; }
                        h.succeed();
                    });
                });
            });
        });
    }

    /** A depot created in MTR's dashboard becomes its creator's operator's; with two operators the creator is ambiguous, so it stays unassigned. */
    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void newAssetsBelongToTheirCreatorsOperatorWhenUnambiguous(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var reg = ServerState.operators();
            String op1 = "gca" + f.suffixDigits(), op2 = "gcb" + f.suffixDigits(), op3 = "gcc" + f.suffixDigits();
            ServerPlayer solo = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("rl6c-solo".getBytes()), "rl6c_solo"));
            ServerPlayer both = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("rl6c-both".getBytes()), "rl6c_both"));
            reg.create("test", op1, "One", 0); reg.create("test", op2, "Two", 0); reg.create("test", op3, "Three", 0);
            reg.setMember("test", op1, solo.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("test", op2, both.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("test", op3, both.getUUID(), Role.DISPATCHER, 0);
            java.util.function.Function<String, Depot> fresh = name -> {
                var d = new Depot(org.mtr.core.data.TransportMode.TRAIN, new ClientData());
                d.setName(name);
                d.setCorners(new org.mtr.core.data.Position(f.dx + 300, 60, 300), new org.mtr.core.data.Position(f.dx + 310, 70, 310));
                return d;
            };
            Depot mine = fresh.apply("Mine " + f.suffixDigits()), ambiguous = fresh.apply("Ambiguous " + f.suffixDigits());
            send(h, solo, new PacketUpdateData(new UpdateDataRequest(new ClientData()).addDepot(mine)));
            send(h, both, new PacketUpdateData(new UpdateDataRequest(new ClientData()).addDepot(ambiguous)));
            h.runAfterDelay(40, () -> {
                var mineRef = new AssetRef(AssetRef.Kind.DEPOT, f.sim.dimension, mine.getId());
                var ambRef = new AssetRef(AssetRef.Kind.DEPOT, f.sim.dimension, ambiguous.getId());
                if (depotNamed(f, mine.getName()) == null || depotNamed(f, ambiguous.getName()) == null) { h.fail("both new depots should exist in MTR"); return; }
                if (!reg.ownerOf(mineRef).map(o -> o.id().equals(op1)).orElse(false)) { h.fail("a depot created by a member of exactly one operator must belong to it, owner=" + reg.ownerOf(mineRef)); return; }
                if (reg.ownerOf(ambRef).isPresent()) { h.fail("an ambiguous creator must leave the depot unassigned, owner=" + reg.ownerOf(ambRef)); return; }
                h.succeed();
            });
        });
    }

    /** A route that stops at another operator's station needs that operator's platform-access agreement; revoking it closes the door again. */
    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void routesMayStopAtAnotherOperatorsStationOnlyWithAccess(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var reg = ServerState.operators();
            var admin = level.getServer().createCommandSourceStack();
            String trainOp = "gpa" + f.suffixDigits(), stationOp = "gps" + f.suffixDigits();
            ServerPlayer driver = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("rl6p-driver".getBytes()), "rl6p_driver"));
            var station = stationNamed(f, f.stationB);
            if (station == null || f.platformB == null) { h.fail("fixture station/platform missing"); return; }
            reg.create("test", trainOp, "Train Co", 0); reg.create("test", stationOp, "Station Co", 0);
            reg.setMember("test", trainOp, driver.getUUID(), Role.DISPATCHER, 0);
            reg.assign("test", stationOp, new AssetRef(AssetRef.Kind.STATION, f.sim.dimension, station.getId()), 0);
            java.util.function.Function<String, UpdateDataRequest> newRoute = name -> {
                var scratch = new ClientData();
                var r = new org.mtr.core.data.Route(org.mtr.core.data.TransportMode.TRAIN, scratch);
                r.setName(name);
                r.getRoutePlatforms().add(new org.mtr.core.data.RoutePlatformData(f.platformB.getId()));
                return new UpdateDataRequest(scratch).addRoute(r);
            };
            java.util.function.Function<String, Boolean> routeExists = name -> f.sim.routes.stream().anyMatch(r -> r.getName().equals(name));
            String denied = "Denied " + f.suffixDigits(), allowed = "Allowed " + f.suffixDigits(), afterRevoke = "AfterRevoke " + f.suffixDigits();
            String stName = "\"" + f.stationB + "\"";
            send(h, driver, new PacketUpdateData(newRoute.apply(denied)));
            h.runAfterDelay(40, () -> {
                if (routeExists.apply(denied)) { h.fail("a route stopping at another operator's station without access must be vetoed"); return; }
                if (!CommandGameTests.run(h, admin, "railwaylink agreement access " + stationOp + " " + trainOp + " " + stName).ok()) { h.fail("granting platform access failed"); return; }
                send(h, driver, new PacketUpdateData(newRoute.apply(allowed)));
                h.runAfterDelay(40, () -> {
                    if (!routeExists.apply(allowed)) { h.fail("with platform access the route must be applied"); return; }
                    var id = reg.agreements().stream().filter(a -> a.grantor().equals(stationOp)).findFirst().orElseThrow().id();
                    if (!CommandGameTests.run(h, admin, "railwaylink agreement revoke " + id).ok()) { h.fail("revoke failed"); return; }
                    send(h, driver, new PacketUpdateData(newRoute.apply(afterRevoke)));
                    h.runAfterDelay(40, () -> {
                        if (routeExists.apply(afterRevoke)) { h.fail("after revoking access the route must be vetoed again"); return; }
                        h.succeed();
                    });
                });
            });
        });
    }

    /** Track is shared infrastructure: building it claims nothing for the builder's company, and any operator may rebuild or remove it. */
    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void trackBelongsToNobodyAndAnyOperatorMayEditIt(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var reg = ServerState.operators();
            String dim = f.sim.dimension, opa = "tka" + f.suffixDigits(), opb = "tkb" + f.suffixDigits();
            ServerPlayer builder = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("rl6t-builder".getBytes()), "rl6t_builder"));
            ServerPlayer rival = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("rl6t-rival".getBytes()), "rl6t_rival"));
            reg.create("test", opa, "Track Co", 0); reg.create("test", opb, "Rival Co", 0);
            reg.setMember("test", opa, builder.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("test", opb, rival.getUUID(), Role.DISPATCHER, 0);
            long seed = 6000 + (Long.parseLong(f.suffixDigits()) % 50) * 100;
            var a = new org.mtr.core.data.Position(seed, 70, 9000);
            var b = new org.mtr.core.data.Position(seed + 40, 70, 9000);
            var rail = org.mtr.core.data.Rail.newRail(a, org.mtr.core.tool.Angle.E, b, org.mtr.core.tool.Angle.W, org.mtr.core.data.Rail.Shape.QUADRATIC, 0,
                    new org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList<>(), 80, 80, false, false, true, true, false, org.mtr.core.data.TransportMode.TRAIN);
            String hex = rail.getHexId();
            send(h, builder, new PacketUpdateData(new UpdateDataRequest(new ClientData()).addRail(rail)));
            h.runAfterDelay(90, () -> {
                if (!railExists(dim, hex)) { h.fail("the builder's rail should have been created"); return; }
                if (!reg.get(opa).orElseThrow().assets().isEmpty()) { h.fail("building track must not give the builder's company anything: " + reg.get(opa).orElseThrow().assets()); return; }
                send(h, rival, new PacketDeleteData(new DeleteDataRequest().addRailId(hex)));
                h.runAfterDelay(90, () -> {
                    if (railExists(dim, hex)) { h.fail("any operator may remove track, nobody owns it"); return; }
                    send(h, rival, new PacketUpdateData(new UpdateDataRequest(new ClientData()).addRail(rail)));
                    h.runAfterDelay(90, () -> {
                        if (!railExists(dim, hex)) { h.fail("any operator may build track"); return; }
                        send(h, builder, new PacketDeleteData(new DeleteDataRequest().addRailNodePosition(a)));
                        h.runAfterDelay(90, () -> {
                            if (railExists(dim, hex)) { h.fail("removing a node removes its track whoever built it"); return; }
                            if (!reg.get(opb).orElseThrow().assets().isEmpty()) { h.fail("and still nothing is owned: " + reg.get(opb).orElseThrow().assets()); return; }
                            h.succeed();
                        });
                    });
                });
            });
        });
    }

    private static boolean railExists(String dim, String hex) {
        var found = new java.util.concurrent.atomic.AtomicBoolean();
        var done = new java.util.concurrent.CountDownLatch(1);
        io.github.alexpitcher.railwaylink.mtr.MtrNetwork.runOnSimulator(dim, sim -> { found.set(sim.railIdMap.containsKey(hex)); done.countDown(); });
        try { done.await(10, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        return found.get();
    }
}
