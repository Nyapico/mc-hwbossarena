package jp.chiikawa.hwbossarena.king;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** hw-kingdoom.sk 700–797. No active check inside either meteor loop. */
final class MeteorSkill {
    private final KingContext c;
    MeteorSkill(KingContext c) { this.c = c; }
    void cast() { if (c.world() != null) choose(0, 0); }
    private void choose(int count, int tries) {
        if (count >= c.i("king.meteor.count")) return;
        Location center = c.center();
        while (++tries <= c.i("king.meteor.placement-attempts")) {
            double angle = Math.toRadians(KingContext.random(0, 360));
            double radius = KingContext.random(0, c.d("king.meteor.spawn-radius"));
            double x = center.getX() + radius * Math.cos(angle), z = center.getZ() + radius * Math.sin(angle);
            if (!c.air(x, c.i("king.meteor.spawn-height"), z)) continue;
            c.plugin.dispatch("hwkingmeteor1 " + KingContext.number(x) + " " + KingContext.number(z));
            int attempts = tries;
            c.later(c.i("king.meteor.spawn-interval-ticks"), () -> choose(count + 1, attempts));
            return;
        }
    }
    void single(double x, double z) {
        if (c.world() == null) return;
        for (int y = c.i("king.meteor.spawn-height"); y > c.i("king.meteor.floor-search-min-y"); y--) {
            if (c.air(x, y - 1, z)) continue;
            Location ground = new Location(c.world(), x, y, z);
            KingContext.sound(ground.clone().add(0, 10, 0), "entity.blaze.shoot", 2, 0.5f);
            fall(ground, 1);
            return;
        }
    }
    private void fall(Location ground, int step) {
        if (step > c.i("king.meteor.fall-frames")) { impact(ground); return; }
        Location at = ground.clone();
        at.setY(c.i("king.meteor.spawn-height") - (c.i("king.meteor.spawn-height") - ground.getY()) * step / c.i("king.meteor.fall-frames"));
        // Literal particle expressions keep Skript's default speed=1; only the ring is speed=0.
        for (Object[] spec : new Object[][]{{Particle.FLAME, 8}, {Particle.LAVA, 3}, {Particle.LARGE_SMOKE, 4}})
            if (jp.chiikawa.hwbossarena.ParticleBudget.keep()) at.getWorld().spawnParticle((Particle) spec[0], at, (int) spec[1], 0, 0, 0, 1, null, false);
        if (step % 3 == 0) ring(ground, c.d("king.meteor.impact-radius"), 0.15, 12);
        c.later(c.i("king.meteor.fall-frame-ticks"), () -> fall(ground, step + 1));
    }
    private void impact(Location ground) {
        String at = KingContext.number(ground.getX()) + " " + KingContext.number(ground.getY() + 0.5) + " " + KingContext.number(ground.getZ());
        c.plugin.dispatch("particle minecraft:explosion_emitter " + at + " 0 0 0 0 1 force");
        c.plugin.dispatch("particle minecraft:lava " + at + " 2 0.5 2 0 60 force");
        KingContext.sound(ground, "entity.generic.explode", 3, 0.6f);
        List<Player> players = c.fight.arenaPlayers();
        Set<UUID> hit = new HashSet<>();
        for (Player p : players) if (p.getLocation().distance(ground) <= c.d("king.meteor.impact-radius")) {
            hit.add(p.getUniqueId());
            c.fight.trueDamage().trueDamage(p, c.d("king.meteor.damage"), "メテオの直撃を受けた！");
            if (!c.current()) return;
        }
        for (Player p : players) if (p.isOnline())
            p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, c.i("king.meteor.jump-ticks"), c.i("king.meteor.jump-amplifier")));
        wave(ground, hit, 1);
    }
    private void wave(Location ground, Set<UUID> hit, int radius) {
        if (radius > c.i("king.meteor.wave-radius")) return;
        ring(ground, radius, 0.35, 360.0 / Math.min(radius * 8, 360));
        for (Player p : c.fight.arenaPlayers()) {
            if (hit.contains(p.getUniqueId()) || !p.isOnGround()) continue;
            Location at = p.getLocation();
            double dy = at.getY() - ground.getY();
            double distance = Math.hypot(at.getX() - ground.getX(), at.getZ() - ground.getZ());
            if (dy < c.d("king.meteor.wave-hit-height") && dy > -c.d("king.meteor.wave-hit-height") && distance <= radius + c.d("king.meteor.wave-hit-front") && distance >= radius - c.d("king.meteor.wave-hit-back")) {
                hit.add(p.getUniqueId());
                c.fight.trueDamage().trueDamage(p, c.d("king.meteor.damage"), "メテオの衝撃波に足をすくわれた！（跳んでかわせ）");
                if (!c.current()) return;
            }
        }
        if (radius % 5 == 0) KingContext.sound(ground, "block.basalt.break", 1.5f, 0.5f);
        c.later(c.i("king.meteor.wave-interval-ticks"), () -> wave(ground, hit, radius + 1));
    }
    private void ring(Location center, double radius, double height, double step) {
        for (double angle = 0; angle < 360; angle += step) {
            double radians = Math.toRadians(angle);
            KingContext.particle(Particle.FLAME, center.clone().add(radius * Math.cos(radians), height, radius * Math.sin(radians)), 0, true);
        }
    }
}
