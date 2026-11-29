package com.anarchypurge.cutscene;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.ArmorStand;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.EulerAngle;
import org.bukkit.util.Vector;

/** An armor-stand "NPC" with smoothly animated poses and a walk cycle. */
public final class Actor {
    public final ArmorStand stand;
    public final double scale;
    private final Session session;

    // world position (feet) + yaw
    public double x, y, z;
    public float yaw;
    private double lx, ly, lz;
    private float lyaw;

    // poses in degrees: current + target
    public final double[] head = new double[3], body = new double[3], rArm = new double[3], lArm = new double[3], rLeg = new double[3], lLeg = new double[3];
    public final double[] tHead = new double[3], tBody = new double[3], tRArm = new double[3], tLArm = new double[3], tRLeg = new double[3], tLLeg = new double[3];
    /** 0..1 how fast poses follow their target each tick. */
    public double armSpeed = 0.35, restSpeed = 0.25;

    public boolean swingArms = true;   // arms swing while walking
    public double walkAmp = 30;        // degrees
    private double walkPhase = 0, walkWeight = 0;
    public Runnable onStep;

    public boolean dead = false;
    private int deathTick = -1;
    private double deathDrop = 0;

    public Actor(Session session, World w, double x, double y, double z, float yaw, double scale) {
        this.session = session;
        this.x = x; this.y = y; this.z = z; this.yaw = yaw; this.scale = scale;
        Location loc = new Location(w, x, y, z, yaw, 0);
        this.stand = w.spawn(loc, ArmorStand.class, as -> {
            as.setArms(true);
            as.setBasePlate(false);
            as.setGravity(false);
            as.setInvulnerable(true);
            as.setSilent(true);
            as.setMarker(true);
            as.setPersistent(false);
            as.setCanMove(false);
            session.plugin().tag(as);
        });
        if (scale != 1.0) {
            AttributeInstance ai = stand.getAttribute(Attribute.SCALE);
            if (ai != null) ai.setBaseValue(scale);
        }
        lx = x; ly = y; lz = z; lyaw = yaw;
        apply(true);
    }

    public void equip(ItemStack helmet, ItemStack chest, ItemStack legs, ItemStack boots) {
        stand.setItem(EquipmentSlot.HEAD, helmet);
        stand.setItem(EquipmentSlot.CHEST, chest);
        stand.setItem(EquipmentSlot.LEGS, legs);
        stand.setItem(EquipmentSlot.FEET, boots);
    }

    public void hold(ItemStack item) { stand.setItem(EquipmentSlot.HAND, item); }

    public Location loc() { return new Location(stand.getWorld(), x, y, z, yaw, 0); }
    public Vector pos() { return new Vector(x, y, z); }
    public Vector chest() { return new Vector(x, y + 1.25 * scale, z); }
    public Vector headPos() { return new Vector(x, y + 1.62 * scale, z); }

    public static void set(double[] dst, double a, double b, double c) { dst[0] = a; dst[1] = b; dst[2] = c; }
    public static void set(double[] dst, double[] src) { dst[0] = src[0]; dst[1] = src[1]; dst[2] = src[2]; }

    public void snapPoses() {
        set(head, tHead); set(body, tBody); set(rArm, tRArm); set(lArm, tLArm); set(rLeg, tRLeg); set(lLeg, tLLeg);
    }

    public void face(Vector target) { yaw = Rig.yawTo(pos(), target); }

    public void lookPitch(Vector target) {
        float p = Rig.pitchTo(headPos(), target);
        tHead[0] = Math.max(-40, Math.min(40, p));
    }

    // -------- death --------
    public void die(int now, float fallYaw) {
        if (dead) return;
        dead = true;
        deathTick = now;
        yaw = fallYaw;
        swingArms = false;
        stand.setItem(EquipmentSlot.HAND, null);
    }

