package com.anarchypurge.cutscene;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The crimson energy blade, built from block displays riding on the Warden so it follows
 * the armor stand perfectly. Also owns the two glowing visor slits.
 */
public final class Blade {
    public static final double FULL = 1.45; // blade length in blocks (before scale)

    private final Actor owner;
    private final BlockDisplay hilt, core, glow, eyeL, eyeR;
    private Double offY = null;
    public double length = 0, target = 0;
    public boolean visorOn = true;
    /** world-space blade base + tip of the current tick */
    public Vector base = new Vector(), tip = new Vector(), dir = new Vector(0, 1, 0);
    private Vector lastTip = null;

    public Blade(Actor owner) {
        this.owner = owner;
        World w = owner.stand.getWorld();
        Location at = owner.loc();
        hilt = make(w, at, Material.POLISHED_DEEPSLATE, false, null);
        core = make(w, at, Material.WHITE_CONCRETE, true, null);
        glow = make(w, at, Material.RED_STAINED_GLASS, true, Color.fromRGB(255, 20, 20));
        eyeL = make(w, at, Material.RED_CONCRETE, true, null);
        eyeR = make(w, at, Material.RED_CONCRETE, true, null);
        for (BlockDisplay d : new BlockDisplay[]{hilt, core, glow, eyeL, eyeR}) owner.stand.addPassenger(d);
    }

    private BlockDisplay make(World w, Location at, Material m, boolean bright, Color glowColor) {
        return w.spawn(at.clone(), BlockDisplay.class, d -> {
            d.setBlock(m.createBlockData());
            d.setPersistent(false);
            d.setShadowRadius(0);
            d.setShadowStrength(0);
            d.setViewRange(2.0f);
            if (bright) d.setBrightness(new Display.Brightness(15, 15));
            if (glowColor != null) { d.setGlowing(true); d.setGlowColorOverride(glowColor); }
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.0001f), new Quaternionf()));
            owner.session().plugin().tag(d);
        });
    }

    public boolean lit() { return length > 0.05; }

    /** Swing speed of the tip this tick (blocks/tick). */
    public double tipSpeed() { return lastTip == null ? 0 : lastTip.distance(tip); }

    public void tick() {
        if (offY == null) {
            // all passengers share one attach point; measure it once while the Warden stands still
            if (hilt.getVehicle() != null && owner.stand.getTicksLived() > 2)
                offY = hilt.getLocation().getY() - owner.stand.getLocation().getY();
            else return;
        }
        length += (target - length) * (target > length ? 0.45 : 0.22);
        if (Math.abs(target - length) < 0.01) length = target;

        double s = owner.scale;
        Location feet = owner.renderLoc();
        Vector mount = feet.toVector().add(new Vector(0, offY, 0));

        double[] arm = owner.shownRArm();
        Vector hand = Rig.toWorld(feet, s, Rig.limbPoint(Rig.R_PIVOT, arm, Rig.R_HAND));
        Vector d = Rig.dirToWorld(feet.getYaw(), Rig.rotZYX(arm, Rig.BLADE_DIR));
        dir = d;
        lastTip = tip.clone();
        // hilt is centred on the hand
        Vector hiltStart = hand.clone().subtract(d.clone().multiply(0.17 * s));
        base = hand.clone().add(d.clone().multiply(0.13 * s));
        double L = length * s;
        tip = base.clone().add(d.clone().multiply(Math.max(L, 0.0)));

        place(hilt, mount, hiltStart, d, 0.30 * s, 0.075 * s);
        if (L > 0.02) {
            place(core, mount, base, d, L, 0.045 * s);
            place(glow, mount, base.clone().subtract(d.clone().multiply(0.02)), d, L + 0.04, 0.10 * s);
        } else {
            hide(core, mount, hand); hide(glow, mount, hand);
        }

        // visor slits on the helmet front
        double[] hp = owner.shownHead();
        for (int i = 0; i < 2; i++) {
            BlockDisplay eye = i == 0 ? eyeL : eyeR;
            if (!visorOn) { hide(eye, mount, hand); continue; }
            double side = i == 0 ? 2.1 : -2.1;
            Vector c = Rig.toWorld(feet, s, Rig.limbPoint(Rig.HEAD_PIVOT, hp, new double[]{side, -4.4, -5.08}));
            float yawRad = (float) Math.toRadians(180.0 - feet.getYaw());
            Quaternionf q = new Quaternionf().rotationY(yawRad);
            Vector3f size = new Vector3f((float) (0.17 * s), (float) (0.035 * s), 0.012f);
            Vector3f off = new Vector3f(-size.x / 2, -size.y / 2, -size.z / 2);
            q.transform(off);
            Vector3f tr = new Vector3f((float) (c.getX() - mount.getX()), (float) (c.getY() - mount.getY()), (float) (c.getZ() - mount.getZ())).add(off);
            set(eye, new Transformation(tr, q, size, new Quaternionf()));
        }
    }

    private void place(BlockDisplay disp, Vector mount, Vector from, Vector d, double len, double width) {
        Quaternionf q = new Quaternionf().rotationTo(0, 1, 0, (float) d.getX(), (float) d.getY(), (float) d.getZ());
        Vector3f off = new Vector3f((float) (-width / 2), 0, (float) (-width / 2));
        q.transform(off);
        Vector3f tr = new Vector3f((float) (from.getX() - mount.getX()), (float) (from.getY() - mount.getY()), (float) (from.getZ() - mount.getZ())).add(off);
        set(disp, new Transformation(tr, q, new Vector3f((float) width, (float) len, (float) width), new Quaternionf()));
    }

    private void hide(BlockDisplay disp, Vector mount, Vector at) {
        Vector3f tr = new Vector3f((float) (at.getX() - mount.getX()), (float) (at.getY() - mount.getY()), (float) (at.getZ() - mount.getZ()));
        set(disp, new Transformation(tr, new Quaternionf(), new Vector3f(0.0001f), new Quaternionf()));
    }

    private static void set(BlockDisplay d, Transformation t) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(1);
        d.setTransformation(t);
    }

    /** Point along the blade, 0 = base, 1 = tip. */
    public Vector along(double f) { return base.clone().add(tip.clone().subtract(base).multiply(f)); }

    public void remove() {
        for (BlockDisplay d : new BlockDisplay[]{hilt, core, glow, eyeL, eyeR}) if (d.isValid()) d.remove();
    }
}
