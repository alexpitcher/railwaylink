// Adapted from BorderLink io.github.alexpitcher.console.Surface at 0ade85ad (same owner; to be extracted into a shared consolecore library). Package renamed so both mods can load together.
package io.github.alexpitcher.railwaylink.console;

import net.minecraft.world.phys.Vec3;

/** Physical screen or button, specified by its upper left corner and its right and down edges. */
public record Surface(Vec3 origin, Vec3 right, Vec3 down) {
    public record Hit(double x, double y, double distance) {}

    public Vec3 point(double x, double y) {
        return origin.add(right.scale(x)).add(down.scale(y));
    }

    public Hit hit(Vec3 eye, Vec3 ray) {
        Vec3 inward = right.cross(down).normalize();
        double angle = inward.dot(ray);
        if (angle <= 1e-7) return null;
        double distance = origin.subtract(eye).dot(inward) / angle;
        if (distance < 0) return null;
        Vec3 p = eye.add(ray.scale(distance)).subtract(origin);
        double x = p.dot(right) / right.lengthSqr(), y = p.dot(down) / down.lengthSqr();
        return x >= 0 && x < 1 && y >= 0 && y < 1 ? new Hit(x, y, distance) : null;
    }
}