    /** Instantly place in the slumped "dead" pose (used during black frames). */
    public void deadNow(float fallYaw) {
        dead = true; deathTick = -1000; yaw = fallYaw; swingArms = false;
        stand.setItem(EquipmentSlot.HAND, null);
        deathDrop = 0.72 * scale;
        deadPose();
        snapPoses();
        walkWeight = 0;
    }

    private void deadPose() {
        set(tRLeg, -88, 12, 0);
        set(tLLeg, -84, -18, 0);
        set(tBody, 28, 0, 6);
        set(tHead, 48, 0, 22);
        set(tRArm, -8, 0, 12);
        set(tLArm, -14, 0, -18);
    }

    public void tick(int now) {
        // movement since last tick -> walk cycle
        double dx = x - lx, dz = z - lz;
        double dist = Math.sqrt(dx * dx + dz * dz);
        boolean moving = dist > 0.005 && !dead;
        walkWeight = Rig.lerp(walkWeight, moving ? 1 : 0, 0.25);
        double before = walkPhase;
        walkPhase += dist * (2.6 / scale);
        if (onStep != null && moving && Math.floor(before / Math.PI) != Math.floor(walkPhase / Math.PI)) onStep.run();

        if (dead && deathTick > -1000) {
            int dt = now - deathTick;
            if (dt == 0) {
                // stagger: snap back a bit
                set(tBody, -14, 0, 8); set(tHead, -25, 0, 10);
                set(tRArm, -40, 0, 30); set(tLArm, -40, 0, -30);
            } else if (dt == 4) {
                deadPose();
            }
            if (dt >= 4 && deathDrop < 0.72 * scale) deathDrop = Math.min(0.72 * scale, deathDrop + 0.09 * scale);
        }

        double sw = Math.sin(walkPhase) * walkAmp * walkWeight;
        lerpTo(head, tHead, restSpeed);
        lerpTo(body, tBody, restSpeed);
        lerpTo(rArm, tRArm, armSpeed);
        lerpTo(lArm, tLArm, swingArms ? restSpeed : armSpeed);
        lerpTo(rLeg, tRLeg, restSpeed);
        lerpTo(lLeg, tLLeg, restSpeed);

        double[] fr = rArm.clone(), fl = lArm.clone(), frl = rLeg.clone(), fll = lLeg.clone();
        if (!dead) {
            frl[0] += sw; fll[0] -= sw;
            if (swingArms) { fl[0] += sw * 0.6; }
        }
        stand.setHeadPose(e(head));
        stand.setBodyPose(e(body));
        stand.setRightArmPose(e(fr));
        stand.setLeftArmPose(e(fl));
        stand.setRightLegPose(e(frl));
        stand.setLeftLegPose(e(fll));
        apply(false);
    }

    /** Final right arm pose actually shown this tick (blade attaches to this). */
    public double[] shownRArm() { return rArm; }
    public double[] shownHead() { return head; }

    private void apply(boolean force) {
        double fy = y - deathDrop;
        if (force || Math.abs(x - lx) > 1e-4 || Math.abs(z - lz) > 1e-4 || Math.abs(fy - ly) > 1e-4 || Math.abs(yaw - lyaw) > 0.01) {
            stand.teleport(new Location(stand.getWorld(), x, fy, z, yaw, 0));
        }
        lx = x; lz = z; ly = fy; lyaw = yaw;
    }

    /** Feet location as rendered this tick (includes death drop). */
    public Location renderLoc() { return new Location(stand.getWorld(), x, y - deathDrop, z, yaw, 0); }

    private static void lerpTo(double[] cur, double[] tgt, double t) {
        for (int i = 0; i < 3; i++) cur[i] = cur[i] + (tgt[i] - cur[i]) * t;
    }

    private static EulerAngle e(double[] d) {
        return new EulerAngle(Math.toRadians(d[0]), Math.toRadians(d[1]), Math.toRadians(d[2]));
    }

    public void remove() { if (stand.isValid()) stand.remove(); }

    public Session session() { return session; }
}
