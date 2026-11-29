package com.anarchypurge.cutscene;

import com.destroystokyo.paper.ParticleBuilder;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.sound.SoundStop;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.scheduler.BukkitTask;
import org.joml.Matrix3d;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * "/start2" - an original space battle above a night-side city planet.
 *
 * Everything lives in a virtual coordinate space. The real camera entity never moves (only turns);
 * every model is an item display anchored at the camera and placed with its transformation matrix
 * relative to the virtual camera. That keeps every entity inside tracking range, lets ships be
 * hundreds of blocks big, and makes things that move with the camera (the cockpit) perfectly steady.
 */
public final class SpaceSession implements Scene {
    public static final int END = 2070;
    private static final int RATE = 2;           // push transforms every 2 ticks, interpolated over 2
    private static final double DRIFT = 0.2;     // fleets move +z this many blocks per tick
    private static final float FIGHTER = 3.0f, ENEMY_FIGHTER = 2.6f, CAPITAL = 60f;
    private static final Key MUSIC = Key.key("apcs", "music.battle");

    private final CutscenePlugin plugin;
    private final Player player;
    private final int slot;
    private final World w;
    private final Location origin;
    private final Fx fx;
    private final Random rnd = new Random(7);
    private final boolean flipHead;
    private final float headHeight;

    private Cam cam;
    private BukkitTask task;
    private int t = -40;
    private boolean ended = false;

    // virtual camera
    private final Vector3d C = new Vector3d(), lastC = new Vector3d(), camVel = new Vector3d();
    private float camYaw, camPitch;
    private boolean cutNow = false;

    private final List<Obj> objs = new ArrayList<>();
    private final List<Bolt> bolts = new ArrayList<>();
    private final List<Boom> booms = new ArrayList<>();
    private final List<Piece> pieces = new ArrayList<>();
    private final List<Fighter> bg = new ArrayList<>();
    private Obj[] planet;
    private Obj a1, a2, a3, e1, e2, e3;
    private Obj hero, heroHead, heroSuit, wing, wingHead, wingSuit, chaser;
    private final Obj[] targets = new Obj[3];
    private final Obj[] squad = new Obj[4];
    private boolean e1Alive = true;

    public SpaceSession(CutscenePlugin plugin, Player player, int slot) {
        this.plugin = plugin;
        this.player = player;
        this.slot = slot;
        this.w = plugin.world();
        this.origin = new Location(w, 100000.5 + slot * 2048, 1200, 100000.5);
        this.fx = new Fx(player, w, true);
        this.flipHead = plugin.getConfig().getBoolean("space.flip-pilot-head", false);
        this.headHeight = (float) plugin.getConfig().getDouble("space.pilot-head-height", 0.27);
    }

    @Override public Player player() { return player; }
    @Override public int slot() { return slot; }

    // =========================================================================================
    //  objects
    // =========================================================================================
    final class Obj {
        final ItemDisplay e;
        final Vector3d pos = new Vector3d();
        final Quaternionf rot = new Quaternionf();
        float scale;
        boolean visible = true, wasVisible = false, snapNext = false;
        int planetTex = -1;
        Obj parent;
        Matrix4f local;

        Obj(ItemStack item, float scale, boolean headMode) {
            this.scale = scale;
            this.e = w.spawn(origin.clone(), ItemDisplay.class, d -> {
                d.setItemStack(item);
                d.setPersistent(false);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setViewRange(16f);
                d.setShadowRadius(0);
                if (headMode) d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.HEAD);
                d.setTransformationMatrix(new Matrix4f().scale(0.0001f));
                plugin.tag(d);
            });
            objs.add(this);
        }

        Matrix4f matrix() {
            if (parent != null) return new Matrix4f(parent.matrix()).mul(local);
            return new Matrix4f()
                    .translation((float) (pos.x - C.x), (float) (pos.y - C.y), (float) (pos.z - C.z))
                    .rotate(rot)
                    .scale(scale);
        }

        boolean shown() { return visible && (parent == null || parent.shown()); }

        void push(int dur) {
            boolean v = shown();
            if (!v && !wasVisible) return;
            e.setInterpolationDelay(0);
            e.setInterpolationDuration(snapNext || !wasVisible ? 0 : dur);
            snapNext = false;
            e.setTransformationMatrix(v ? matrix() : new Matrix4f().translation(0, -2000, 0).scale(0.0001f));
            wasVisible = v;
        }

        void face(Vector3d fwd, double roll) { rot.set(orient(fwd, roll)); }

        Vector3d world(double lx, double ly, double lz) {
            Vector3d v = new Vector3d(lx, ly, lz);
            new Quaterniond(rot.x, rot.y, rot.z, rot.w).transform(v);
            return v.add(pos);
        }

        Vector3d fwd() { return new Quaterniond(rot.x, rot.y, rot.z, rot.w).transform(new Vector3d(0, 0, 1)); }
        Vector3d up() { return new Quaterniond(rot.x, rot.y, rot.z, rot.w).transform(new Vector3d(0, 1, 0)); }
        Vector3d right() { return new Quaterniond(rot.x, rot.y, rot.z, rot.w).transform(new Vector3d(-1, 0, 0)); }

