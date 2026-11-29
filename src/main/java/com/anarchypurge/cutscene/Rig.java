package com.anarchypurge.cutscene;

import org.bukkit.Location;
import org.bukkit.util.Vector;

/**
 * Math for armor stand models.
 * Model space is in pixels (1/16 block), y points DOWN, -z is the entity's front, +x is the entity's LEFT.
 * This mirrors the vanilla renderer: rotate Y (180 - yaw), scale(-1,-1,1), translate(0,-1.501,0).
 */
public final class Rig {
    private Rig() {}

    public static final double[] R_PIVOT = {-5, 2, 0};
    public static final double[] L_PIVOT = {5, 2, 0};
    public static final double[] HEAD_PIVOT = {0, 1, 0};
    /** Centre of the held item, in arm-local pixels (right arm). */
    public static final double[] R_HAND = {-1, 10, -2};
    public static final double[] L_HAND = {1, 10, -2};
    /** Blade direction in arm-local space (held like a sword, slightly tipped toward the fingers). */
    public static final double[] BLADE_DIR = norm(new double[]{0, 0.45, -1.0});

    /** Rotate v by Rz*Ry*Rx with angles in degrees (same order as vanilla ModelPart). */
    public static double[] rotZYX(double[] poseDeg, double[] v) {
        double ax = Math.toRadians(poseDeg[0]), ay = Math.toRadians(poseDeg[1]), az = Math.toRadians(poseDeg[2]);
        double x = v[0], y = v[1], z = v[2];
        // X
        double cy = Math.cos(ax), sy = Math.sin(ax);
        double y1 = y * cy - z * sy, z1 = y * sy + z * cy; y = y1; z = z1;
        // Y
        double c2 = Math.cos(ay), s2 = Math.sin(ay);
        double x2 = x * c2 + z * s2, z2 = -x * s2 + z * c2; x = x2; z = z2;
        // Z
        double c3 = Math.cos(az), s3 = Math.sin(az);
        double x3 = x * c3 - y * s3, y3 = x * s3 + y * c3; x = x3; y = y3;
        return new double[]{x, y, z};
    }

    /** Point in a limb's local space -> model space pixels. */
    public static double[] limbPoint(double[] pivot, double[] poseDeg, double[] local) {
        double[] r = rotZYX(poseDeg, local);
        return new double[]{pivot[0] + r[0], pivot[1] + r[1], pivot[2] + r[2]};
    }

    /** Model-space pixel point -> world position. */
    public static Vector toWorld(Location base, double scale, double[] px) {
        double x = -(px[0] / 16.0);
        double y = -(px[1] / 16.0 - 1.501);
        double z = px[2] / 16.0;
        x *= scale; y *= scale; z *= scale;
        return rotYaw(base.getYaw(), x, y, z).add(base.toVector());
    }

    /** Model-space direction -> world direction (unit). */
    public static Vector dirToWorld(float yaw, double[] d) {
        return rotYaw(yaw, -d[0], -d[1], d[2]).normalize();
    }

    private static Vector rotYaw(float yaw, double x, double y, double z) {
        double a = Math.toRadians(180.0 - yaw);
        double c = Math.cos(a), s = Math.sin(a);
        return new Vector(x * c + z * s, y, -x * s + z * c);
    }

    public static double[] norm(double[] v) {
        double l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return new double[]{v[0] / l, v[1] / l, v[2] / l};
    }

    /** Yaw (degrees, Minecraft convention) that looks from a to b. */
    public static float yawTo(Vector from, Vector to) {
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    public static float pitchTo(Vector from, Vector to) {
        double dx = to.getX() - from.getX(), dy = to.getY() - from.getY(), dz = to.getZ() - from.getZ();
        return (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
    }

    public static double lerp(double a, double b, double t) { return a + (b - a) * t; }

    public static double ease(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    public static float lerpAngle(float a, float b, double t) {
        float d = ((b - a) % 360f + 540f) % 360f - 180f;
        return (float) (a + d * t);
    }
}
