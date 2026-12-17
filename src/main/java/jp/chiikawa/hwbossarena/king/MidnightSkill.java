package jp.chiikawa.hwbossarena.king;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** hw-kingdoom.sk 220–371: per-light entrance order and a snapshot before doom. */
final class MidnightSkill {
    private final KingContext c;
    private final Map<UUID, UUID> light = new HashMap<>();
    private final Map<UUID, Long> seqOf = new HashMap<>();
    private final Map<UUID, String> displayState = new HashMap<>();
    private long seq, run;
    private boolean on;
    MidnightSkill(KingContext c) { this.c = c; }

    void safe() {
        c.plugin.dispatch("kill @e[type=block_display,tag=hwsafe]");
        int count = Math.max(1, (c.fight.arenaPlayers().size() + c.i("king.midnight.players-per-light") - 1) / c.i("king.midnight.players-per-light"));
        double offset = KingContext.random(0, 360);
        Location center = c.center();
        for (int i = 0; i < count; i++) {
            double radius = KingContext.random(c.d("king.midnight.min-radius"), c.d("king.midnight.max-radius"));
            double angle = Math.toRadians(offset + i * 360.0 / count + KingContext.random(-c.d("king.midnight.angle-jitter-degrees"), c.d("king.midnight.angle-jitter-degrees")));
            String x = KingContext.number(center.getX() + radius * Math.cos(angle));
            String z = KingContext.number(center.getZ() + radius * Math.sin(angle));
            c.plugin.dispatch("mm m spawn HW_SafeLight 1 " + c.world().getName() + "," + x + "," + KingContext.number(center.getY()) + "," + z);
            c.plugin.dispatch("summon block_display " + x + " " + KingContext.number(center.getY() + 1.4) + " " + z
                    + " {block_state:{Name:\"minecraft:soul_lantern\"},Glowing:1b,glow_color_override:4219135,brightness:{sky:15,block:15},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[-0.6f,0f,-0.6f],scale:[1.2f,1.2f,1.2f]},Tags:[\"hwsafe\"]}");
        }
        for (Player p : c.fight.arenaPlayers()) p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, c.i("king.midnight.darkness-ticks"), 0));
        light.clear(); seqOf.clear(); displayState.clear(); seq = 0; on = true;
        long thisRun = ++run;
        c.later(2, () -> tick(thisRun, 0));
    }

    private void tick(long thisRun, int n) {
        if (n >= c.i("king.midnight.scan-frames")) { on = false; return; }
        if (!on || run != thisRun) return;
        scan(Math.max(0, (int) Math.ceil((c.i("king.midnight.warning-ticks") - n * c.i("king.midnight.frame-ticks")) / 20.0)));
        c.later(c.i("king.midnight.frame-ticks"), () -> tick(thisRun, n + 1));
    }

    private List<Zombie> lightsNear(Location center, double radius) {
        List<Zombie> result = new ArrayList<>();
        for (Entity entity : center.getWorld().getNearbyEntities(center, radius, radius, radius))
            if (entity instanceof Zombie zombie && ChatColor.stripColor(entity.getName()).contains("灯り")
                    && entity.getLocation().distanceSquared(center) <= radius * radius * 1.00001) result.add(zombie);
        return result;
    }

    private void scan(int left) {
        List<Player> players = c.fight.arenaPlayers();
        for (Player p : players) {
            UUID u = p.getUniqueId();
            Zombie nearest = null;
            double best = 99;
            for (Zombie z : lightsNear(p.getLocation(), c.d("king.midnight.safe-radius"))) {
                double d = p.getLocation().distance(z.getLocation());
                if (d < best) { best = d; nearest = z; }
            }
            if (nearest != null) {
                UUID id = nearest.getUniqueId();
                if (!id.equals(light.get(u))) { light.put(u, id); seqOf.put(u, ++seq); }
            } else { light.remove(u); seqOf.remove(u); }
        }
        for (BlockDisplay display : c.world().getEntitiesByClass(BlockDisplay.class)) {
            if (!display.getScoreboardTags().contains("hwsafe")) continue;
            Zombie last = null;
            for (Zombie z : lightsNear(display.getLocation(), 2.5)) last = z;
            if (last == null) continue;
            int count = 0;
            for (Player p : players) if (last.getUniqueId().equals(light.get(p.getUniqueId()))) count++;
            String state = count >= c.i("king.midnight.capacity") ? "off" : count == 1 ? "red" : "blue";
            UUID id = display.getUniqueId();
            if (!state.equals(displayState.get(id))) {
                displayState.put(id, state);
                String data = switch (state) {
                    case "off" -> "{Glowing:0b}";
                    case "red" -> "{Glowing:1b,glow_color_override:16723984}";
                    default -> "{Glowing:1b,glow_color_override:4219135}";
                };
                c.plugin.dispatch("data merge entity " + id + " " + data);
            }
        }
        if (left < 0) return;
        for (Player p : players) {
            String message;
            if (!light.containsKey(p.getUniqueId())) message = "&4&l灯りの外！ &f灯りの輪へ &7— 真夜中まで " + left + " 秒";
            else {
                int rank = rank(p);
                message = rank <= c.i("king.midnight.capacity") ? "&b&l灯りに守られている &f(" + rank + "/" + c.i("king.midnight.capacity") + ") &7— 真夜中まで " + left + " 秒"
                        : "&c&lこの灯りは満員！ &f別の灯りへ &7— 真夜中まで " + left + " 秒";
            }
            p.sendActionBar(c.plugin.component(message));
        }
    }

    private int rank(Player player) {
        UUID u = player.getUniqueId();
        int rank = 1;
        for (Player p : c.fight.arenaPlayers()) {
            UUID v = p.getUniqueId();
            if (!v.equals(u) && java.util.Objects.equals(light.get(v), light.get(u))
                    && seqOf.getOrDefault(v, Long.MAX_VALUE) < seqOf.getOrDefault(u, Long.MIN_VALUE)) rank++;
        }
        return rank;
    }

    void strike() {
        scan(-1); on = false;
        List<Player> out = new ArrayList<>(), full = new ArrayList<>();
        for (Player p : c.fight.arenaPlayers()) {
            if (!light.containsKey(p.getUniqueId())) out.add(p);
            else if (rank(p) > c.i("king.midnight.capacity")) full.add(p);
        }
        for (Player p : out) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, c.i("king.midnight.aftermath-darkness-ticks"), 0));
            c.fight.trueDamage().doom(p, "真夜中 — 灯りの外にいた！");
            if (!c.current()) return;
        }
        for (Player p : full) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, c.i("king.midnight.aftermath-darkness-ticks"), 0));
            c.fight.trueDamage().doom(p, "真夜中 — 灯りが満員だった！（1つの灯りで守られるのは先に入った2人まで）");
            if (!c.current()) return;
        }
        cleanup(false);
    }
    private void removeEntities() {
        c.plugin.dispatch("mm m kill HW_SafeLight");
        c.plugin.dispatch("kill @e[type=block_display,tag=hwsafe]");
        // Console selectors use the console world; also collect displays in the arena itself.
        if (c.world() != null) for (BlockDisplay display : new ArrayList<>(c.world().getEntitiesByClass(BlockDisplay.class)))
            if (display.getScoreboardTags().contains("hwsafe")) display.remove();
    }
    void cleanup(boolean wipe) {
        on = false; run++; seq = 0;
        light.clear(); seqOf.clear(); displayState.clear();
        if (!wipe) removeEntities();
    }
}
