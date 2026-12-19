// Adapted from BorderLink io.github.alexpitcher.console.ConsoleFocus at 0ade85ad (same owner; to be extracted into a shared consolecore library). Package renamed so both mods can load together.
package io.github.alexpitcher.railwaylink.console;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Camera and cursor share the last rendered orientation. Exiting focus reverses the same seven-tick transition. */
public final class ConsoleFocus {
    private int index = -1;
    private float start, weight, pitch, yaw;
    private boolean returning;
    private double fov;

    public int index() { return index; }
    public float pitch() { return pitch; }
    public float yaw() { return yaw; }
    public void clear() { index = -1; returning = false; weight = 0; }
    public void begin(int index, float now) {
        clear();
        this.index = index;
        start = now;
    }
    public void exit(float now) {
        if (index < 0) return;
        start = now-Math.max(0, 7-(now-start));
        returning = true;
    }
    public void aim(float now, float baseYaw, float basePitch, Vec3 target) {
        float t = Mth.clamp((now-start)/7,0,1);
        weight = t*t*(3-2*t);
        if (returning) weight = 1-weight;
        yaw = Mth.rotLerp(weight, baseYaw, (float)Math.toDegrees(Math.atan2(-target.x,target.z)));
        pitch = Mth.lerp(weight, basePitch, (float)-Math.toDegrees(Math.atan2(target.y,target.horizontalDistance())));
        if (returning && t >= 1) clear();
    }
    public double zoom(double base, double aspect) {
        double fit = Math.toDegrees(2*Math.atan(Math.max(5.8,9.5/aspect)/25));
        fov = Mth.lerp(weight,base,fit);
        return fov;
    }
    public Surface.Hit cursor(ConsoleLayout layout, Vec3 eye, double x, double y, int width, int height) {
        if (index < 0 || returning || weight < .98 || fov <= 0) return null;
        Vec3 forward = Vec3.directionFromRotation(pitch,yaw);
        Vec3 right = forward.cross(new Vec3(0,1,0)).normalize();
        double t = Math.tan(Math.toRadians(fov/2));
        Vec3 ray = forward.add(right.scale((2*x-width)/height*t)).add(right.cross(forward).scale((1-2*y/height)*t));
        Vec3 origin = layout.local(eye);
        return ConsoleLayout.SURFACES.get(index).hit(origin, layout.local(eye.add(ray)).subtract(origin));
    }
}
