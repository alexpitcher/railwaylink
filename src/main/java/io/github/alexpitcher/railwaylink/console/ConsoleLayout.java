// Adapted from BorderLink io.github.alexpitcher.console.ConsoleLayout at 0ade85ad (same owner; to be extracted into a shared consolecore library). Package renamed so both mods can load together.
package io.github.alexpitcher.railwaylink.console;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/** Geometry in sixteenths from the north-west corner of the assembly. The centre desk cell is the anchor. */
public record ConsoleLayout(BlockPos anchor, Direction facing) {
    public enum Part implements StringRepresentable {
        DL(-1,0,0), DC(0,0,0), DR(1,0,0), WL(-1,0,1), CH(0,0,1), WR(1,0,1),
        ML(-1,1,0), MC(0,1,0), MR(1,1,0);
        final int x, y, z;
        Part(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
        public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }

        public BlockPos offset(BlockPos pos, Direction facing, int sign) {
            return pos.relative(facing.getClockWise(), sign*x).above(sign*y).relative(facing, -sign*z);
        }
    }

    public BlockPos at(Part part) { return part.offset(anchor, facing, 1); }
    public float yaw() { return (facing.toYRot() + 180) % 360; }
    public Vec3 world(Vec3 local) {
        return local.subtract(24, 0, 8).scale(1.0/16).yRot((float) Math.toRadians(-yaw()))
                .add(anchor.getX()+.5, anchor.getY(), anchor.getZ()+.5);
    }
    public Vec3 local(Vec3 world) {
        return world.subtract(anchor.getX()+.5, anchor.getY(), anchor.getZ()+.5)
                .yRot((float) Math.toRadians(yaw())).scale(16).add(24, 0, 8);
    }

    private static Surface monitor(double x, double z, double dx, double dz) {
        return new Surface(new Vec3(x, 23.8, z), new Vec3(dx, 0, dz), new Vec3(0, -9.2, 0));
    }
    private static Surface key(double x) {
        return new Surface(new Vec3(x, 12.91, 13.5), new Vec3(2.4, 0, 0), new Vec3(0, 0, 2.4));
    }
    public static final List<Surface> SURFACES = List.of(
            monitor(2.54773, 9.67112, 13.59951, -5.6331), monitor(16.64, 3.94, 14.72, 0),
            monitor(31.85276, 4.03802, 13.59951, 5.6331), key(14.25), key(31.35));

    public int target(Vec3 eye, Vec3 ray) {
        Vec3 start = local(eye), direction = local(eye.add(ray)).subtract(start).normalize();
        int nearest = -1;
        double distance = 64;
        for (int i = 0; i < SURFACES.size(); i++) {
            Surface.Hit hit = SURFACES.get(i).hit(start, direction);
            if (hit != null && hit.distance() < distance) {
                distance = hit.distance();
                nearest = i;
            }
        }
        return nearest;
    }
}
