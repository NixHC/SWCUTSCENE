package com.anarchypurge.cutscene;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class CutscenePlugin extends JavaPlugin implements Listener {
    public static final String WORLD = "apcutscene";
    private static final UUID PACK_ID = UUID.fromString("7c1f3a52-9d0e-4a51-bb8e-a9c0d3e1f00d");

    private World world;
    private NamespacedKey tagKey, restoreKey;
    private final Map<UUID, Scene> sessions = new HashMap<>();
    private final Map<UUID, Integer> pendingScene = new HashMap<>();
    private final Map<UUID, BukkitTask> waitingForPack = new HashMap<>();
    private final Set<UUID> packLoaded = new HashSet<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        tagKey = new NamespacedKey(this, "entity");
        restoreKey = new NamespacedKey(this, "restore");
        world = Bukkit.getWorld(WORLD);
        if (world == null) {
            world = new WorldCreator(WORLD).generator(new VoidGenerator()).generateStructures(false).createWorld();
        }
        if (world != null) {
            world.setDifficulty(Difficulty.PEACEFUL);
            world.setTime(18000);
            world.setStorm(false);
            for (Entity e : world.getEntities()) if (isTagged(e)) e.remove();
        }
        getServer().getPluginManager().registerEvents(this, this);
        for (Player p : Bukkit.getOnlinePlayers()) restoreIfNeeded(p);
    }

    @Override
    public void onDisable() {
        for (Scene s : sessions.values().toArray(new Scene[0])) s.end(true);
        sessions.clear();
    }

    public World world() { return world; }

    // ------------------------------------------------------------ command
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; }
        int scene = command.getName().equalsIgnoreCase("start2") ? 2 : 1;
        if (args.length > 0 && (args[0].equalsIgnoreCase("stop") || args[0].equalsIgnoreCase("skip"))) {
            Scene s = sessions.get(p.getUniqueId());
            if (s != null) s.end(true); else msg(p, "No cutscene is playing.");
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!p.hasPermission("apcutscene.admin")) { msg(p, "No permission."); return true; }
            reloadConfig(); msg(p, "Config reloaded."); return true;
        }
        if (world == null) { msg(p, "The cutscene world failed to load. Check the console."); return true; }
        if (sessions.containsKey(p.getUniqueId()) || waitingForPack.containsKey(p.getUniqueId())) { msg(p, "The cutscene is already playing. Use /start stop to skip it."); return true; }

        boolean enabled = getConfig().getBoolean("resource-pack.enabled", true);
        boolean already = getConfig().getBoolean("resource-pack.already-sent-by-server", false);
        String url = getConfig().getString("resource-pack.url", "").trim();
        if (scene == 2 && (!enabled || (url.isEmpty() && !already))) {
            msg(p, "/start2 needs the resource pack. Set resource-pack.url in config.yml (or already-sent-by-server: true).");
            return true;
        }
        if (!enabled) { begin(p, false, scene); return true; }
        if (already || packLoaded.contains(p.getUniqueId())) { begin(p, true, scene); return true; }
        if (url.isEmpty()) {
            msg(p, "No resource pack set in config.yml, playing with vanilla looks.");
            begin(p, false, scene);
            return true;
        }
        pendingScene.put(p.getUniqueId(), scene);
        msg(p, "Loading the cutscene resource pack...");
        p.setResourcePack(PACK_ID, url, hexToBytes(getConfig().getString("resource-pack.sha1", "")), Component.text("Needed for the cutscene"), false);
        UUID id = p.getUniqueId();
        waitingForPack.put(id, Bukkit.getScheduler().runTaskLater(this, () -> {
            waitingForPack.remove(id);
            Player pl = Bukkit.getPlayer(id);
            Integer sc = pendingScene.remove(id);
            if (pl != null && sc != null && sc == 2) msg(pl, "The resource pack took too long. Try /start2 again.");
            else if (pl != null) { msg(pl, "The resource pack took too long, playing with vanilla looks."); begin(pl, false, 1); }
        }, 20L * 30));
        return true;
    }

    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent e) {
        if (!PACK_ID.equals(e.getID())) return;
        Player p = e.getPlayer();
        switch (e.getStatus()) {
            case SUCCESSFULLY_LOADED -> {
                packLoaded.add(p.getUniqueId());
                BukkitTask w = waitingForPack.remove(p.getUniqueId());
                Integer sc = pendingScene.remove(p.getUniqueId());
                if (w != null) { w.cancel(); begin(p, true, sc == null ? 1 : sc); }
            }
            case DECLINED, FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED -> {
                BukkitTask w = waitingForPack.remove(p.getUniqueId());
                Integer sc = pendingScene.remove(p.getUniqueId());
                if (w != null) {
                    w.cancel();
                    if (sc != null && sc == 2) msg(p, "The resource pack didn't load (" + e.getStatus().name().toLowerCase() + "), /start2 needs it.");
                    else { msg(p, "Resource pack not loaded (" + e.getStatus().name().toLowerCase() + "), playing with vanilla looks."); begin(p, false, 1); }
                }
            }
            default -> {}
        }
    }

    private void begin(Player p, boolean pack, int scene) {
        if (!p.isOnline() || sessions.containsKey(p.getUniqueId())) return;
        int slot = 0;
        Set<Integer> used = new HashSet<>();
        for (Scene s : sessions.values()) used.add(s.slot());
        while (used.contains(slot)) slot++;
        Scene s = scene == 2 ? new SpaceSession(this, p, slot) : new Session(this, p, slot, pack);
        sessions.put(p.getUniqueId(), s);
        try {
            s.start();
        } catch (Throwable ex) {
            getLogger().severe("Could not start cutscene: " + ex);
            ex.printStackTrace();
            s.end(true);
        }
    }

    void sceneEnded(Scene s, boolean restore) {
        sessions.remove(s.player().getUniqueId());
        Player p = s.player();
        for (Scene o : sessions.values()) { o.player().showPlayer(this, p); p.showPlayer(this, o.player()); }
        if (restore) restore(p);
    }

    // ------------------------------------------------------------ restore
    void saveRestore(Player p) {
        Location l = p.getLocation();
        String v = l.getWorld().getName() + ";" + l.getX() + ";" + l.getY() + ";" + l.getZ() + ";" + l.getYaw() + ";" + l.getPitch() + ";" + p.getGameMode().name();
        p.getPersistentDataContainer().set(restoreKey, PersistentDataType.STRING, v);
    }

    private void restore(Player p) {
        String v = p.getPersistentDataContainer().get(restoreKey, PersistentDataType.STRING);
        if (v == null) return;
        p.getPersistentDataContainer().remove(restoreKey);
        try {
            String[] a = v.split(";");
            World w = Bukkit.getWorld(a[0]);
            if (w == null) w = Bukkit.getWorlds().get(0);
            Location l = new Location(w, Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3]), Float.parseFloat(a[4]), Float.parseFloat(a[5]));
            p.setSpectatorTarget(null);
            p.teleport(l);
            p.setGameMode(GameMode.valueOf(a[6]));
        } catch (Exception ex) {
            getLogger().warning("Could not restore " + p.getName() + ": " + ex);
            p.teleport(Bukkit.getWorlds().get(0).getSpawnLocation());
            p.setGameMode(Bukkit.getDefaultGameMode());
        }
    }

    private void restoreIfNeeded(Player p) {
        if (p.getPersistentDataContainer().has(restoreKey, PersistentDataType.STRING) && !sessions.containsKey(p.getUniqueId())) restore(p);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(this, () -> { if (p.isOnline()) restoreIfNeeded(p); }, 2L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        packLoaded.remove(id);
        BukkitTask w = waitingForPack.remove(id);
        if (w != null) w.cancel();
        pendingScene.remove(id);
        Scene s = sessions.get(id);
        if (s != null) {
            s.end(false);
            restore(e.getPlayer()); // put them back before they are saved
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (!sessions.containsKey(e.getPlayer().getUniqueId())) return;
        // Attaching the camera also fires a SPECTATE teleport (inside the cutscene world) - allow that.
        // Block the spectator menu from taking the viewer anywhere else.
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE && e.getTo().getWorld() != world) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (e.getLocation().getWorld() == world && e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM
                && e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.COMMAND) e.setCancelled(true);
    }

    // ------------------------------------------------------------ helpers
    void hideOthers(Player p) {
        for (Scene o : sessions.values()) {
            if (o.player() == p) continue;
            o.player().hidePlayer(this, p);
            p.hidePlayer(this, o.player());
        }
    }

    void tag(Entity e) { e.getPersistentDataContainer().set(tagKey, PersistentDataType.BYTE, (byte) 1); }

    boolean isTagged(Entity e) { return e.getPersistentDataContainer().has(tagKey, PersistentDataType.BYTE); }

    void purgeArea(int ox, int oz) {
        for (Entity e : world.getEntities()) {
            if (!isTagged(e)) continue;
            Location l = e.getLocation();
            if (Math.abs(l.getX() - ox) < 64 && l.getZ() > oz - 16 && l.getZ() < oz + 80) e.remove();
        }
    }

    void purgeNear(Location at, double r) {
        for (Entity e : world.getEntities()) {
            if (isTagged(e) && e.getLocation().distanceSquared(at) < r * r) e.remove();
        }
    }

    private void msg(Player p, String text) {
        p.sendMessage(Component.text("[AP] ", NamedTextColor.RED).decorate(TextDecoration.BOLD)
                .append(Component.text(Fx.smallCaps(text), NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false)));
    }

    private static byte[] hexToBytes(String hex) {
        if (hex == null) return null;
        hex = hex.trim();
        if (hex.length() != 40) return null;
        byte[] out = new byte[20];
        for (int i = 0; i < 20; i++) out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    /** Empty world. */
    public static final class VoidGenerator extends ChunkGenerator {
        @Override
        public Location getFixedSpawnLocation(World world, java.util.Random random) {
            return new Location(world, 0.5, 101, -20.5);
        }
    }
}
