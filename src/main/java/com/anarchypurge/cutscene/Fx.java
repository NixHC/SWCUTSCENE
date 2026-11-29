package com.anarchypurge.cutscene;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.Random;

/** Sounds, particles, cinematic overlays and subtitles for one viewer. */
public final class Fx {
    public static final String BLACK = "", VIGNETTE = "", RED = "", WHITE = "", HAZE = "";
    private static final Key FONT = Key.key("apcs", "overlay");

    private final Player p;
    private final World w;
    private final boolean pack;
    public final Random rnd = new Random();

    private String overlay = null;
    private int overlayAge = 0;
    private Component subtitle = Component.empty();

    public Fx(Player p, World w, boolean pack) { this.p = p; this.w = w; this.pack = pack; }

    public boolean pack() { return pack; }

    // ---------------- sound ----------------
    public void sound(Vector at, String key, float vol, float pitch) {
        p.playSound(new Location(w, at.getX(), at.getY(), at.getZ()), key, SoundCategory.MASTER, vol, pitch);
    }

    /** Non-positional (plays at the camera). */
    public void sound(String key, float vol, float pitch) {
        p.playSound(p.getLocation(), key, SoundCategory.MASTER, vol, pitch);
    }

    // ---------------- particles ----------------
    public void particle(Particle type, Vector at, int count, double spread, double speed) {
        p.spawnParticle(type, at.getX(), at.getY(), at.getZ(), count, spread, spread, spread, speed);
    }

    public void dust(Vector at, int count, double spread, Color c, float size) {
        p.spawnParticle(Particle.DUST, at.getX(), at.getY(), at.getZ(), count, spread, spread, spread, 0, new Particle.DustOptions(c, size));
    }

    public void flash(Vector at, Color c) {
        p.spawnParticle(Particle.FLASH, at.getX(), at.getY(), at.getZ(), 1, 0, 0, 0, 0, c);
    }

    public void sparks(Vector at, int n) {
        particle(Particle.ELECTRIC_SPARK, at, n, 0.15, 0.35);
        particle(Particle.LAVA, at, Math.max(1, n / 8), 0.05, 0);
        particle(Particle.CRIT, at, n / 2, 0.1, 0.5);
    }

    public void smoke(Vector at, int n, double spread) {
        particle(Particle.LARGE_SMOKE, at, n, spread, 0.01);
    }

    // ---------------- overlays (titles with a full-screen font glyph) ----------------
    public void overlay(String glyph, int fadeIn) {
        if (!pack) {
            if (BLACK.equals(glyph)) p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 60, 0, false, false, false));
            else p.removePotionEffect(PotionEffectType.BLINDNESS);
            overlay = glyph;
            return;
        }
        overlay = glyph;
        overlayAge = 0;
        sendOverlay(fadeIn);
    }

    public void subtitle(Component c) {
        subtitle = c == null ? Component.empty() : c;
        if (pack) { overlayAge = 0; sendOverlay(0); }
        else p.showTitle(Title.title(Component.empty(), subtitle, Title.Times.times(Duration.ZERO, Duration.ofSeconds(4), Duration.ofMillis(500))));
    }

    public void clearOverlay(int fadeOutTicks) {
        overlay = null;
        if (pack) p.showTitle(Title.title(Component.text(" "), Component.empty(), Title.Times.times(Duration.ZERO, Duration.ofMillis(50), ticks(fadeOutTicks))));
        p.removePotionEffect(PotionEffectType.BLINDNESS);
    }

    private void sendOverlay(int fadeIn) {
        if (overlay == null) return;
        Component main = Component.text(overlay).font(FONT).color(NamedTextColor.WHITE).shadowColor(ShadowColor.none());
        p.showTitle(Title.title(main, subtitle, Title.Times.times(ticks(fadeIn), Duration.ofSeconds(5), ticks(10))));
    }

    /** keep the overlay on screen */
    public void tick() {
        if (overlay == null) return;
        if (!pack) {
            if (BLACK.equals(overlay) && overlayAge++ % 40 == 0)
                p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 60, 0, false, false, false));
            return;
        }
        if (++overlayAge >= 60) { overlayAge = 0; sendOverlay(0); }
    }

    private static Duration ticks(int t) { return Duration.ofMillis(t * 50L); }

    // ---------------- subtitles / dialogue ----------------
    public void line(String speaker, String text) {
        Component c = Component.text(smallCaps(speaker) + ": ", TextColor.color(0x8A8D80))
                .append(Component.text(smallCaps(text), TextColor.color(0xE6E2D6)).decorate(TextDecoration.ITALIC));
        p.sendActionBar(c);
    }

    public void clearLine() { p.sendActionBar(Component.empty()); }

    public static String smallCaps(String s) {
        String from = "abcdefghijklmnopqrstuvwxyz";
        String to = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";
        StringBuilder b = new StringBuilder();
        for (char ch : s.toLowerCase().toCharArray()) {
            int i = from.indexOf(ch);
            b.append(i >= 0 ? to.charAt(i) : ch);
        }
        return b.toString();
    }
}
