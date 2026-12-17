package jp.chiikawa.hwbossarena.king;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** hw-kingdoom.sk 594–649. The source is set only across the synchronous damage event. */
final class ChainHitSkill {
    private final KingContext c;
    private final Map<String, Long> last = new HashMap<>();
    ChainHitSkill(KingContext c) { this.c = c; }
    void cast(String uuid, double damage, String who) {
        String key = who.toLowerCase(Locale.ENGLISH); // Skript variable keys ignore case.
        if (KingContext.recent(last.getOrDefault(key, 0L), c.i("king.chainhit.cooldown-ms"))) return;
        last.put(key, System.currentTimeMillis());
        UUID id = KingContext.uuid(uuid);
        Player current = id == null ? null : Bukkit.getPlayer(id);
        if (current == null) return;
        Set<UUID> done = new HashSet<>();
        done.add(id);
        tick(current, damage, done, 1);
    }
    private void tick(Player current, double damage, Set<UUID> done, int n) {
        if (n > c.i("king.chainhit.max-jumps")) return;
        Player next = null;
        double best = 99;
        for (Player p : c.fight.arenaPlayers()) {
            if (done.contains(p.getUniqueId()) || !p.getWorld().equals(current.getWorld())) continue;
            double distance = p.getLocation().distance(current.getLocation());
            if (distance <= c.d("king.chainhit.range") && distance < best) { best = distance; next = p; }
        }
        if (next == null) return;
        double amount = damage * c.d("king.chainhit.multiplier");
        Location from = current.getLocation().add(0, 1, 0);
        Vector v = next.getLocation().add(0, 1, 0).toVector().subtract(from.toVector());
        for (int j = 0; j <= 6; j++) {
            Location point = from.clone().add(v.clone().multiply(j / 6.0));
            KingContext.particle(Particle.ELECTRIC_SPARK, point, 1, false);
            KingContext.particle(Particle.FLAME, point, 0, true);
        }
        KingContext.sound(next, "entity.lightning_bolt.impact", 0.6f, 1.6f);
        c.fight.setSource("chainhit");
        try {
            // Skript: damage by amount / 2 hearts -> Bukkit amount HP. Negative values heal.
            if (amount < 0) next.setHealth(Math.min(jp.chiikawa.hwbossarena.FightTracker.maxHealth(next), next.getHealth() - amount));
            else next.damage(amount);
        } finally { c.fight.setSource(null); }
        c.plugin.text(next, "&6大王の一撃が連鎖した！ &7(" + n + " 回目)");
        done.add(next.getUniqueId());
        Player target = next;
        c.later(c.i("king.chainhit.jump-ticks"), () -> tick(target, amount, done, n + 1));
    }
    void cleanup() { last.clear(); }
}
