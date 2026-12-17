package jp.chiikawa.hwbossarena.king;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

/** hw-kingdoom.sk 1142–1210. MythicMobs owns stun/other-skill suppression. */
final class BlastSkill {
    private final KingContext c;
    BlastSkill(KingContext c) { this.c = c; }
    void cast(String uuid) {
        Entity king = c.entity(uuid, EntityType.WITHER_SKELETON);
        if (king == null) return;
        for (Player p : c.world().getPlayers()) {
            c.plugin.text(p, "&c&l大王が力を溜めている……");
            p.playSound(p.getLocation(), "entity.warden.sonic_charge", org.bukkit.SoundCategory.MASTER, 2, 0.5f);
        }
        charge(king, 1);
    }
    private void charge(Entity king, int step) {
        if (king.isDead()) return;
        if (step > c.i("king.blast.charge-frames")) { explode(king.getLocation()); return; }
        Location floor = king.getLocation();
        floor.setY(c.center().getY());
        ring(floor, c.d("king.blast.radius"), 2, Particle.FLAME);
        if (step % 2 == 0) {
            ring(floor, 20, 6, Particle.FLAME);
            ring(floor, 10, 6, Particle.SOUL_FIRE_FLAME);
        }
        for (int n = 0; n < step; n++) {
            double angle = Math.toRadians(KingContext.random(0, 360)), radius = KingContext.random(1, 4);
            KingContext.particle(Particle.FLAME, king.getLocation().add(radius * Math.cos(angle), 4 + KingContext.random(0, 2), radius * Math.sin(angle)), 0, true);
        }
        if (step % 4 == 0) KingContext.sound(floor, "block.respawn_anchor.charge", 2, (float) (0.5 + step / 24.0));
        c.later(c.i("king.blast.frame-ticks"), () -> charge(king, step + 1));
    }
    private void ring(Location at, double radius, int step, Particle particle) {
        for (int angle = 0; angle < 360; angle += step) {
            double radians = Math.toRadians(angle);
            KingContext.particle(particle, at.clone().add(radius * Math.cos(radians), 0.3, radius * Math.sin(radians)), 0, true);
        }
    }
    private void explode(Location at) {
        String pos = KingContext.number(at.getX()) + " " + KingContext.number(at.getY() + 1) + " " + KingContext.number(at.getZ());
        c.plugin.dispatch("particle minecraft:explosion_emitter " + pos + " 3 1 3 0 12 force");
        c.plugin.dispatch("particle minecraft:flame " + pos + " 8 1 8 0.3 600 force");
        for (Player p : c.world().getPlayers()) {
            p.playSound(p.getLocation(), "entity.generic.explode", org.bukkit.SoundCategory.MASTER, 4, 0.5f);
            p.playSound(p.getLocation(), "entity.wither.break_block", org.bukkit.SoundCategory.MASTER, 2, 0.5f);
        }
        for (Player p : c.fight.arenaPlayers()) {
            double distance = p.getLocation().distance(at);
            if (distance >= c.d("king.blast.radius")) continue;
            p.setNoDamageTicks(0);
            c.fight.setSource("blast");
            try { p.damage(c.d("king.blast.center-damage") * (1 - distance / c.d("king.blast.radius"))); }
            finally { c.fight.setSource(null); }
            if (!c.current()) return;
            c.plugin.text(p, "&c大爆発に巻き込まれた！");
        }
    }
}
