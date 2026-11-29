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

/** A glowing blaster bolt. */
public final class Bolt {
    private final BlockDisplay core, glow;
    public Vector pos, vel;
    public int age = 0;
    public boolean deflected = false, reacted = false, dead = false;

    public Bolt(Session s, Vector from, Vector velocity) {
        this.pos = from.clone();
        this.vel = velocity.clone();
        World w = s.world();
        Location at = new Location(w, pos.getX(), pos.getY(), pos.getZ());
        core = w.spawn(at, BlockDisplay.class, d -> init(s, d, Material.WHITE_CONCRETE, null));
        glow = w.spawn(at, BlockDisplay.class, d -> init(s, d, Material.ORANGE_STAINED_GLASS, Color.fromRGB(255, 150, 30)));
        orient(false);
    }

    private void init(Session s, BlockDisplay d, Material m, Color glowColor) {
        d.setBlock(m.createBlockData());
        d.setPersistent(false);
        d.setBrightness(new Display.Brightness(15, 15));
        d.setTeleportDuration(1);
        d.setShadowRadius(0);
        if (glowColor != null) { d.setGlowing(true); d.setGlowColorOverride(glowColor); }
        s.plugin().tag(d);
    }

    private void orient(boolean interpolate) {
        Vector d = vel.clone().normalize();
        Quaternionf q = new Quaternionf().rotationTo(0, 1, 0, (float) d.getX(), (float) d.getY(), (float) d.getZ());
        shape(core, q, 0.035f, 0.75f, interpolate);
        shape(glow, q, 0.085f, 0.85f, interpolate);
    }

    private static void shape(BlockDisplay disp, Quaternionf q, float w, float len, boolean interp) {
        Vector3f off = new Vector3f(-w / 2, -len / 2, -w / 2);
        new Quaternionf(q).transform(off);
        disp.setInterpolationDelay(0);
        disp.setInterpolationDuration(interp ? 1 : 0);
        disp.setTransformation(new Transformation(off, new Quaternionf(q), new Vector3f(w, len, w), new Quaternionf()));
    }

    public void redirect(Vector newVel) {
        vel = newVel;
        orient(false);
    }

    public void moveTo(Vector p) {
        pos = p;
        Location l = new Location(core.getWorld(), p.getX(), p.getY(), p.getZ());
        core.teleport(l);
        glow.teleport(l);
    }

    public void remove() {
        dead = true;
        if (core.isValid()) core.remove();
        if (glow.isValid()) glow.remove();
    }
}
