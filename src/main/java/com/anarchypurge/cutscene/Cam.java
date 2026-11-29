package com.anarchypurge.cutscene;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.util.Vector;

/** Invisible camera entity the viewer spectates. Teleport interpolation keeps motion smooth. */
public final class Cam {
    public static final int SMOOTH = 2;
    public final ItemDisplay ent;
    private int restoreIn = -1;
    private final java.util.Random rnd = new java.util.Random();
    public double shake = 0;

    public Cam(CutscenePlugin plugin, Location at) {
        World w = at.getWorld();
        ent = w.spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setTeleportDuration(SMOOTH);
            d.setViewRange(0.01f);
            plugin.tag(d);
        });
    }

    /** Call one tick BEFORE a hard cut so the cut is not interpolated. */
    public void prepareCut() {
        ent.setTeleportDuration(0);
        restoreIn = 3; // prep tick -> cut tick -> restore on the tick after the cut
    }

    public void move(Vector pos, float yaw, float pitch) {
        if (restoreIn > 0 && --restoreIn == 0) ent.setTeleportDuration(SMOOTH);
        double sx = 0, sy = 0;
        float syaw = 0, spitch = 0;
        if (shake > 0.001) {
            sx = (rnd.nextDouble() - 0.5) * shake * 0.12;
            sy = (rnd.nextDouble() - 0.5) * shake * 0.12;
            syaw = (float) ((rnd.nextDouble() - 0.5) * shake * 2.5);
            spitch = (float) ((rnd.nextDouble() - 0.5) * shake * 2.5);
            shake *= 0.82;
        }
        ent.teleport(new Location(ent.getWorld(), pos.getX() + sx, pos.getY() + sy, pos.getZ(), yaw + syaw, pitch + spitch));
    }

    public void remove() { if (ent.isValid()) ent.remove(); }
}
