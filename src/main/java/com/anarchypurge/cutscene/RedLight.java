package com.anarchypurge.cutscene;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Light;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Fakes coloured light: blocks around the blade are swapped (client-side only, for the viewer)
 * to red-tinted versions, plus a real invisible light block that moves with the blade.
 */
public final class RedLight {
    private record Tint(Material near, Material mid) {}

    private static final Map<Material, Tint> TINTS = new HashMap<>();

    static {
        Material redConcreteStairs = Material.matchMaterial("RED_CONCRETE_STAIRS");
        Material nearStair = redConcreteStairs != null ? redConcreteStairs : Material.RED_NETHER_BRICK_STAIRS;
        TINTS.put(Material.SMOOTH_QUARTZ, new Tint(Material.RED_CONCRETE, Material.RED_TERRACOTTA));
        TINTS.put(Material.SMOOTH_QUARTZ_STAIRS, new Tint(nearStair, Material.RED_NETHER_BRICK_STAIRS));
        TINTS.put(Material.LIGHT_GRAY_CONCRETE, new Tint(Material.RED_TERRACOTTA, Material.NETHER_BRICKS));
        TINTS.put(Material.POLISHED_DEEPSLATE, new Tint(Material.RED_NETHER_BRICKS, Material.NETHER_BRICKS));
        TINTS.put(Material.POLISHED_DEEPSLATE_STAIRS, new Tint(Material.RED_NETHER_BRICK_STAIRS, Material.NETHER_BRICK_STAIRS));
        TINTS.put(Material.POLISHED_BLACKSTONE, new Tint(Material.NETHER_BRICKS, null));
        TINTS.put(Material.POLISHED_BLACKSTONE_STAIRS, new Tint(Material.NETHER_BRICK_STAIRS, null));
        TINTS.put(Material.IRON_BLOCK, new Tint(Material.RED_CONCRETE, Material.RED_TERRACOTTA));
        TINTS.put(Material.POLISHED_BLACKSTONE_BRICKS, new Tint(Material.NETHER_BRICKS, null));
        TINTS.put(Material.GRAY_CONCRETE, new Tint(Material.RED_TERRACOTTA, Material.NETHER_BRICKS));
        TINTS.put(Material.REDSTONE_LAMP, new Tint(Material.RED_TERRACOTTA, null));
    }

    private final Player viewer;
    private final World world;
    private final Map<Block, BlockData> sent = new HashMap<>();
    private Block lightBlock = null;

    public RedLight(Player viewer, World world) {
        this.viewer = viewer;
        this.world = world;
    }

    /**
     * @param center    blade middle
     * @param intensity 0..1 (0 = off)
     */
    public void update(Vector center, double intensity) {
        Map<Block, BlockData> want = new HashMap<>();
        if (intensity > 0.02) {
            double near = 2.6 * intensity, mid = 5.4 * intensity;
            int r = (int) Math.ceil(mid) + 1;
            int cx = center.getBlockX(), cy = center.getBlockY(), cz = center.getBlockZ();
            for (int x = cx - r; x <= cx + r; x++)
                for (int y = cy - r; y <= cy + r; y++)
                    for (int z = cz - r; z <= cz + r; z++) {
                        double dx = x + 0.5 - center.getX(), dy = y + 0.5 - center.getY(), dz = z + 0.5 - center.getZ();
                        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        if (d > mid) continue;
                        Block b = world.getBlockAt(x, y, z);
                        Tint t = TINTS.get(b.getType());
                        if (t == null) continue;
                        Material m = d <= near ? t.near : t.mid;
                        if (m == null) continue;
                        want.put(b, convert(b.getBlockData(), m));
                    }
        }
        // restore blocks that left the glow
        Set<Block> gone = new HashSet<>(sent.keySet());
        gone.removeAll(want.keySet());
        for (Block b : gone) viewer.sendBlockChange(b.getLocation(), b.getBlockData());
        for (Map.Entry<Block, BlockData> e : want.entrySet()) {
            BlockData prev = sent.get(e.getKey());
            if (prev == null || !prev.equals(e.getValue())) viewer.sendBlockChange(e.getKey().getLocation(), e.getValue());
        }
        sent.clear();
        sent.putAll(want);

        // real light that moves with the blade
        Block lb = intensity > 0.02 ? findAir(center) : null;
        int level = (int) Math.round(Math.min(15, 6 + 9 * intensity));
        if (lightBlock != null && (lb == null || !lb.equals(lightBlock))) {
            if (lightBlock.getType() == Material.LIGHT) lightBlock.setType(Material.AIR, false);
            lightBlock = null;
        }
        if (lb != null) {
            Light data = (Light) Material.LIGHT.createBlockData();
            data.setLevel(level);
            if (lightBlock == null || !(lightBlock.getBlockData() instanceof Light l) || l.getLevel() != level) {
                lb.setBlockData(data, false);
            }
            lightBlock = lb;
        }
    }

    private Block findAir(Vector c) {
        Block b = world.getBlockAt(c.getBlockX(), c.getBlockY(), c.getBlockZ());
        if (b.getType() == Material.AIR || b.getType() == Material.LIGHT) return b;
        Block up = b.getRelative(0, 1, 0);
        if (up.getType() == Material.AIR || up.getType() == Material.LIGHT) return up;
        return null;
    }

    private static BlockData convert(BlockData from, Material to) {
        BlockData nd = to.createBlockData();
        if (from instanceof Stairs s && nd instanceof Stairs n) {
            n.setFacing(s.getFacing());
            n.setHalf(s.getHalf());
            n.setShape(s.getShape());
        }
        return nd;
    }

    public void clear() {
        for (Block b : sent.keySet()) viewer.sendBlockChange(b.getLocation(), b.getBlockData());
        sent.clear();
        if (lightBlock != null && lightBlock.getType() == Material.LIGHT) lightBlock.setType(Material.AIR, false);
        lightBlock = null;
    }
}
