package com.anarchypurge.cutscene;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.components.EquippableComponent;
import org.bukkit.NamespacedKey;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/** One playback of the cutscene for one player. All timings are in ticks (20 per second). */
public final class Session implements Scene {
    public static final int END = 880;

    // ---- Warden arm poses (x, y, z degrees), solved so the blade points where we want ----
    static final double[] W_IDLE = {14, 15, 13}, W_WINDUP = {-141, -9, -17}, W_SLASH = {4, -47, -2},
            W_BLOCK_L = {-94, -2, 20}, W_BLOCK_R = {-92, 3, -19}, W_BLOCK_H = {-44, -66, 5},
            W_RAISE = {-97, 1, 1}, W_BACK_START = {-176, 74, 9}, W_BACK_END = {-25, 60, 1};
    // ---- trooper poses ----
    static final double[] AIM_R = {-88, -8, 0}, AIM_L = {-82, 38, 0}, LOW_R = {-38, -10, 0}, LOW_L = {-46, 32, 0},
            POUND_UP = {-125, 0, 8}, POUND_DOWN = {-72, 0, 4}, PRESS_L = {-100, 0, -8},
            REACH_R = {-86, 4, 0}, REACH_L = {-80, -6, 0}, COWER_R = {-135, -25, 25}, COWER_L = {-135, 25, -25};

    private final CutscenePlugin plugin;
    public final Player player;
    private final int slot;
    private final World w;
    private final SetBuilder set;
    private final Fx fx;
    private final boolean pack;
    private final Random rnd = new Random();

    private Cam cam;
    private RedLight red;
    private Actor warden;
    private Blade blade;
    private final Actor[] s = new Actor[7];
    private final int[] nextFire = new int[7];
    private final List<Bolt> bolts = new ArrayList<>();
    private final List<org.bukkit.entity.Entity> props = new ArrayList<>();
    private ItemDisplay shard;
    private BukkitTask task;
    private int t = -30;
    private boolean ended = false;

    // warden control
    private double wtx, wtz, wSpeed = 0;
    private int blockHold = -1, strikeAt = -1, humNext = 0, sweepCd = 0;
    private Actor strikeVictim;
    private double redIntensity = 0, redTarget = 0;

    public Session(CutscenePlugin plugin, Player player, int slot, boolean pack) {
        this.plugin = plugin;
        this.player = player;
        this.slot = slot;
        this.pack = pack;
        this.w = plugin.world();
        this.set = new SetBuilder(w, slot * 512, 100, 0);
        this.fx = new Fx(player, w, pack);
    }

    public CutscenePlugin plugin() { return plugin; }
    public World world() { return w; }
    @Override public int slot() { return slot; }
    @Override public Player player() { return player; }

    /** Set-relative coordinates (x across, y up from the floor, z along the hall) -> world. */
    private Vector at(double x, double y, double z) { return new Vector(set.ox + 0.5 + x, set.oy + y, set.oz + z); }