        void remove() { if (e.isValid()) e.remove(); }
    }

    /** Rotation whose +z axis points along fwd, rolled by roll radians around it. */
    static Quaternionf orient(Vector3d fwd, double roll) {
        Vector3d z = new Vector3d(fwd).normalize();
        Vector3d upRef = Math.abs(z.y) > 0.98 ? new Vector3d(1, 0, 0) : new Vector3d(0, 1, 0);
        Vector3d x = new Vector3d(upRef).cross(z).normalize();
        Vector3d y = new Vector3d(z).cross(x).normalize();
        Matrix3d m = new Matrix3d(x.x, x.y, x.z, y.x, y.y, y.z, z.x, z.y, z.z);
        Quaterniond q = new Quaterniond().setFromNormalized(m);
        if (roll != 0) q = new Quaterniond().rotationAxis(roll, z.x, z.y, z.z).mul(q);
        return new Quaternionf((float) q.x, (float) q.y, (float) q.z, (float) q.w);
    }

    private ItemStack model(String name) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.setItemModel(new NamespacedKey("apcs", name));
        it.setItemMeta(m);
        return it;
    }

    private Obj obj(String name, float scale) { return new Obj(model(name), scale, false); }

    /** local position on a fighter model, from model pixel coordinates */
    private static float[] px(double x, double y, double z, float s) {
        return new float[]{(float) (-(x - 8) / 16 * s), (float) ((y - 8) / 16 * s), (float) (-(z - 8) / 16 * s)};
    }

    // ---- projectiles / effects ----
    final class Bolt {
        final Obj o; final boolean ap; final Vector3d vel = new Vector3d(); int life; Runnable onEnd; boolean free = true;
        Bolt(boolean ap) { this.ap = ap; o = obj(ap ? "bolt_ap" : "bolt_en", 2.2f); o.visible = false; }
    }

    final class Boom {
        final Obj core = obj("fire_core", 1), mid = obj("fire_mid", 1), out = obj("fire_out", 1);
        final Vector3d pos = new Vector3d(), vel = new Vector3d(); float size; int age = 999; boolean smokeSet = false;
        Boom() { core.visible = mid.visible = out.visible = false; }
    }

    final class Piece {
        final Obj o; final Vector3d vel = new Vector3d(); final Vector3d axis = new Vector3d(); double spin; int age = 999, life; String kind;
        Piece(String kind) { this.kind = kind; o = obj(kind, 1); o.visible = false; }
    }

    final class Fighter {
        final Obj o; final boolean ap; final double[] a = new double[9]; int deadUntil = -1; final Vector3d lastFwd = new Vector3d(0, 0, 1);
        Fighter(boolean ap) {
            this.ap = ap;
            o = obj(ap ? "ap_fighter" : "enemy_fighter", ap ? FIGHTER : ENEMY_FIGHTER);
            reroll();
        }
        void reroll() {
            a[0] = 5 + rnd.nextDouble() * 35; a[1] = -35 + rnd.nextDouble() * 75; a[2] = -60 + rnd.nextDouble() * 220;
            a[3] = 18 + rnd.nextDouble() * 12; a[4] = 10 + rnd.nextDouble() * 20; a[5] = 45 + rnd.nextDouble() * 40;
            a[6] = rnd.nextDouble() * 6.28; a[7] = rnd.nextDouble() * 6.28; a[8] = 0.022 + rnd.nextDouble() * 0.014;
        }
        Vector3d at(double tt) {
            double f = a[8];
            return new Vector3d(a[0] + a[3] * Math.sin(f * tt + a[6]), a[1] + a[4] * Math.sin(f * 1.7 * tt + a[7]), a[2] + DRIFT * tt + a[5] * Math.sin(f * 0.8 * tt + a[6] * 0.5));
        }
    }

    // =========================================================================================
    //  lifecycle
    // =========================================================================================
    @Override
    public void start() {
        int cx = origin.getBlockX() >> 4, cz = origin.getBlockZ() >> 4;
        w.setChunkForceLoaded(cx, cz, true);
        w.setTime(18000);
        plugin.purgeNear(origin, 48);

        cam = new Cam(plugin, origin.clone());

        // planet: 4 tiles of 900 blocks, far below
        planet = new Obj[6];
        for (int i = 0; i < 6; i++) planet[i] = obj("planet_" + (i % 4), 900f);
        a1 = obj("ap_capital", CAPITAL); a2 = obj("ap_capital", CAPITAL * 0.85f); a3 = obj("ap_capital", CAPITAL * 0.8f);
        e1 = obj("enemy_capital", CAPITAL * 1.05f); e2 = obj("enemy_capital", CAPITAL * 0.85f); e3 = obj("enemy_capital", CAPITAL * 0.85f);

        hero = obj("ap_fighter", FIGHTER);
        heroSuit = obj("pilot_suit", 0.42f);
        heroHead = new Obj(playerHead(), 0.62f, true);
        wing = obj("ap_fighter", FIGHTER);
        wingSuit = obj("pilot_suit", 0.42f);
        wingHead = obj("pilot_helmet", 0.36f);
        attachPilot(heroSuit, heroHead, hero, true);
        attachPilot(wingSuit, wingHead, wing, false);
        chaser = obj("enemy_fighter", ENEMY_FIGHTER);
        for (int i = 0; i < targets.length; i++) targets[i] = obj("enemy_fighter", ENEMY_FIGHTER);
        for (int i = 0; i < squad.length; i++) squad[i] = obj("enemy_fighter", ENEMY_FIGHTER);
        for (int i = 0; i < 6; i++) bg.add(new Fighter(true));
        for (int i = 0; i < 12; i++) bg.add(new Fighter(false));
        for (int i = 0; i < 70; i++) bolts.add(new Bolt(i % 2 == 0));
        for (int i = 0; i < 14; i++) booms.add(new Boom());
        for (int i = 0; i < 18; i++) pieces.add(new Piece(i < 10 ? "debris" : i < 14 ? "flak" : "streak"));
        for (int i = 0; i < 16; i++) pieces.add(new Piece("streak"));
        hideScripted();

        plugin.saveRestore(player);
        player.teleport(origin.clone());
        player.setGameMode(GameMode.SPECTATOR);
        plugin.hideOthers(player);
        fx.overlay(Fx.BLACK, 0);
        player.sendActionBar(Component.text(Fx.smallCaps("tip: render distance 12+ looks best"), NamedTextColor.GRAY));

        task = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            try { tick(); } catch (Throwable ex) {
                plugin.getLogger().severe("Space cutscene error at tick " + t + ": " + ex);
                ex.printStackTrace();
                end(true);
            }
        }, 1L, 1L);
    }

    private ItemStack playerHead() {
        ItemStack it = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta m = (SkullMeta) it.getItemMeta();
        m.setPlayerProfile(player.getPlayerProfile());
        it.setItemMeta(m);
        return it;
    }

    private void attachPilot(Obj suit, Obj head, Obj ship, boolean playerHead) {
        float[] c = px(8, 9.5, 3.6, 1f);   // cockpit floor centre, in the ship's unscaled units
        suit.parent = ship;
        suit.local = new Matrix4f().translation(c[0], c[1] + 0.20f / FIGHTER, c[2]).scale(0.42f / FIGHTER);
        head.parent = ship;
        Matrix4f hl = new Matrix4f().translation(c[0], c[1] + (playerHead ? headHeight : 0.30f) / FIGHTER, c[2]);
        if (playerHead && !flipHead) hl.rotateY((float) Math.PI);   // "head" display mode faces backwards by design
        head.local = hl.scale((playerHead ? 0.62f : 0.36f) / FIGHTER);
    }

    private void hideScripted() {
        hero.visible = wing.visible = chaser.visible = false;
        for (Obj o : targets) o.visible = false;
        for (Obj o : squad) o.visible = false;
    }

    @Override
    public void end(boolean restore) {
        if (ended) return;
        ended = true;
        if (task != null) task.cancel();
        for (Obj o : objs) o.remove();
        objs.clear();
        if (player.isOnline()) {
            player.stopSound(SoundStop.named(MUSIC));
            player.stopSound(SoundStop.named(Key.key("apcs", "sfx.engine")));
            player.setSpectatorTarget(null);
            fx.clearOverlay(10);
            fx.clearLine();
        }
        if (cam != null) cam.remove();
        w.setChunkForceLoaded(origin.getBlockX() >> 4, origin.getBlockZ() >> 4, false);
        plugin.sceneEnded(this, restore && player.isOnline());
    }

    // =========================================================================================
    //  main loop
    // =========================================================================================
    private void tick() {
        if (ended) return;
        if (!player.isOnline()) { end(false); return; }
        if (player.getGameMode() != GameMode.SPECTATOR) { end(true); return; }
        if (t >= -34 && cam.ent.isValid() && player.getSpectatorTarget() != cam.ent) {
            if (player.getWorld() != w || player.getLocation().distanceSquared(origin) > 9) player.teleport(origin.clone());
            player.setSpectatorTarget(cam.ent);
        }

        int shot = shotAt(t);
        cutNow = t > -40 && shotAt(t - 1) != shot;
        if (shotAt(t + 1) != shot) cam.prepareCut();

        lastC.set(C);
        world();
        camera(shot);
        if (cutNow) lastC.set(C);
        camVel.set(C).sub(lastC);
        script(shot);
        effects();

        if (cutNow || t % RATE == 0) {
            int dur = cutNow ? 0 : RATE;
            for (Obj o : objs) o.push(dur);
            cam.move(new org.bukkit.util.Vector(origin.getX(), origin.getY(), origin.getZ()), camYaw, camPitch);
        }
        fx.tick();
        t++;
        if (t > END) end(true);
    }

    private int shotAt(int tt) {
        int[] cuts = {170, 280, 360, 480, 580, 660, 760, 860, 940, 1100, 1220, 1360, 1480, 1620, 1760};
        for (int i = 0; i < cuts.length; i++) if (tt < cuts[i]) return i;
        return cuts.length;
    }

    private double drift() { return DRIFT * Math.max(0, t); }

    private Vector3d cap(Obj o) { return o.pos; }

    // ---------------------------------------------------------------- background world
    private void world() {
        double d = drift();
        // planet far below, slowly scrolling under the fleets
        // planet: 2 x 3 tiles of 900 blocks that follow the camera in 900-block steps (seamless),
        // drifting slowly backwards so the fleets seem to move over it
        double zOff = -d * 0.15;
        long row0 = (long) Math.floor((C.z - zOff) / 900.0) - 1;
        long col0 = (long) Math.floor((C.x + 450) / 900.0) - 1;
        for (int i = 0; i < 6; i++) {
            int ix = i % 2, iz = i / 2;
            long col = col0 + ix, row = row0 + iz;
            Obj tile = planet[i];
            double nx = col * 900.0 + 450, nz = zOff + row * 900.0 + 450;
            if (Math.abs(nx - tile.pos.x) > 100 || Math.abs(nz - tile.pos.z) > 100 || tile.planetTex < 0) {
                tile.snapNext = true;
                int tex = (int) (Math.floorMod(col, 2) + 2 * Math.floorMod(row, 2));
                if (tex != tile.planetTex) { tile.e.setItemStack(model("planet_" + tex)); tile.planetTex = tex; }
            }
            tile.pos.set(nx, -175, nz);
        }
        a1.pos.set(-70, 0, d); a1.face(new Vector3d(0, 0, 1), 0);
        a2.pos.set(-160, 38, -170 + d); a2.face(new Vector3d(0.03, 0, 1), 0);
        a3.pos.set(-115, -52, 230 + d); a3.face(new Vector3d(0.02, 0.01, 1), 0);
        e1.pos.set(95, 14, 60 + d); e1.face(new Vector3d(-0.12, 0, 1), 0);
        e2.pos.set(175, -30, -120 + d); e2.face(new Vector3d(-0.10, 0.02, 1), 0);
        e3.pos.set(160, 58, 270 + d); e3.face(new Vector3d(-0.14, -0.01, 1), 0);
        e1.visible = e1Alive;

        // background dogfight
        for (Fighter f : bg) {
            if (f.deadUntil > t) { f.o.visible = false; continue; }
            if (f.deadUntil >= 0 && f.deadUntil == t) { f.reroll(); }
            f.o.visible = t > 160;
            Vector3d p = f.at(t), q = f.at(t + 1);
            Vector3d v = new Vector3d(q).sub(p);
            Vector3d acc = new Vector3d(v).sub(f.lastFwd);
            double bank = Math.max(-1.1, Math.min(1.1, -acc.x * 6));
            f.lastFwd.set(v);
            f.o.pos.set(p);
            f.o.face(v, bank);
            if (f.o.visible && t > 300 && t < 1900 && rnd.nextInt(26) == 0) fire(f.o, f.ap, 4.2, 0.03);
            if (!f.ap && f.o.visible && t > 300 && t < 1900 && rnd.nextInt(260) == 0) {
                double dist = p.distance(C);
                if (dist > 25 && dist < 220) killFighter(f);
            }
        }
        // capital ships trade heavy fire
        if (t > 220 && t < 1930 && t % 4 == 0) {
            boolean apShoots = rnd.nextBoolean();
            Obj[] from = apShoots ? new Obj[]{a1, a2, a3} : new Obj[]{e1Alive ? e1 : e2, e2, e3};
            Obj[] to = apShoots ? new Obj[]{e1Alive ? e1 : e2, e2, e3} : new Obj[]{a1, a2, a3};
            Obj s = from[rnd.nextInt(3)], d2 = to[rnd.nextInt(3)];
            Vector3d a = s.world((rnd.nextDouble() - 0.5) * 36, 7 + rnd.nextDouble() * 4, (rnd.nextDouble() - 0.5) * 140);
            Vector3d b = d2.world((rnd.nextDouble() - 0.5) * 40, (rnd.nextDouble() - 0.3) * 14, (rnd.nextDouble() - 0.5) * 150);
            Vector3d vel = new Vector3d(b).sub(a);
            int life = Math.max(4, (int) (vel.length() / 7));
            vel.div(life);
            final Vector3d hit = b;
            Bolt bolt = spawnBolt(apShoots, a, vel, life, 7f);
            if (bolt != null) bolt.onEnd = () -> boom(hit, 6 + rnd.nextDouble() * 5, null, rnd.nextInt(3) == 0);
            if (a.distance(C) < 110) sound(a, "apcs:sfx.turbolaser", 1.6f, 0.9f + rnd.nextFloat() * 0.2f);
        }
    }

    // ---------------------------------------------------------------- camera + hero choreography
    private void camera(int shot) {
        Vector3d A1 = a1.pos, E1 = e1.pos;
        double k;
        Vector3d cp, look;
        switch (shot) {
            case 0 -> { // over the flagship's deck, the battle ahead
                k = Math.max(0, t) / 170.0;
                cp = new Vector3d(A1).add(16, 30, 18 + 44 * k);
                look = new Vector3d(A1).add(70, -16, 260);
            }
            case 1 -> { // under the engine bank, the squad launches past
                int tt = t - 170; k = tt / 110.0;
                cp = new Vector3d(A1).add(22, -30, -122 + 12 * k);
                look = new Vector3d(A1).add(0, -10, -84);
                if (tt > 38) look = lerp(look, new Vector3d(hero.pos), Math.min(1, (tt - 38) / 25.0));
                setHero(new Vector3d(A1).add(9 + 6 * k, -40 + 10 * k, -205 + 2.4 * tt), new Vector3d(0, 0.04, 1), 0.0);
                setWing(new Vector3d(hero.pos).add(7, 3, -9), hero.fwd(), 0.15);
                if (tt == 30) sound(hero.pos, "apcs:sfx.flyby", 2.5f, 1f);
            }
            case 2 -> { // along the dark hull side, the pair dives past
                int tt = t - 280;
                cp = new Vector3d(A1).add(40, 3, -20 + 0.7 * tt);
                look = new Vector3d(A1).add(22, -5, 42 + 0.7 * tt);
                setHero(new Vector3d(A1).add(33, 32 - 0.55 * tt, 40 + 1.5 * tt), new Vector3d(0, -0.36, 1), -0.35);
                setWing(new Vector3d(hero.pos).add(3.5, 4, -8), hero.fwd(), -0.3);
                if (tt == 10) sound(hero.pos, "apcs:sfx.flyby", 2.5f, 1.1f);
            }
            case 3 -> { // wide vista
                int tt = t - 360; k = tt / 120.0;
                cp = new Vector3d(-8, 72, drift() - 70);
                look = new Vector3d(55 + 30 * k, -12, drift() + 120);
                hideHeroes();
                if (tt == 60) boom(e1.world(-14, 6, 30), 22, null, true);
                if (tt == 75) boom(e1.world(-20, 2, 10), 14, null, true);
            }
            case 4 -> { // chase cam, picking off fighters
                int tt = t - 480;
                Vector3d h = heroPath(tt, 8, 4, drift() + 10);
                Vector3d h2 = heroPath(tt + 1, 8, 4, drift() + 10);
                Vector3d f = new Vector3d(h2).sub(h);
                setHero(h, f, Math.sin(tt * 0.06) * 0.6);
                setWing(new Vector3d(h).add(9, 2.5, -10), f, Math.sin(tt * 0.06 + 0.4) * 0.6);
                Vector3d fn = new Vector3d(f).normalize();
                cp = new Vector3d(h).sub(new Vector3d(fn).mul(15)).add(0, 3.6, 0);
                look = new Vector3d(h).add(new Vector3d(fn).mul(30));
                scriptTargets(tt, h, fn);
            }
            case 5 -> { // skimming the enemy flagship
                int tt = t - 580;
                Vector3d h = e1.world(-19, 15, -112 + 2.5 * tt);
                Vector3d ef = e1.fwd();
                setHero(h, ef, 0.2);
                setWing(e1.world(-25, 17.5, -120 + 2.5 * tt), ef, 0.25);
                cp = new Vector3d(h).add(-10, 2.4, -3);
                look = new Vector3d(h).add(2, -0.5, 9);
                if (tt % 7 == 0) {
                    Vector3d tp = e1.world((rnd.nextDouble() - 0.5) * 30, 7, -112 + 2.5 * tt + 20 + rnd.nextDouble() * 50);
                    spawnBolt(false, tp, new Vector3d((rnd.nextDouble() - 0.5) * 2, 4.5, (rnd.nextDouble() - 0.5) * 2), 12, 2.6f);
                }
                if (tt == 8) sound(h, "apcs:sfx.flyby", 2f, 0.9f);
            }
            case 6 -> { Vector3d[] r = cockpit(hero, t - 660, true); cp = r[0]; look = r[1]; }
            case 7 -> { // an enemy cruiser gets hammered
                int tt = t - 760;
                cp = new Vector3d(-25, 12, drift() + 30 + 0.3 * tt);
                look = new Vector3d(e2.pos).add(-10, 0, 10);
                hideHeroes();
                if (tt % 6 == 0 && tt < 70) {
                    Vector3d from = new Vector3d(-60, 0, drift() + rnd.nextDouble() * 60);
                    Vector3d to = e2.world((rnd.nextDouble() - 0.5) * 30, rnd.nextDouble() * 10, (rnd.nextDouble() - 0.5) * 120);
                    Vector3d v = new Vector3d(to).sub(from); int life = (int) (v.length() / 8); v.div(Math.max(1, life));
                    Bolt b = spawnBolt(true, from, v, Math.max(1, life), 8f);
                    if (b != null) b.onEnd = () -> boom(to, 14 + rnd.nextDouble() * 8, null, true);
                }
                if (tt == 72) boom(e2.world(0, 4, 20), 34, null, true);
                for (int i = 0; i < squad.length; i++) {
                    squad[i].visible = true;
                    Vector3d p = new Vector3d(70 - 1.9 * tt + i * 4, 4 + i * 2.2, drift() + 70 + i * 6);
                    squad[i].pos.set(p); squad[i].face(new Vector3d(-1, -0.05, 0.1), 0.25);
                    if (rnd.nextInt(14) == 0) fire(squad[i], false, 4, 0.02);
                }
            }
            case 8 -> { Vector3d[] r = cockpit(wing, t - 860, false); cp = r[0]; look = r[1]; }
            case 9 -> { // a fighter on our tail, wingman saves the day
                int tt = t - 940;
                for (Obj o : squad) o.visible = false;
                Vector3d h = heroPath(tt, 22, 12, drift() + 40);
                Vector3d h2 = heroPath(tt + 1, 22, 12, drift() + 40);
                setHero(h, new Vector3d(h2).sub(h), Math.sin(tt * 0.05) * 0.8);
                Vector3d x = heroPath(tt - 11, 22, 12, drift() + 40);
                Vector3d x2 = heroPath(tt - 10, 22, 12, drift() + 40);
                Vector3d xf = new Vector3d(x2).sub(x).normalize();
                boolean chaserAlive = tt < 128;
                chaser.visible = chaserAlive;
                chaser.pos.set(x); chaser.face(xf, Math.sin((tt - 11) * 0.05) * 0.8);
                if (chaserAlive && tt % 9 == 0 && tt > 10) {
                    Vector3d dir = new Vector3d(h).sub(x).normalize().add((rnd.nextDouble() - 0.5) * 0.08, (rnd.nextDouble() - 0.5) * 0.08, 0).normalize();
                    spawnBolt(false, chaser.world(0, 0, 3), dir.mul(4.6), 14, 2.2f);
                    sound(chaser.pos, "apcs:sfx.laser_en", 1.5f, 1f);
                }
                // wingman swoops in from the right
                double wk = Math.min(1, Math.max(0, (tt - 95) / 30.0));
                Vector3d wstart = new Vector3d(x).add(-45, 18, 25), wend = new Vector3d(x).add(-3, 2, -14);
                Vector3d wp = lerp(wstart, wend, Rig.ease(wk));
                setWing(wp, new Vector3d(x).sub(wp).normalize().add(0, 0, 0.6), -0.5);
                if (tt >= 112 && tt <= 126 && tt % 3 == 0) {
                    spawnBolt(true, wing.world(0, 0, 3), new Vector3d(x).sub(wp).normalize().mul(5.5), 6, 2.2f);
                    sound(wing.pos, "apcs:sfx.laser_ap", 1.6f, 1.05f);
                }
                if (tt == 128) { boom(x, 9, xf.mul(1.2), true); debris(x, 6, new Vector3d(xf).mul(1.5)); cam.shake = 0.5; }
                Vector3d target = chaserAlive ? x : new Vector3d(h);
                cp = new Vector3d(x).sub(new Vector3d(xf).mul(11)).add(0, 2.6, 0);
                look = lerp(new Vector3d(h), target, 0.3);
                if (tt == 4) sound(h, "apcs:sfx.flyby", 2f, 1f);
            }
            case 10 -> { // over the spine of an enemy cruiser, through the flak
                int tt = t - 1100;
                chaser.visible = false;
                Vector3d h = e3.world(-17, 17, -95 + 2.2 * tt);
                Vector3d ef = e3.fwd();
                setHero(h, ef, Math.sin(tt * 0.08) * 0.3);
                setWing(e3.world(-27, 18.5, -104 + 2.2 * tt), ef, Math.sin(tt * 0.08 + 1) * 0.3);
                cp = new Vector3d(h).add(2, 34, -14);
                look = new Vector3d(h).add(0, 0, 10);
                if (tt % 5 == 0) flak(new Vector3d(h).add((rnd.nextDouble() - 0.5) * 30, (rnd.nextDouble() - 0.3) * 16, 10 + rnd.nextDouble() * 40));
            }
            case 11 -> { // head-on toward the enemy flagship, dodging the barrage
                int tt = t - 1220; k = tt / 140.0;
                Vector3d h = new Vector3d(E1).add(-100 + 0.4 * tt, -6 + 6 * k, -50 + 0.5 * tt);
                Vector3d hf = new Vector3d(E1).sub(h).normalize();
                setHero(h, hf, tt > 60 && tt < 90 ? (tt - 60) / 30.0 * Math.PI * 2 : 0.15);
                setWing(new Vector3d(h).add(-5, 3, -6), hf, tt > 70 && tt < 100 ? -(tt - 70) / 30.0 * Math.PI * 2 : -0.15);
                cp = new Vector3d(E1).add(-125 + 0.3 * tt, -18, -72);
                look = lerp(new Vector3d(h), new Vector3d(E1), 0.35);
                if (tt % 3 == 0) {
                    Vector3d from = e1.world((rnd.nextDouble() - 0.5) * 30, rnd.nextDouble() * 8, (rnd.nextDouble() - 0.5) * 120);
                    Vector3d aim = new Vector3d(h).add((rnd.nextDouble() - 0.5) * 30, (rnd.nextDouble() - 0.5) * 20, (rnd.nextDouble() - 0.5) * 30);
                    Vector3d v = new Vector3d(aim).sub(from); int life = (int) (v.length() / 5) + 4; v.div(life - 4);
                    spawnBolt(false, from, v, life, 3.2f);
                }
                if (tt % 6 == 0) flak(new Vector3d(h).add((rnd.nextDouble() - 0.5) * 40, (rnd.nextDouble() - 0.5) * 25, (rnd.nextDouble()) * 30));
            }
            case 12 -> { Vector3d[] r = cockpit(hero, t - 1360, true); cp = r[0]; look = r[1]; }
            case 13 -> { // screaming under the flagship's belly
                int tt = t - 1480;
                Vector3d h = e1.world(0, -26, -125 + 2.8 * tt);
                Vector3d hf = e1.fwd();
                setHero(h, hf, Math.sin(tt * 0.07) * 0.25);
                setWing(new Vector3d(h).add(new Vector3d(e1.right()).mul(6)).add(0, 1.5, 0).sub(new Vector3d(hf).mul(8)), hf, 0.2);
                cp = new Vector3d(h).sub(new Vector3d(hf).mul(12)).add(0, -2.2, 0);
                look = new Vector3d(h).add(new Vector3d(hf).mul(30)).add(0, 3, 0);
                streaks(5);
                if (tt == 6) sound(h, "apcs:sfx.flyby", 2f, 0.8f);
            }
            case 14 -> { // the strike on the bridge
                int tt = t - 1620;
                Vector3d bridge = e1.world(0, 20, -43);
                Vector3d start = e1.world(-10, 30, 190), mid = e1.world(-4, 34, 40);
                Vector3d h;
                if (tt < 70) h = lerp(start, mid, tt / 70.0);
                else h = new Vector3d(mid).add(new Vector3d(e1.fwd()).mul(-2.6 * (tt - 70))).add(0, 0.9 * (tt - 70), 0);
                Vector3d hf = tt < 70 ? new Vector3d(bridge).sub(h).normalize() : new Vector3d(e1.fwd()).mul(-1).add(0, 0.35, 0).normalize();
                setHero(h, hf, tt > 70 ? 0.6 : 0);
                setWing(new Vector3d(h).add(new Vector3d(e1.right()).mul(-7)).add(0, 2, 0).add(new Vector3d(hf).mul(-7)), hf, tt > 74 ? -0.6 : 0);
                cp = e1.world(-85, 42, 30);
                look = lerp(e1.world(0, 18, 20), bridge, Math.min(1, tt / 80.0));
                if (tt >= 40 && tt <= 64 && tt % 3 == 0) {
                    for (Obj s : new Obj[]{hero, wing}) {
                        Vector3d v = new Vector3d(bridge).sub(s.pos).normalize().mul(5.5);
                        int life = (int) (s.pos.distance(bridge) / 5.5);
                        Bolt b = spawnBolt(true, s.world(0, 0, 3), v, Math.max(1, life), 2.4f);
                        if (b != null) b.onEnd = () -> boom(new Vector3d(bridge).add((rnd.nextDouble() - 0.5) * 8, rnd.nextDouble() * 5, (rnd.nextDouble() - 0.5) * 8), 7, null, false);
                    }
                }
                if (tt == 72) boom(bridge, 26, null, true);
                if (tt >= 80 && tt < 124 && tt % 6 == 0) boom(e1.world((rnd.nextDouble() - 0.5) * 40, rnd.nextDouble() * 12, -70 + (tt - 80) * 3.6), 18 + rnd.nextDouble() * 10, null, true);
                if (tt == 125) {
                    boom(e1.world(0, 6, 0), 120, null, true);
                    boom(e1.world(0, 2, 60), 70, null, false);
                    boom(e1.world(0, 4, -60), 80, null, false);
                    debris(e1.world(0, 6, 0), 10, new Vector3d());
                    fx.overlay(Fx.WHITE, 0);
                    cam.shake = 1.2;
                }
                if (tt == 127) e1Alive = false;
                if (tt == 129) fx.overlay(Fx.VIGNETTE, 14);
            }
            default -> { // victory: the squad heads home toward the planet
                int tt = t - 1760; k = tt / 200.0;
                cp = new Vector3d(A1).add(44, 22, 150 + 0.4 * tt);
                look = lerp(new Vector3d(A1).add(0, 0, 60), new Vector3d(A1).add(30, -60, 300), Rig.ease(k));
                Vector3d h = new Vector3d(A1).add(30 + 0.05 * tt, 40 - 0.42 * tt, 80 + 2.1 * tt);
                setHero(h, new Vector3d(0.02, -0.2, 1), 0.1);
                setWing(new Vector3d(h).add(7, 2, -9), new Vector3d(0.02, -0.2, 1), 0.1);
                if (tt == 20) sound(h, "apcs:sfx.flyby", 2f, 0.85f);
            }
        }
        C.set(cp);
        camYaw = yaw(cp, look);
        camPitch = pitch(cp, look);
    }

    /** camera fixed to a fighter's canopy, looking back at its pilot */
    private Vector3d[] cockpit(Obj ship, int tt, boolean player) {
        for (Obj o : squad) o.visible = false;
        Vector3d p = new Vector3d(-5 + 10 * Math.sin(tt * 0.01), 16 + 2 * Math.sin(tt * 0.02), drift() + 40 + 2.2 * tt);
        Vector3d f = new Vector3d(0.08 * Math.cos(tt * 0.01), 0.02 * Math.cos(tt * 0.02), 1);
        if (player) setHero(p, f, 0); else setWing(p, f, 0);
        if (player) { wing.visible = true; wing.pos.set(new Vector3d(p).add(-9, -2.5, -14)); wing.face(f, 0); }
        else { hero.visible = true; hero.pos.set(new Vector3d(p).add(10, 2, -12)); hero.face(f, 0); }
        float[] head = px(8, 11.2, 3.6, FIGHTER);
        Vector3d cp = ship.world(-0.95, head[1] + 0.12, head[2] + 1.85);
        Vector3d look = ship.world(0, head[1] + 0.02, head[2]);
        // flashes of nearby flak + passing fire
        if (tt % 9 == 0) flak(new Vector3d(p).add((rnd.nextDouble() - 0.5) * 50, 4 + rnd.nextDouble() * 20, -20 - rnd.nextDouble() * 50));
        if (tt % 13 == 5) spawnBolt(rnd.nextBoolean(), new Vector3d(p).add((rnd.nextDouble() - 0.5) * 14, 2 + rnd.nextDouble() * 4, 60), new Vector3d(0, 0, -5), 24, 2.2f);
        if (tt == 1 || tt == 70) player_sound("apcs:sfx.engine", 0.45f, 1f);
        return new Vector3d[]{cp, look};
    }

    private Vector3d heroPath(int tt, double cx, double cy, double z0) {
        return new Vector3d(cx + 14 * Math.sin(tt * 0.045), cy + 7 * Math.sin(tt * 0.063 + 0.7), z0 + 2.35 * tt);
    }

    private void setHero(Vector3d p, Vector3d fwd, double roll) { hero.visible = true; hero.pos.set(p); hero.face(fwd, roll); }
    private void setWing(Vector3d p, Vector3d fwd, double roll) { wing.visible = true; wing.pos.set(p); wing.face(fwd, roll); }
    private void hideHeroes() { hero.visible = false; wing.visible = false; chaser.visible = false; }

    private void scriptTargets(int tt, Vector3d h, Vector3d fn) {
        int[] fireAt = {22, 50, 78};
        for (int i = 0; i < 3; i++) {
            Obj o = targets[i];
            int dieAt = fireAt[i] + 8;
            boolean alive = tt < dieAt;
            o.visible = alive;
            Vector3d p = new Vector3d(h).add(new Vector3d(fn).mul(60 - (tt - fireAt[i]) * 0.6)).add((i - 1) * 9, (i % 2) * 5 - 2, 0);
            Vector3d tf = new Vector3d((i - 1) * -0.4, 0.1, 1);
            o.pos.set(p); o.face(tf, 0.4 * (i - 1));
            if (tt >= fireAt[i] && tt < fireAt[i] + 6 && tt % 2 == 0) {
                Vector3d v = new Vector3d(p).sub(h).normalize().mul(6);
                spawnBolt(true, hero.world(rnd.nextBoolean() ? 2.7 : -2.7, 0, 2), v, 9, 2.2f);
                sound(hero.pos, "apcs:sfx.laser_ap", 1.4f, 1f + rnd.nextFloat() * 0.1f);
            }
            if (tt == dieAt) { boom(p, 8, new Vector3d(tf).mul(1.0), true); debris(p, 5, new Vector3d(tf)); }
        }
    }

    // ---------------------------------------------------------------- music + titles
    private void script(int shot) {
        if (t == -40) fx.overlay(Fx.BLACK, 0);
        if (t == 0) {
            player.playSound(Sound.sound(MUSIC, Sound.Source.MASTER, 1f, 1f), Sound.Emitter.self());
            fx.overlay(Fx.VIGNETTE, 40);
        }
        if (t == 1838) {
            fx.overlay(Fx.BLACK, 60);
        }
        if (t == 1880) {
            fx.subtitle(Component.text("[AP] ", NamedTextColor.RED).decorate(TextDecoration.BOLD)
                    .append(Component.text(Fx.smallCaps("the battle above the purge"), NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false)));
        }
        // flak field during battle shots (orange bursts, like anti-fighter fire)
        if (t > 30 && t < 1830 && shot != 6 && shot != 8 && shot != 12 && t % 7 == 0) {
            Vector3d ahead = dirFromYawPitch(camYaw, camPitch).mul(40 + rnd.nextDouble() * 90).add(C).add((rnd.nextDouble() - 0.5) * 70, (rnd.nextDouble() - 0.5) * 40, (rnd.nextDouble() - 0.5) * 40);
            flak(ahead);
        }
    }

    // ---------------------------------------------------------------- effects simulation
    private void effects() {
        for (Bolt b : bolts) {
            if (b.free) continue;
            b.o.pos.add(b.vel);
            if (--b.life <= 0) {
                Runnable r = b.onEnd;
                freeBolt(b);
                if (r != null) r.run();
            }
        }
        for (Boom b : booms) {
            if (b.age > 60) continue;
            b.age++;
            b.pos.add(b.vel);
            double grow = Math.min(1, b.age / 4.0);
            float s = b.size;
            b.core.pos.set(b.pos); b.mid.pos.set(b.pos); b.out.pos.set(b.pos);
            b.core.rot.rotateY(0.05f); b.mid.rot.rotateX(0.03f); b.out.rot.rotateZ(0.02f);
            b.core.scale = (float) (s * 0.55 * grow * Math.max(0, 1 - Math.max(0, b.age - 6) / 8.0));
            b.mid.scale = (float) (s * 0.85 * grow * Math.max(0, 1 - Math.max(0, b.age - 10) / 14.0));
            b.out.scale = (float) (s * (grow + Math.min(0.4, b.age / 60.0)) * Math.max(0, 1 - Math.max(0, b.age - 30) / 30.0));
            if (b.age == 12 && !b.smokeSet) { b.out.e.setItemStack(model("smoke")); b.smokeSet = true; }
            b.core.visible = b.core.scale > 0.01; b.mid.visible = b.mid.scale > 0.01; b.out.visible = b.out.scale > 0.01;
            if (b.age > 60) { b.core.visible = b.mid.visible = b.out.visible = false; }
        }
        for (Piece p : pieces) {
            if (p.age > p.life) { if (p.o.visible) p.o.visible = false; continue; }
            p.age++;
            p.o.pos.add(p.vel);
            if (p.kind.equals("flak")) {
                p.o.scale = (float) (p.spin * (p.age < 3 ? p.age / 3.0 : Math.max(0, 1 - (p.age - 3) / 9.0)));
            } else if (p.kind.equals("debris")) {
                p.o.rot.rotateAxis((float) p.spin, (float) p.axis.x, (float) p.axis.y, (float) p.axis.z);
            }
            p.o.visible = p.age <= p.life && p.o.scale > 0.01;
        }
    }

    private Bolt spawnBolt(boolean ap, Vector3d from, Vector3d vel, int life, float len) {
        for (Bolt b : bolts) {
            if (!b.free || b.ap != ap) continue;
            b.free = false;
            b.o.visible = true;
            b.o.pos.set(from);
            b.o.snapNext = true;
            b.vel.set(vel);
            b.life = life;
            b.onEnd = null;
            b.o.scale = len;
            b.o.face(vel, 0);
            if (from.distance(C) < 60 && rnd.nextInt(3) == 0) sound(from, ap ? "apcs:sfx.laser_ap" : "apcs:sfx.laser_en", 1.2f, 0.9f + rnd.nextFloat() * 0.25f);
            return b;
        }
        return null;
    }

    private void freeBolt(Bolt b) { b.free = true; b.o.visible = false; b.onEnd = null; }

    private void fire(Obj ship, boolean ap, double speed, double spread) {
        Vector3d f = ship.fwd().add((rnd.nextDouble() - 0.5) * spread, (rnd.nextDouble() - 0.5) * spread, 0).normalize();
        Vector3d from = ship.world(rnd.nextBoolean() ? 2.6 : -2.6, 0, 2);
        spawnBolt(ap, from, f.mul(speed + 1.5), 22, 2.2f);
    }

    private void killFighter(Fighter f) {
        Vector3d p = new Vector3d(f.o.pos);
        boom(p, 7 + rnd.nextDouble() * 3, new Vector3d(f.lastFwd).mul(0.6), p.distance(C) < 120);
        debris(p, 3, new Vector3d(f.lastFwd).mul(0.8));
        f.o.visible = false;
        f.deadUntil = t + 50 + rnd.nextInt(40);
    }

    private void boom(Vector3d at, double size, Vector3d vel, boolean loud) {
        Boom best = null;
        for (Boom b : booms) if (b.age > 60) { best = b; break; }
        if (best == null) { best = booms.get(0); for (Boom b : booms) if (b.age > best.age) best = b; }
        best.pos.set(at);
        best.core.snapNext = best.mid.snapNext = best.out.snapNext = true;
        best.vel.set(vel == null ? new Vector3d() : vel);
        best.size = (float) size;
        best.age = 0;
        if (best.smokeSet) { best.out.e.setItemStack(model("fire_out")); best.smokeSet = false; }
        best.core.rot.set(orient(new Vector3d(rnd.nextDouble() - 0.5, rnd.nextDouble() - 0.5, rnd.nextDouble() - 0.5).add(0, 0, 0.01), rnd.nextDouble() * 6));
        best.mid.rot.set(orient(new Vector3d(rnd.nextDouble() - 0.5, 1, rnd.nextDouble() - 0.5), rnd.nextDouble() * 6));
        best.out.rot.set(orient(new Vector3d(1, rnd.nextDouble() - 0.5, rnd.nextDouble() - 0.5), rnd.nextDouble() * 6));
        double dist = at.distance(C);
        if (size >= 15) sound(at, "apcs:sfx.explosion_big", (float) Math.min(4, size / 10), 0.9f + rnd.nextFloat() * 0.2f);
        else if (dist < 130 || loud) sound(at, "apcs:sfx.explosion_small", 2f, 0.9f + rnd.nextFloat() * 0.25f);
        if (dist < 70) {
            Location l = real(at);
            particle(Particle.FLASH, l, 1, 0, Color.fromRGB(255, 160, 60));
            particle(Particle.LAVA, l, 6, size * 0.15, null);
            if (dist < 30) cam.shake = Math.max(cam.shake, 0.35);
        }
    }

    private void debris(Vector3d at, int n, Vector3d baseVel) {
        int made = 0;
        for (Piece p : pieces) {
            if (made >= n) break;
            if (!p.kind.equals("debris") || p.age <= p.life) continue;
            p.age = 0; p.life = 50 + rnd.nextInt(30);
            p.o.pos.set(at);
            p.o.snapNext = true;
            p.vel.set(baseVel).add((rnd.nextDouble() - 0.5) * 1.6, (rnd.nextDouble() - 0.5) * 1.6, (rnd.nextDouble() - 0.5) * 1.6);
            p.axis.set(rnd.nextDouble() - 0.5, rnd.nextDouble() - 0.5, rnd.nextDouble() - 0.5).normalize();
            p.spin = 0.1 + rnd.nextDouble() * 0.25;
            p.o.scale = 1.2f + rnd.nextFloat() * 2.5f;
            p.o.visible = true;
            made++;
        }
    }

    private void flak(Vector3d at) {
        for (Piece p : pieces) {
            if (!p.kind.equals("flak") || p.age <= p.life) continue;
            p.age = 0; p.life = 12;
            p.o.pos.set(at); p.o.snapNext = true; p.vel.set(0, 0, DRIFT);
            p.spin = 2.5 + rnd.nextDouble() * 3;
            p.o.scale = 0.01f;
            p.o.visible = true;
            if (at.distance(C) < 70) sound(at, "apcs:sfx.flak", 1.4f, 0.9f + rnd.nextFloat() * 0.3f);
            return;
        }
    }

    /** thin bright dust streaks that rush past the camera (speed feel) */
    private void streaks(int n) {
        Vector3d v = new Vector3d(camVel);
        if (v.lengthSquared() < 0.5) return;
        Vector3d dir = new Vector3d(v).normalize();
        int made = 0;
        for (Piece p : pieces) {
            if (made >= n) break;
            if (!p.kind.equals("streak") || p.age <= p.life) continue;
            p.age = 0; p.life = 14;
            p.o.pos.set(C).add(new Vector3d(dir).mul(30 + rnd.nextDouble() * 20)).add((rnd.nextDouble() - 0.5) * 18, (rnd.nextDouble() - 0.5) * 12, (rnd.nextDouble() - 0.5) * 18);
            p.vel.set(0, 0, 0);
            p.o.snapNext = true;
            p.o.face(dir, 0);
            p.o.scale = 4f;
            p.o.visible = true;
            made++;
        }
    }

    // ---------------------------------------------------------------- helpers
    private Location real(Vector3d v) {
        return new Location(w, origin.getX() + (v.x - C.x), origin.getY() + (v.y - C.y), origin.getZ() + (v.z - C.z));
    }

    private void sound(Vector3d at, String key, float vol, float pitch) {
        player.playSound(real(at), key, SoundCategory.MASTER, vol, pitch);
    }

    private void player_sound(String key, float vol, float pitch) {
        player.playSound(Sound.sound(Key.key(key.substring(0, key.indexOf(':')), key.substring(key.indexOf(':') + 1)), Sound.Source.MASTER, vol, pitch), Sound.Emitter.self());
    }

    private <T> void particle(Particle type, Location l, int count, double spread, T data) {
        ParticleBuilder b = new ParticleBuilder(type).location(l).count(count).offset(spread, spread, spread).extra(0).receivers(player).force(true);
        if (data != null) b.data(data);
        b.spawn();
    }

    private static Vector3d lerp(Vector3d a, Vector3d b, double k) { return new Vector3d(a).lerp(b, k); }

    private static float yaw(Vector3d from, Vector3d to) {
        return (float) Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
    }

    private static float pitch(Vector3d from, Vector3d to) {
        double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
        return (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
    }

    private static Vector3d dirFromYawPitch(float yaw, float pitch) {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        return new Vector3d(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
    }
}
