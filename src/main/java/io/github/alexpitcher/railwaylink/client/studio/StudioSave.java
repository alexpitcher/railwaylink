package io.github.alexpitcher.railwaylink.client.studio;

import java.util.List;
import org.mtr.core.data.Siding;
import org.mtr.core.data.VehicleCar;
import org.mtr.core.operation.UpdateDataRequest;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.mtr.mod.InitClient;
import org.mtr.mod.client.MinecraftClientData;
import org.mtr.mod.packet.PacketUpdateData;
import org.mtr.mod.resource.VehicleResource;

/**
 * Saving a formation to a siding exactly as MTR's own vehicle selector does: the same car records in the same update
 * packet, so the server applies its own rules and RailwayLink's edit guard decides who may. The client's copy of the
 * siding only changes once the server has accepted.
 */
final class StudioSave {
    private static final long TIMEOUT_NANOS = 6_000_000_000L;

    enum Result { WAITING, SAVED, REFUSED }

    private final Siding siding;
    private final ObjectArrayList<VehicleCar> wanted;
    private final long started = System.nanoTime();

    private StudioSave(Siding siding, ObjectArrayList<VehicleCar> wanted) {
        this.siding = siding;
        this.wanted = wanted;
    }

    static ObjectArrayList<VehicleCar> cars(List<VehicleResource> formation) {
        ObjectArrayList<VehicleCar> cars = new ObjectArrayList<>();
        for (VehicleResource r : formation) {
            cars.add(new VehicleCar(r.getId(), r.getLength(), r.getWidth(), r.getBogie1Position(), r.getBogie2Position(),
                    r.getCouplingPadding1(), r.getCouplingPadding2()));
        }
        return cars;
    }

    static List<String> ids(List<VehicleCar> cars) {
        return cars.stream().map(VehicleCar::getVehicleId).toList();
    }

    /** Sends the formation. Returns null, sending nothing, when MTR itself would drop some of the cars. */
    static StudioSave send(Siding siding, List<VehicleResource> formation) {
        ObjectArrayList<VehicleCar> wanted = cars(formation);
        ObjectArrayList<VehicleCar> before = new ObjectArrayList<>(siding.getVehicleCars());
        PacketUpdateData packet = null;
        // MTR writes the request out as soon as the packet is built, so the siding is changed only for that moment.
        siding.setVehicleCars(new ObjectArrayList<>(wanted));
        if (siding.getVehicleCars().size() == wanted.size()) {
            packet = new PacketUpdateData(new UpdateDataRequest(MinecraftClientData.getDashboardInstance()).addSiding(siding));
        }
        replace(siding, before);
        if (packet == null) return null;
        InitClient.REGISTRY_CLIENT.sendPacketToServer(packet);
        return new StudioSave(siding, wanted);
    }

    /** MTR applies an accepted update to its dashboard data; a refused one gets no answer at all. */
    Result poll() {
        Siding current = MinecraftClientData.getDashboardInstance().sidingIdMap.get(siding.getId());
        if (current != null && ids(current.getVehicleCars()).equals(ids(wanted))) {
            // MTR's siding screen sends its own copy back when it closes; bring that copy up to date so it cannot undo the save.
            replace(siding, wanted);
            return Result.SAVED;
        }
        return System.nanoTime() - started > TIMEOUT_NANOS ? Result.REFUSED : Result.WAITING;
    }

    private static void replace(Siding siding, List<VehicleCar> cars) {
        siding.getVehicleCars().clear();
        siding.getVehicleCars().addAll(cars);
    }
}
