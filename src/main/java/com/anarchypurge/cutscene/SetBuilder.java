package com.anarchypurge.cutscene;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.type.Stairs;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds the corridor set. Coordinates: dx = -4..4 across, dy = -1 (floor) .. 5 (ceiling), dz along the hall.
 * Corridor interior dz 0..47, end wall dz -1, jammed blast door dz 48, lit room behind it dz 49..51, cap dz 52.
 */
public final class SetBuilder {
    public static final int LEN = 48;
    public static final int DOOR = 48;

    public final World w;
    public final int ox, oy, oz;
    public final List<Block> lamps = new ArrayList<>();
    public final List<Block> doorGap = new ArrayList<>();
    public final List<Block> flickerLamps = new ArrayList<>();

    public SetBuilder(World w, int ox, int oy, int oz) {
        this.w = w; this.ox = ox; this.oy = oy; this.oz = oz;
    }

    private Block b(int dx, int dy, int dz) { return w.getBlockAt(ox + dx, oy + dy, oz + dz); }

    private void set(int dx, int dy, int dz, Material m) { b(dx, dy, dz).setBlockData(m.createBlockData(), false); }

    private void set(int dx, int dy, int dz, BlockData d) { b(dx, dy, dz).setBlockData(d, false); }

    private static boolean interior(int dx, int dy) {
        int a = Math.abs(dx);
        return (dy >= 0 && dy <= 3 && a <= 3) || (dy == 4 && a <= 2);
    }

    private Stairs stairs(Material m, int dx, boolean top) {
        Stairs s = (Stairs) m.createBlockData();
        s.setFacing(dx < 0 ? BlockFace.WEST : BlockFace.EAST);
        s.setHalf(top ? Bisected.Half.TOP : Bisected.Half.BOTTOM);
        s.setShape(Stairs.Shape.STRAIGHT);
        return s;
    }

    public void build() {
        lamps.clear(); doorGap.clear(); flickerLamps.clear();
        // clear a box around the set first (removes anything left from an old run)
        for (int dz = -3; dz <= 54; dz++)
            for (int dy = -2; dy <= 7; dy++)
                for (int dx = -6; dx <= 6; dx++)
                    if (!b(dx, dy, dz).getType().isAir()) set(dx, dy, dz, Material.AIR);

        for (int dz = -1; dz <= 52; dz++) {
            boolean cap = dz == -1 || dz == 52;
            boolean room = dz >= 49 && dz <= 51;
            boolean rib = !room && dz >= 2 && dz <= 46 && dz % 4 == 0;
            for (int dx = -4; dx <= 4; dx++) {
                int a = Math.abs(dx);
                for (int dy = -1; dy <= 5; dy++) {
                    if (cap) { set(dx, dy, dz, dz == -1 ? Material.POLISHED_BLACKSTONE : Material.WHITE_CONCRETE); continue; }
                    if (room) { buildRoom(dx, dy, dz); continue; }
                    if (dz == DOOR) { buildDoor(dx, dy, dz); continue; }

                    if (interior(dx, dy)) {
                        // chamfered corners of the octagonal profile
                        if (dy == 0 && a == 3) { set(dx, dy, dz, stairs(rib ? Material.POLISHED_BLACKSTONE_STAIRS : Material.POLISHED_DEEPSLATE_STAIRS, dx, false)); continue; }
                        if (rib && a == 3) { set(dx, dy, dz, Material.POLISHED_BLACKSTONE); continue; }
                        if (rib && dy == 4 && a == 2) { set(dx, dy, dz, stairs(Material.POLISHED_BLACKSTONE_STAIRS, dx, true)); continue; }
                        set(dx, dy, dz, Material.AIR);
                        continue;
                    }
                    // shell
                    if (dy == 4 && a == 3) { set(dx, dy, dz, stairs(rib ? Material.POLISHED_BLACKSTONE_STAIRS : Material.SMOOTH_QUARTZ_STAIRS, dx, true)); continue; }
                    if (dy == -1) { set(dx, dy, dz, rib ? Material.POLISHED_BLACKSTONE : Material.POLISHED_DEEPSLATE); continue; }
                    if (rib) { set(dx, dy, dz, Material.POLISHED_BLACKSTONE); continue; }
                    if (dy == 5 && dx == 0 && dz % 8 == 6) {
                        Lightable lamp = (Lightable) Material.REDSTONE_LAMP.createBlockData();
                        lamp.setLit(true);
                        set(dx, dy, dz, lamp);
                        lamps.add(b(dx, dy, dz));
                        continue;
                    }
                    if (a == 4 && dy == 1) { set(dx, dy, dz, Material.LIGHT_GRAY_CONCRETE); continue; }
                    if (a == 4 && dy == 2 && dz % 4 == 2) { set(dx, dy, dz, Material.GRAY_CONCRETE); continue; }
                    set(dx, dy, dz, Material.SMOOTH_QUARTZ);
                }
            }
        }
        // lamps sorted far end first (they die toward the soldiers)
        lamps.sort((p, q) -> Integer.compare(p.getZ(), q.getZ()));
        for (Block l : lamps) if (l.getZ() - oz == 22 || l.getZ() - oz == 38) flickerLamps.add(l);
    }

    private void buildDoor(int dx, int dy, int dz) {
        int a = Math.abs(dx);
        if (!interior(dx, dy) || dy == -1) { set(dx, dy, dz, Material.POLISHED_BLACKSTONE_BRICKS); return; }
        if (dx == 0 && dy <= 2) { set(dx, dy, dz, Material.AIR); doorGap.add(b(dx, dy, dz)); return; }
        if (a == 3 || dy == 4) { set(dx, dy, dz, Material.POLISHED_BLACKSTONE_BRICKS); return; }
        set(dx, dy, dz, Material.IRON_BLOCK);
    }

    private void buildRoom(int dx, int dy, int dz) {
        if (interior(dx, dy) && dy >= 0) { set(dx, dy, dz, Material.AIR); return; }
        if (dy == 5 || (dy == -1 && dz == 50)) { set(dx, dy, dz, Material.SEA_LANTERN); return; }
        set(dx, dy, dz, Material.WHITE_CONCRETE);
    }

    public void closeDoor(int step) {
        // step 0 = top cell, 2 = bottom cell
        doorGap.sort((p, q) -> Integer.compare(q.getY(), p.getY()));
        if (step >= 0 && step < doorGap.size()) doorGap.get(step).setBlockData(Material.IRON_BLOCK.createBlockData(), false);
    }

    public void setLamp(Block lamp, boolean on) {
        if (lamp.getType() != Material.REDSTONE_LAMP) return;
        Lightable l = (Lightable) lamp.getBlockData();
        if (l.isLit() == on) return;
        l.setLit(on);
        lamp.setBlockData(l, false);
    }

    /** chunks this set touches */
    public int[][] chunks() {
        int minCx = (ox - 8) >> 4, maxCx = (ox + 8) >> 4, minCz = (oz - 4) >> 4, maxCz = (oz + 56) >> 4;
        List<int[]> l = new ArrayList<>();
        for (int x = minCx; x <= maxCx; x++) for (int z = minCz; z <= maxCz; z++) l.add(new int[]{x, z});
        return l.toArray(new int[0][]);
    }
}
