package io.github.alexpitcher.railwaylink.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTestHelper;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.mtr.core.data.*;
import org.mtr.core.operation.UpdateDataRequest;
import org.mtr.core.simulation.Simulator;
import org.mtr.core.tool.Angle;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongArrayList;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * A reusable railway for tests (issue #1): two stations (Alpha Central, Beta Terminal), each with one platform, and two
 * services that BOTH call at those platforms but are run from different depots, so a future operator registry can own one
 * each. Everything is created through MTR's own {@code update_data} on a real headless server and path generation is MTR's
 * own, so the departures are MTR's real schedule, not hand-made objects.
 *
 * <p>Layout along +x at z=0: Alpha siding (-60..-20) and Beta siding (-130..-90) in series, joined to platform A
 * (20..60), then track to platform B (120..160) and beyond. Both depots therefore run over the same platforms and track.
 *
 * <p>Test-only (it reads MTR's private simulator via {@link MtrAccess}).
 */
public final class TwoOperatorFixture {
    private static int instances;
    /** Each fixture lives 5000 blocks from the previous one and carries its own name suffix, so tests in one world never see each other's railway. */
    final int dx;
    private int instanceNo;
    String suffixDigits() { return String.valueOf(instanceNo); }

    final String alphaDepot, betaDepot, alphaRoute_, betaRoute_, stationA, stationB;
    private static final Logger LOG = LogManager.getLogger("RailwayLinkFixture");
    private static final int Y = 64, Z = 0;

    final Simulator sim;
    Platform platformA, platformB;
    Siding alphaSiding, betaSiding;
    Route alphaRoute, betaRoute;

    /** Client walkthrough only: hand over once the stations exist, without waiting for depots (MTR depot generation does not finish in the client run). */
    static volatile boolean readyWithStationsOnly;

    private TwoOperatorFixture(Simulator sim) {
        this.sim = sim;
        int n = instances++;
        instanceNo = n;
        dx = n * 5000;
        String sfx = " #" + n;
        alphaDepot = "Alpha Depot" + sfx; betaDepot = "Beta Depot" + sfx;
        alphaRoute_ = "Alpha to Beta" + sfx; betaRoute_ = "Beta Express" + sfx;
        stationA = "Alpha Central" + sfx; stationB = "Beta Terminal" + sfx;
    }

    /** Builds the railway and calls {@code ready} once both depots generated paths and have scheduled departures, or fails the test. */
    static void build(GameTestHelper h, Consumer<TwoOperatorFixture> ready) { build(Stage.of(h), ready); }

    public static void build(Stage h, Consumer<TwoOperatorFixture> ready) {
        h.after(20, () -> {
            Simulator sim = MtrAccess.overworld(h.level());
            if (sim == null) { h.fail("MTR has no simulator for the overworld; simulators=" + MtrAccess.simulators().size()); return; }
            TwoOperatorFixture f = new TwoOperatorFixture(sim);
            f.network(h);
            h.after(40, () -> f.services(h, ready));
        });
    }

    private Rail rail(int x1, int x2, int kind) {
        Position a = new Position(x1 + dx, Y, Z), b = new Position(x2 + dx, Y, Z);
        ObjectArrayList<String> styles = new ObjectArrayList<>();
        return switch (kind) {
            case 1 -> Rail.newPlatformRail(a, Angle.E, b, Angle.W, Rail.Shape.QUADRATIC, 0, styles, TransportMode.TRAIN);
            case 2 -> Rail.newSidingRail(a, Angle.E, b, Angle.W, Rail.Shape.QUADRATIC, 0, styles, TransportMode.TRAIN);
            default -> Rail.newRail(a, Angle.E, b, Angle.W, Rail.Shape.QUADRATIC, 0, styles, 80, 80, false, false, true, true, false, TransportMode.TRAIN);
        };
    }

    private void network(Stage h) {
        ClientData scratch = new ClientData();
        UpdateDataRequest req = new UpdateDataRequest(scratch);
        String[] names = {stationA, stationB};
        int[][] boxes = {{20, 60}, {120, 160}};
        for (int i = 0; i < 2; i++) {
            Station st = new Station(scratch);
            st.setName(names[i]);
            st.setCorners(new Position(boxes[i][0] - 5 + dx, Y - 2, Z - 10), new Position(boxes[i][1] + 5 + dx, Y + 6, Z + 10));
            req.addStation(st);
            req.addRail(rail(boxes[i][0], boxes[i][1], 1));
        }
        req.addRail(rail(-130, -90, 2));  // Beta siding
        req.addRail(rail(-90, -60, 0));   // Beta siding -> Alpha siding
        req.addRail(rail(-60, -20, 2));   // Alpha siding
        req.addRail(rail(-20, 20, 0));    // Alpha siding -> platform A
        req.addRail(rail(60, 120, 0));    // A -> B
        req.addRail(rail(160, 200, 0));   // beyond B
        MtrAccess.update(h.level().getServer(), h.level(), req);
    }

    private Depot depot(ClientData scratch, String name, Route route, int minX, int maxX, int perHour) {
        Depot d = new Depot(TransportMode.TRAIN, scratch);
        d.setName(name);
        d.setColor(route.getColor());
        d.setCorners(new Position(minX + dx, Y - 3, Z - 10), new Position(maxX + dx, Y + 6, Z + 10));
        d.getRouteIds().add(route.getId());
        d.setUseRealTime(false);
        for (int hour = 0; hour < 24; hour++) d.setFrequency(hour, perHour);
        return d;
    }

    private Route route(ClientData scratch, String name, int colour, List<Platform> plats) {
        Route r = new Route(TransportMode.TRAIN, scratch);
        r.setName(name);
        r.setColor(colour);
        for (Platform p : plats) r.getRoutePlatforms().add(new RoutePlatformData(p.getId()));
        return r;
    }

    private void services(Stage h, Consumer<TwoOperatorFixture> ready) {
        List<Platform> plats = new ArrayList<>();
        for (Platform p : sim.platforms) if (inMine(p.getMidPosition())) plats.add(p);
        long mySidings = sim.sidings.stream().filter(sd -> inMine(sd.getMidPosition())).count();
        if (plats.size() != 2 || mySidings != 2) {
            h.fail("expected 2 platforms and 2 sidings in this fixture; got " + plats.size() + "/" + mySidings);
            return;
        }
        plats.sort((a, b) -> Long.compare(a.getMidPosition().getX(), b.getMidPosition().getX()));
        platformA = plats.get(0);
        platformB = plats.get(1);
        ClientData scratch = new ClientData();
        Route alpha = route(scratch, alphaRoute_, 0x2255CC, plats);
        Route beta = route(scratch, betaRoute_, 0xE5484D, plats);
        UpdateDataRequest req = new UpdateDataRequest(scratch).addRoute(alpha).addRoute(beta)
                .addDepot(depot(scratch, alphaDepot, alpha, -65, -15, 12))
                .addDepot(depot(scratch, betaDepot, beta, -135, -85, 10));
        MtrAccess.update(h.level().getServer(), h.level(), req);
        h.after(40, () -> {
            sim.run(() -> {
                for (Siding sd : sim.sidings) {
                    if (!inMine(sd.getMidPosition())) continue;
                    ObjectArrayList<VehicleCar> cars = new ObjectArrayList<>();
                    cars.add(new VehicleCar("fixture_car", 20, 3, 4, 16, 0, 0));
                    sd.setVehicleCars(cars);
                    sd.setMaxVehicles(12);
                }
                Depot.generateDepotsByName(sim, alphaDepot);
                Depot.generateDepotsByName(sim, betaDepot);
            });
            poll(h, ready, 0);
        });
    }

    private boolean inMine(Position p) { return Math.abs(p.getX() - dx - 30) < 2500; }

    private void poll(Stage h, Consumer<TwoOperatorFixture> ready, int n) {
        h.after(40, () -> {
            Depot a = null, b = null;
            for (Depot d : sim.depots) { if (d.getName().equals(alphaDepot)) a = d; else if (d.getName().equals(betaDepot)) b = d; }
            boolean ok = a != null && b != null && a.getLastGeneratedStatus() == Depot.GeneratedStatus.SUCCESSFUL
                    && b.getLastGeneratedStatus() == Depot.GeneratedStatus.SUCCESSFUL;
            if (a != null && b != null) LOG.info("fixture: depot '{}' status={} path={}; '{}' status={} path={}", a.getName(), a.getLastGeneratedStatus(), a.getPath().size(), b.getName(), b.getLastGeneratedStatus(), b.getPath().size());
            if (ok) {
                for (Siding sd : sim.sidings) {
                    if (a.inArea(sd.getMidPosition())) alphaSiding = sd; else if (b.inArea(sd.getMidPosition())) betaSiding = sd;
                }
                for (Route r : sim.routes) { if (r.getName().equals(alphaRoute_)) alphaRoute = r; else if (r.getName().equals(betaRoute_)) betaRoute = r; }
                if (alphaSiding != null && betaSiding != null) LOG.info("fixture: paths alpha {} beta {}", MtrAccess.pathSizes(alphaSiding), MtrAccess.pathSizes(betaSiding));
                if (alphaSiding != null && betaSiding != null && MtrAccess.departures(alphaSiding).size() >= 3 && MtrAccess.departures(betaSiding).size() >= 3
                        // generation being SUCCESSFUL does not mean MTR has spawned the vehicles yet; tests that read the live depot need them (a slow runner got here first)
                        && io.github.alexpitcher.railwaylink.mtr.MtrNetwork.vehicleCount(sim.dimension, a.getId()) > 0
                        && io.github.alexpitcher.railwaylink.mtr.MtrNetwork.vehicleCount(sim.dimension, b.getId()) > 0) {
                    ready.accept(this);
                    return;
                }
            }
            if (readyWithStationsOnly && n >= 2) { ready.accept(this); return; }
            if (n > 25) { h.fail("depots did not reach SUCCESSFUL with scheduled departures"); return; }
            poll(h, ready, n + 1);
        });
    }

    /** Departure times (MTR millis) of one depot's siding. */
    LongArrayList departuresOf(Siding siding) { return MtrAccess.departures(siding); }
}