    // ======================================================================================
    @Override
    public void start() {
        for (int[] c : set.chunks()) w.setChunkForceLoaded(c[0], c[1], true);
        plugin.purgeArea(set.ox, set.oz);
        set.build();
        w.setTime(18000);
        red = new RedLight(player, w);

        Vector camStart = at(0, 2.7, 22);
        cam = new Cam(plugin, new Location(w, camStart.getX(), camStart.getY(), camStart.getZ(), 0, 8));

        // troopers
        double[][] sp = {{-0.75, 47.15, 0}, {0.8, 47.2, 0}, {-1.9, 42.6, 180}, {1.9, 42.4, 180}, {0.2, 41.2, 180}, {-1.9, 33.3, 180}, {1.9, 29.2, 180}};
        for (int i = 0; i < 7; i++) {
            Vector p = at(sp[i][0], 0, sp[i][1]);
            Actor a = new Actor(this, w, p.getX(), p.getY(), p.getZ(), (float) sp[i][2], 1.0);
            a.equip(armor(Material.LEATHER_HELMET, EquipmentSlot.HEAD, "trooper", Color.fromRGB(0x6B6F66)),
                    armor(Material.LEATHER_CHESTPLATE, EquipmentSlot.CHEST, "trooper", Color.fromRGB(0x4A4E47)),
                    armor(Material.LEATHER_LEGGINGS, EquipmentSlot.LEGS, "trooper", Color.fromRGB(0x353833)),
                    armor(Material.LEATHER_BOOTS, EquipmentSlot.FEET, "trooper", Color.fromRGB(0x1D1F1C)));
            a.hold(blaster());
            a.walkAmp = 34;
            if (i >= 2) { Actor.set(a.tRArm, AIM_R); Actor.set(a.tLArm, AIM_L); a.swingArms = false; }
            else { Actor.set(a.tRArm, i == 0 ? REACH_R : POUND_DOWN); Actor.set(a.tLArm, i == 0 ? REACH_L : PRESS_L); a.swingArms = false; }
            a.snapPoses();
            s[i] = a;
            nextFire[i] = 9999;
        }

        // viewer
        plugin.saveRestore(player);
        player.teleport(cam.ent.getLocation());
        player.setGameMode(GameMode.SPECTATOR);
        plugin.hideOthers(player);
        fx.overlay(Fx.BLACK, 0);

        task = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            try { tick(); } catch (Throwable ex) {
                plugin.getLogger().severe("Cutscene error at tick " + t + ": " + ex);
                ex.printStackTrace();
                end(true);
            }
        }, 1L, 1L);
    }

    // ======================================================================================
    private void tick() {
        if (ended) return;
        if (!player.isOnline()) { end(false); return; }
        if (player.getGameMode() != GameMode.SPECTATOR) { end(true); return; }
        if (t >= -24 && cam.ent.isValid() && player.getSpectatorTarget() != cam.ent) {
            if (player.getWorld() != w || player.getLocation().distanceSquared(cam.ent.getLocation()) > 4) player.teleport(cam.ent.getLocation());
            player.setSpectatorTarget(cam.ent);
        }

        script();
        actors();
        bolts();
        lighting();
        camera();
        fx.tick();

        t++;
        if (t > END) end(true);
    }

    // ---------------------------------------------------------------- the script
    private void script() {
        // ---------- opening: alarm, jammed door ----------
        if (t == 0) fx.overlay(Fx.VIGNETTE, 25);
        if (t >= 0 && t < 160 && t % 10 == 0) fx.sound(at(0, 3, 40), "minecraft:block.note_block.bit", 0.45f, (t / 10) % 2 == 0 ? 0.53f : 0.6f);
        if (t >= 0 && t < 300 && t % 80 == 0) fx.sound("minecraft:block.portal.ambient", 0.12f, 0.5f);
        if (t == 10) fx.line("trooper", "open the door! open it!");
        if (t >= 0 && t < 92 && t % 12 == 0) Actor.set(s[1].tRArm, POUND_UP);
        if (t >= 0 && t < 92 && t % 12 == 5) {
            Actor.set(s[1].tRArm, POUND_DOWN);
            fx.sound(at(0.8, 1.6, 47.9), "minecraft:entity.zombie.attack_iron_door", 0.7f, 0.85f + rnd.nextFloat() * 0.1f);
        }
        if (t >= 0 && t < 160) flicker();
        if (t >= 0 && t < 160 && t % 30 == 0) for (int i = 2; i < 7; i++) {
            s[i].tHead[1] = rnd.nextInt(50) - 25;
            boolean low = rnd.nextInt(3) == 0;
            Actor.set(s[i].tRArm, low ? LOW_R : AIM_R); Actor.set(s[i].tLArm, low ? LOW_L : AIM_L);
        }
        if (t == 70) fx.line("trooper", "it's jammed... take the shard. take it!");
        if (t == 92) { Actor.set(s[1].tRArm, -60, 0, 0); s[1].tHead[1] = -30; }
        if (t == 96) spawnShard();
        if (t >= 96 && t <= 130) moveShard();
        if (t == 122) fx.line("behind the door", "got it! go, go!");

        // ---------- the lights die ----------
        if (t == 160) {
            fx.sound("minecraft:block.beacon.deactivate", 1f, 0.5f);
            fx.sound("minecraft:block.conduit.deactivate", 0.8f, 0.5f);
            for (Block l : set.flickerLamps) set.setLamp(l, true);
        }
        for (int i = 0; i < set.lamps.size(); i++) {
            if (t == 166 + i * 6) {
                Block l = set.lamps.get(i);
                set.setLamp(l, false);
                Vector lp = new Vector(l.getX() + 0.5, l.getY() - 0.1, l.getZ() + 0.5);
                fx.sound(lp, "minecraft:block.lever.click", 0.6f, 0.5f);
                fx.sound(lp, "minecraft:block.copper_bulb.turn_off", 0.8f, 0.6f);
                fx.particle(Particle.ELECTRIC_SPARK, lp, 6, 0.2, 0.05);
            }
        }
        if (t == 176) {
            fx.line("trooper", "...lights are out.");
            for (int i = 0; i < 7; i++) { Actor.set(s[i].tRArm, AIM_R); Actor.set(s[i].tLArm, AIM_L); s[i].tHead[1] = 0; }
            s[0].face(at(0, 1.6, 20)); s[1].face(at(0, 1.6, 20));
        }
        if (t == 200) spawnWarden(at(0, 0, 7.5));
        if (t >= 200 && t < 250) { wtx = at(0, 0, 0).getX(); wtz = at(0, 0, 12.5).getZ(); wSpeed = 0.1; }
        if (t >= 204 && t < 250 && t % 20 == 4) fx.sound("minecraft:entity.warden.heartbeat", 0.9f, 0.75f);
        if (t == 222) fx.line("trooper", "hold the line. hold it...");

        // ---------- ignition ----------
        if (t == 250) {
            wSpeed = 0;
            blade.target = Blade.FULL;
            redTarget = 1;
            fx.overlay(Fx.RED, 12);
            Vector b = warden.chest();
            fx.sound(b, "minecraft:block.beacon.activate", 1f, 1.6f);
            fx.sound(b, "minecraft:item.trident.riptide_3", 0.7f, 1.4f);
            fx.sound(b, "minecraft:block.respawn_anchor.charge", 0.8f, 0.7f);
            fx.sound(b, "minecraft:block.conduit.activate", 0.7f, 0.7f);
            cam.shake = 0.35;
            humNext = t + 20;
        }
        if (t == 262) fx.line("trooper", "...it's the warden.");
        if (t == 292) {
            fx.line("trooper", "fire! fire!");
            for (int i = 2; i < 7; i++) nextFire[i] = t + 3 + rnd.nextInt(10);
        }

        // ---------- the advance ----------
        if (t == 300) walkTo(0, 27.6, 0.1);
        if (t == 448) { walkTo(0.4, 27.9, 0.05); strike(s[6], t); }
        if (t == 470) walkTo(-0.4, 31.4, 0.1);
        if (t == 508) strike(s[5], t);
        if (t == 528) walkTo(0, 41.6, 0.1);

        // ---------- the door ----------
        if (t == 530) {
            fx.line("trooper", "seal the door! seal it!");
            retreat(s[2], -2.0, 45.0); retreat(s[3], 1.7, 45.9); retreat(s[4], 0.0, 45.2);
            s[0].face(at(0, 1.6, 30)); nextFire[0] = t + 6;
        }
        if (t >= 560 && t <= 566 && (t - 560) % 3 == 0) {
            set.closeDoor((t - 560) / 3);
            Vector d = at(0, 1.5, 48);
            fx.sound(d, "minecraft:block.piston.extend", 0.9f, 0.5f);
            fx.sound(d, "minecraft:block.iron_door.close", 1f, 0.5f);
            fx.particle(Particle.ELECTRIC_SPARK, d, 8, 0.3, 0.1);
            if (t == 566) fx.sound(d, "minecraft:block.anvil.place", 0.6f, 0.5f);
        }
        if (t == 590) {
            s[1].face(at(0.8, 1.6, 30));
            Actor.set(s[1].tRArm, COWER_R); Actor.set(s[1].tLArm, COWER_L); s[1].tHead[0] = -12;
            s[1].hold(null);
        }
        if (t == 610) fx.line("trooper", "no... no no no--");
        if (t == 632) { Actor.set(warden.tRArm, W_RAISE); warden.armSpeed = 0.3; blockHold = 9999; }
        if (t == 644) { Actor.set(warden.tRArm, W_WINDUP); warden.armSpeed = 0.5; }
        if (t == 650) {
            Actor.set(warden.tRArm, W_SLASH); warden.armSpeed = 0.75;
            fx.sound(warden.chest(), "minecraft:entity.player.attack.sweep", 1f, 0.55f);
            fx.sound("minecraft:entity.pillager.hurt", 1f, 0.8f);
            fx.sound("minecraft:entity.player.hurt", 1f, 0.7f);
        }
        if (t == 652) {
            fx.overlay(Fx.WHITE, 0);
            fx.sound("minecraft:block.fire.extinguish", 1f, 1.2f);
            fx.sound("minecraft:entity.generic.explode", 0.35f, 1.7f);
            cam.shake = 0.8;
        }
        if (t == 655) { fx.overlay(Fx.BLACK, 3); fx.clearLine(); }
        if (t == 660) aftermathSetup();
        if (t == 690) fx.overlay(Fx.HAZE, 30);
        if (t >= 690 && t < 860) smokeyAir();
        if (t == 770) {
            blade.target = 0;
            fx.sound(blade.along(0.5), "minecraft:block.beacon.deactivate", 1f, 1.6f);
            fx.sound(blade.along(0.5), "minecraft:item.trident.return", 0.8f, 0.6f);
        }
        if (t == 772) redTarget = 0.0;
        if (t == 800) warden.tHead[0] = -6;
        if (t == 806) fx.overlay(Fx.BLACK, 25);
        if (t == 815) {
            fx.subtitle(Component.text("[AP] ", NamedTextColor.RED).decorate(TextDecoration.BOLD)
                    .append(Component.text(Fx.smallCaps("the purge warden"), NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false)));
            fx.sound("minecraft:block.beacon.power_select", 0.8f, 0.5f);
            fx.sound("minecraft:entity.warden.heartbeat", 1f, 0.6f);
        }

        // ---------- hum + firing ----------
        if (blade != null && blade.lit() && t >= humNext) {
            fx.sound(blade.along(0.4), "minecraft:block.beacon.ambient", 1.1f, 0.62f);
            fx.sound(blade.along(0.4), "minecraft:block.conduit.ambient.short", 0.4f, 0.5f);
            humNext = t + 38;
        }
        if (t >= 292 && t < 648) fireSoldiers();
        if (t > 250 && t < 650) for (int i = 0; i < 7; i++) {
            Actor a = s[i];
            if (a.dead || warden == null) continue;
            if (i == 1) continue;              // S1 is scripted by hand
            if (i == 0 && t < 530) continue;   // S0 is at the door until then
            a.face(warden.chest());
            a.yaw += 6;
            a.lookPitch(warden.headPos());
        }
    }

    private void retreat(Actor a, double x, double z) { retreatTargets.add(new double[]{indexOf(a), x, z}); }

    private final List<double[]> retreatTargets = new ArrayList<>();

    private int indexOf(Actor a) { for (int i = 0; i < 7; i++) if (s[i] == a) return i; return -1; }

    private void walkTo(double x, double z, double speed) {
        Vector v = at(x, 0, z);
        wtx = v.getX(); wtz = v.getZ(); wSpeed = speed;
    }

    // ---------------------------------------------------------------- props
    private void spawnShard() {
        Vector h = Rig.toWorld(s[0].loc(), 1.0, Rig.limbPoint(Rig.R_PIVOT, s[0].rArm, Rig.R_HAND));
        shard = w.spawn(new Location(w, h.getX(), h.getY(), h.getZ()), ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(Material.ECHO_SHARD));
            d.setBrightness(new Display.Brightness(15, 15));
            d.setGlowing(true);
            d.setGlowColorOverride(Color.fromRGB(80, 220, 255));
            d.setTeleportDuration(2);
            d.setPersistent(false);
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.35f), new Quaternionf()));
            plugin.tag(d);
        });
        Actor.set(s[0].tRArm, -92, 0, 0);
        fx.sound(h, "minecraft:block.amethyst_block.chime", 1f, 1.3f);
    }

    private void moveShard() {
        if (shard == null) return;
        Vector p;
        Vector gap = at(0, 1.25, 47.9), beyond = at(0, 1.25, 49.6);
        Vector h = Rig.toWorld(s[0].loc(), 1.0, Rig.limbPoint(Rig.R_PIVOT, s[0].rArm, Rig.R_HAND));
        if (t <= 112) p = h.clone().add(gap.clone().subtract(h).multiply(Rig.ease((t - 96) / 16.0)));
        else p = gap.clone().add(beyond.clone().subtract(gap).multiply(Rig.ease((t - 112) / 14.0)));
        shard.teleport(new Location(w, p.getX(), p.getY(), p.getZ(), t * 9f, 0));
        if (t % 3 == 0) fx.particle(Particle.END_ROD, p, 1, 0.02, 0.0);
        if (t == 112) { fx.sound(p, "minecraft:block.amethyst_block.chime", 1f, 0.9f); Actor.set(s[0].tRArm, REACH_R); }
        if (t == 130) { shard.remove(); shard = null; }
    }

    private void spawnWarden(Vector p) {
        warden = new Actor(this, w, p.getX(), p.getY(), p.getZ(), 0, 1.3);
        warden.equip(armor(Material.LEATHER_HELMET, EquipmentSlot.HEAD, "warden", null),
                armor(Material.LEATHER_CHESTPLATE, EquipmentSlot.CHEST, "warden", null),
                armor(Material.LEATHER_LEGGINGS, EquipmentSlot.LEGS, "warden", null),
                armor(Material.LEATHER_BOOTS, EquipmentSlot.FEET, "warden", null));
        Actor.set(warden.tRArm, W_IDLE);
        Actor.set(warden.tLArm, -8, 0, -10);
        warden.snapPoses();
        warden.walkAmp = 22;
        warden.restSpeed = 0.2;
        warden.onStep = () -> {
            fx.sound(warden.pos(), "minecraft:entity.iron_golem.step", 0.9f, 0.55f);
            fx.sound(warden.pos(), "minecraft:block.netherite_block.step", 0.6f, 0.5f);
        };
        wtx = p.getX(); wtz = p.getZ();
        blade = new Blade(warden);
    }

    private void aftermathSetup() {
        for (Bolt b : bolts) b.remove();
        bolts.clear();
        double[][] spots = {{-0.6, 47.0, 160}, {0.9, 47.1, 200}, {-2.0, 45.0, 125}, {1.8, 45.6, 235}, {0.4, 44.7, 175}};
        for (int i = 0; i < 5; i++) {
            Actor a = s[i];
            Vector v = at(spots[i][0], 0, spots[i][1]);
            a.x = v.getX(); a.z = v.getZ();
            if (!a.dead) dropGun(a);
            a.deadNow((float) spots[i][2]);
        }
        retreatTargets.clear();
        Vector v = at(0, 0, 42.8);
        warden.x = v.getX(); warden.z = v.getZ(); warden.yaw = 180;
        wtx = warden.x; wtz = warden.z; wSpeed = 0;
        Actor.set(warden.tRArm, W_IDLE); Actor.set(warden.tHead, 10, 0, 0); warden.armSpeed = 1;
        Actor.set(warden.tLArm, -8, 0, -10);
        warden.snapPoses();
        blockHold = 9999;
    }

    private void smokeyAir() {
        Vector c = at((rnd.nextDouble() - 0.5) * 6, 0.3 + rnd.nextDouble() * 2.5, 37 + rnd.nextDouble() * 10);
        player.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, c.getX(), c.getY(), c.getZ(), 0, (rnd.nextDouble() - 0.5) * 0.02, 0.012, (rnd.nextDouble() - 0.5) * 0.02, 1);
        if (t % 2 == 0) fx.particle(Particle.WHITE_SMOKE, at((rnd.nextDouble() - 0.5) * 5, 0.2 + rnd.nextDouble() * 3, 39 + rnd.nextDouble() * 8), 1, 0.3, 0.005);
        if (t % 17 == 0) {
            Vector spark = at(rnd.nextBoolean() ? 3.3 : -3.3, 1 + rnd.nextDouble() * 2, 40 + rnd.nextDouble() * 6);
            fx.sparks(spark, 6);
            fx.sound(spark, "minecraft:block.copper_bulb.turn_on", 0.25f, 1.9f);
        }
    }

    private void dropGun(Actor a) {
        Vector f = Rig.dirToWorld(a.yaw, new double[]{0, 0, -1}).multiply(0.45);
        Vector p = a.pos().add(f).add(new Vector(0, 0.03, 0));
        props.add(w.spawn(new Location(w, p.getX(), p.getY(), p.getZ(), a.yaw + 70, 0), ItemDisplay.class, d -> {
            d.setItemStack(blaster());
            d.setPersistent(false);
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf().rotationX((float) Math.toRadians(90)), new Vector3f(0.8f), new Quaternionf()));
            plugin.tag(d);
        }));
    }

    // ---------------------------------------------------------------- warden combat
    private void strike(Actor victim, int start) {
        strikeVictim = victim;
        strikeAt = start;
        blockHold = start + 30;
    }

    private void strikeTick() {
        if (strikeVictim == null) return;
        int dt = t - strikeAt;
        warden.face(strikeVictim.chest());
        if (dt == 0) { Actor.set(warden.tRArm, W_WINDUP); warden.armSpeed = 0.45; warden.tHead[0] = 8; }
        if (dt == 6) {
            Actor.set(warden.tRArm, W_SLASH); warden.armSpeed = 0.75;
            fx.sound(warden.chest(), "minecraft:entity.player.attack.sweep", 1f, 0.6f);
            fx.sound(warden.chest(), "minecraft:item.trident.throw", 0.8f, 0.5f);
        }
        if (dt == 8) {
            Vector c = strikeVictim.chest();
            strikeVictim.die(t, strikeVictim.yaw + (rnd.nextBoolean() ? 25 : -25));
            dropGun(strikeVictim);
            fx.sparks(c, 30);
            fx.flash(c, Color.fromRGB(255, 60, 40));
            fx.smoke(c, 6, 0.2);
            fx.sound(c, "minecraft:entity.player.hurt", 1f, 0.75f);
            fx.sound(c, "minecraft:block.fire.extinguish", 0.7f, 1.4f);
            fx.sound(c, "minecraft:entity.generic.burn", 0.6f, 0.8f);
            cam.shake = Math.max(cam.shake, 0.4);
            nextFire[indexOf(strikeVictim)] = 99999;
        }
        if (dt > 8 && dt < 60 && dt % 6 == 0) fx.particle(Particle.SMOKE, strikeVictim.chest(), 3, 0.15, 0.01);
        if (dt == 16) { Actor.set(warden.tRArm, W_IDLE); warden.armSpeed = 0.25; warden.tHead[0] = 0; }
        if (dt == 22) { strikeVictim = null; blockHold = -1; }
    }

    private void reactBlock() {
        if (t < blockHold || strikeVictim != null) return;
        double[][] opts = {W_BLOCK_L, W_BLOCK_R, W_BLOCK_H, W_BACK_START, W_BACK_END};
        Actor.set(warden.tRArm, opts[rnd.nextInt(opts.length)]);
        warden.armSpeed = 0.6;
        blockHold = t + 7;
    }

    // ---------------------------------------------------------------- actors
    private void actors() {
        if (warden != null) {
            // move toward the walk target
            double dx = wtx - warden.x, dz = wtz - warden.z, d = Math.sqrt(dx * dx + dz * dz);
            if (wSpeed > 0 && d > 0.02) {
                double step = Math.min(d, wSpeed);
                warden.x += dx / d * step; warden.z += dz / d * step;
                if (strikeVictim == null) warden.yaw = Rig.lerpAngle(warden.yaw, Rig.yawTo(new Vector(0, 0, 0), new Vector(dx, 0, dz)), 0.25);
            } else if (strikeVictim == null && t > 250 && t < 650) {
                warden.yaw = Rig.lerpAngle(warden.yaw, 0, 0.1);
            }
            strikeTick();
            if (blockHold >= 0 && t == blockHold && strikeVictim == null && t < 632) {
                Actor.set(warden.tRArm, W_IDLE); warden.armSpeed = 0.25; blockHold = -1;
            }
            warden.tick(t);
            if (blade != null) {
                blade.tick();
                trail();
            }
        }
        for (double[] r : retreatTargets) {
            Actor a = s[(int) r[0]];
            if (a.dead) continue;
            Vector v = at(r[1], 0, r[2]);
            double dx = v.getX() - a.x, dz = v.getZ() - a.z, d = Math.sqrt(dx * dx + dz * dz);
            if (d > 0.02) { double st = Math.min(d, 0.07); a.x += dx / d * st; a.z += dz / d * st; }
        }
        for (Actor a : s) a.tick(t);
    }

    private void trail() {
        if (!blade.lit()) return;
        double sp = blade.tipSpeed();
        if (sp > 0.22) {
            for (int i = 2; i <= 10; i++) fx.dust(blade.along(i / 10.0), 1, 0.01, Color.fromRGB(255, 40, 30), 1.1f);
            if (sweepCd <= 0 && sp > 0.45) {
                fx.sound(blade.along(0.6), "minecraft:entity.player.attack.sweep", 0.5f, 0.5f + rnd.nextFloat() * 0.2f);
                fx.sound(blade.along(0.6), "minecraft:item.trident.throw", 0.4f, 0.45f);
                sweepCd = 6;
            }
        }
        sweepCd--;
        if (t % 4 == 0) fx.dust(blade.along(rnd.nextDouble()), 1, 0.04, Color.fromRGB(255, 70, 60), 0.6f);
    }

    // ---------------------------------------------------------------- bolts
    private void fireSoldiers() {
        if (warden == null) return;
        for (int i = 0; i < 7; i++) {
            Actor a = s[i];
            if (a.dead || t < nextFire[i]) continue;
            if (i == 1) continue;
            if ((i == 2 || i == 3 || i == 4) && t >= 530 && t < 548) { nextFire[i] = t + 4; continue; } // moving back
            Vector muzzle = Rig.toWorld(a.loc(), 1.0, Rig.limbPoint(Rig.R_PIVOT, a.rArm, new double[]{-1, 18, -4}));
            Vector aim = warden.chest().add(new Vector((rnd.nextDouble() - 0.5) * 0.7, (rnd.nextDouble() - 0.3) * 0.8, 0));
            Vector vel = aim.subtract(muzzle).normalize().multiply(1.6);
            bolts.add(new Bolt(this, muzzle, vel));
            fx.dust(muzzle, 3, 0.04, Color.fromRGB(255, 170, 40), 1.4f);
            fx.particle(Particle.SMALL_FLAME, muzzle, 1, 0.02, 0.01);
            fx.sound(muzzle, "minecraft:entity.firework_rocket.blast", 0.7f, 1.7f + rnd.nextFloat() * 0.25f);
            fx.sound(muzzle, "minecraft:entity.blaze.shoot", 0.3f, 1.9f);
            // recoil
            a.rArm[0] -= 9;
            nextFire[i] = t + 8 + rnd.nextInt(10);
        }
    }

    private void bolts() {
        Iterator<Bolt> it = bolts.iterator();
        while (it.hasNext()) {
            Bolt b = it.next();
            b.age++;
            Vector next = b.pos.clone().add(b.vel);
            boolean done = false;
            if (!b.deflected && warden != null) {
                Vector c = warden.chest();
                if (!b.reacted && b.pos.distance(c) < 7) { b.reacted = true; reactBlock(); }
                if (closest(b.pos, next, c) < 1.15) {
                    // deflect off the blade
                    Vector hit = blade != null && blade.lit() ? blade.along(0.45 + rnd.nextDouble() * 0.4) : c;
                    double side = rnd.nextBoolean() ? 1 : -1;
                    Vector nv = new Vector(side * (0.5 + rnd.nextDouble() * 0.6), -0.2 + rnd.nextDouble() * 0.6, 0.15 + rnd.nextDouble() * 0.8).normalize().multiply(1.3);
                    b.deflected = true;
                    b.redirect(nv);
                    next = hit.clone().add(nv.clone().multiply(0.4));
                    fx.sparks(hit, 14);
                    fx.flash(hit, Color.fromRGB(255, 120, 60));
                    fx.sound(hit, "minecraft:item.shield.block", 0.9f, 1.6f + rnd.nextFloat() * 0.3f);
                    fx.sound(hit, "minecraft:block.anvil.land", 0.12f, 2f);
                    fx.sound(hit, "minecraft:entity.firework_rocket.twinkle", 0.3f, 1.8f);
                }
            }
            // walls
            Vector mid = b.pos.clone().add(next).multiply(0.5);
            Vector hitAt = solid(mid) ? b.pos : (solid(next) ? mid : null);
            if (hitAt != null) {
                fx.sparks(hitAt, 12);
                fx.particle(Particle.SMOKE, hitAt, 4, 0.1, 0.01);
                fx.dust(hitAt, 4, 0.08, Color.fromRGB(255, 140, 40), 1.2f);
                fx.sound(hitAt, "minecraft:entity.firework_rocket.large_blast", 0.4f, 1.5f + rnd.nextFloat() * 0.3f);
                done = true;
            }
            if (!done && b.age > 45) done = true;
            if (done) { b.remove(); it.remove(); continue; }
            b.moveTo(next);
        }
    }

    private boolean solid(Vector v) {
        Block bl = w.getBlockAt(v.getBlockX(), v.getBlockY(), v.getBlockZ());
        return bl.getType().isSolid();
    }

    private static double closest(Vector a, Vector b, Vector p) {
        Vector ab = b.clone().subtract(a);
        double l2 = ab.lengthSquared();
        double k = l2 == 0 ? 0 : Math.max(0, Math.min(1, p.clone().subtract(a).dot(ab) / l2));
        return a.clone().add(ab.multiply(k)).distance(p);
    }

    // ---------------------------------------------------------------- lights
    private final int[] flickerOff = new int[16];

    private void flicker() {
        for (int i = 0; i < set.flickerLamps.size() && i < flickerOff.length; i++) {
            Block l = set.flickerLamps.get(i);
            if (flickerOff[i] > 0) {
                if (--flickerOff[i] == 0) set.setLamp(l, true);
            } else if (rnd.nextInt(18) == 0) {
                flickerOff[i] = 2 + rnd.nextInt(5);
                set.setLamp(l, false);
                Vector lp = new Vector(l.getX() + 0.5, l.getY() - 0.05, l.getZ() + 0.5);
                fx.particle(Particle.ELECTRIC_SPARK, lp, 5, 0.25, 0.05);
                fx.particle(Particle.LAVA, lp, 1, 0.1, 0);
                fx.sound(lp, "minecraft:block.copper_bulb.turn_on", 0.25f, 1.8f);
            }
        }
    }

    private void lighting() {
        if (blade == null) return;
        double flick = blade.lit() ? (0.93 + rnd.nextDouble() * 0.07) : 0;
        redIntensity += (redTarget * (blade.length / Blade.FULL) - redIntensity) * 0.35;
        red.update(blade.along(0.5), Math.max(0, redIntensity * flick));
    }

    // ---------------------------------------------------------------- camera
    private int shotAt(int tt) {
        if (tt < 95) return 0;
        if (tt < 160) return 1;
        if (tt < 300) return 2;
        if (tt < 375) return 3;
        if (tt < 470) return 4;
        if (tt < 530) return 5;
        if (tt < 600) return 6;
        if (tt < 640) return 7;
        if (tt < 656) return 8;
        if (tt < 690) return 9;
        return 10;
    }

    private void camera() {
        int shot = shotAt(t);
        if (shotAt(t + 1) != shot) cam.prepareCut();
        Vector pos, look;
        double k;
        Vector wc = warden != null ? warden.pos() : at(0, 0, 13);
        switch (shot) {
            case 0 -> { k = Rig.ease((t + 30) / 125.0); pos = lerp(at(0, 2.7, 22), at(0, 2.4, 31), k); look = at(0, 1.4, 47); }
            case 1 -> { k = Rig.ease((t - 95) / 65.0); pos = lerp(at(-2.3, 1.9, 43.2), at(-2.05, 1.8, 43.85), k); look = at(0.1, 1.35, 48); }
            case 2 -> { k = Rig.ease((t - 160) / 140.0); pos = lerp(at(1.25, 1.85, 46.0), at(1.05, 1.78, 45.25), k); look = lerp(at(0, 1.6, 10), at(0, 2.0, 13), k); }
            case 3 -> { pos = new Vector(wc.getX() + 0.9, wc.getY() + 1.05, wc.getZ() + 5.2); look = wc.clone().add(new Vector(0, 2.0, 0)); }
            case 4 -> { k = Rig.ease((t - 375) / 95.0); pos = lerp(at(2.75, 1.7, 30.8), at(2.55, 1.75, 30.4), k); look = wc.clone().add(new Vector(0, 1.6, 0)); }
            case 5 -> { pos = wc.clone().add(new Vector(-1.6, 3.0, -3.2)); look = wc.clone().add(new Vector(0.4, 1.3, 4)); }
            case 6 -> { pos = at(2.45, 2.2, 47.3); look = wc.clone().add(new Vector(0, 1.9, 0)); }
            case 7 -> { k = Rig.ease((t - 600) / 40.0); pos = lerp(at(-1.0, 1.62, 45.9), at(-0.8, 1.66, 46.1), k); look = s[1].headPos(); }
            case 8 -> { pos = at(0.6, 1.35, 46.45); look = wc.clone().add(new Vector(0, 2.4, 0)); }
            case 9 -> { pos = at(0.35, 1.55, 36.4); look = at(0, 2.1, 42.8); }
            default -> { k = Rig.ease((t - 690) / 190.0); pos = lerp(at(0.35, 1.55, 36.4), at(0.15, 1.95, 39.7), k); look = at(0, 2.1, 42.8); }
        }
        cam.move(pos, Rig.yawTo(pos, look), Rig.pitchTo(pos, look));
    }

    private static Vector lerp(Vector a, Vector b, double k) { return a.clone().add(b.clone().subtract(a).multiply(k)); }

    // ---------------------------------------------------------------- items
    private ItemStack armor(Material m, EquipmentSlot slot, String asset, Color dye) {
        ItemStack it = new ItemStack(pack ? m : fallbackArmor(m, asset));
        ItemMeta meta = it.getItemMeta();
        if (pack) {
            EquippableComponent eq = meta.getEquippable();
            eq.setSlot(slot);
            eq.setModel(new NamespacedKey("apcs", asset));
            meta.setEquippable(eq);
        } else if (meta instanceof LeatherArmorMeta lam && dye != null) {
            lam.setColor(dye);
        }
        it.setItemMeta(meta);
        return it;
    }

    private static Material fallbackArmor(Material leather, String asset) {
        if (!asset.equals("warden")) return leather;
        if (leather == Material.LEATHER_HELMET) return Material.NETHERITE_HELMET;
        if (leather == Material.LEATHER_CHESTPLATE) return Material.NETHERITE_CHESTPLATE;
        if (leather == Material.LEATHER_LEGGINGS) return Material.NETHERITE_LEGGINGS;
        return Material.NETHERITE_BOOTS;
    }

    private ItemStack blaster() {
        if (!pack) return new ItemStack(Material.CROSSBOW);
        ItemStack it = new ItemStack(Material.STICK);
        ItemMeta meta = it.getItemMeta();
        meta.setItemModel(new NamespacedKey("apcs", "blaster"));
        it.setItemMeta(meta);
        return it;
    }

    // ---------------------------------------------------------------- end
    @Override
    public void end(boolean restore) {
        if (ended) return;
        ended = true;
        if (task != null) task.cancel();
        try { if (red != null) red.clear(); } catch (Throwable ignored) {}
        for (Bolt b : bolts) b.remove();
        bolts.clear();
        if (blade != null) blade.remove();
        if (warden != null) warden.remove();
        for (Actor a : s) if (a != null) a.remove();
        for (org.bukkit.entity.Entity e : props) if (e.isValid()) e.remove();
        if (shard != null && shard.isValid()) shard.remove();
        for (Block l : set.lamps) set.setLamp(l, true);
        if (player.isOnline()) {
            player.setSpectatorTarget(null);
            fx.clearOverlay(10);
            fx.clearLine();
        }
        if (cam != null) cam.remove();
        for (int[] c : set.chunks()) w.setChunkForceLoaded(c[0], c[1], false);
        plugin.sceneEnded(this, restore && player.isOnline());
    }
}
