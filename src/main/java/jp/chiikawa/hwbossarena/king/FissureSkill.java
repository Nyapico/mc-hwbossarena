package jp.chiikawa.hwbossarena.king;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** hw-kingdoom.sk 1381–1448. No active/alive check in the six warning frames. */
final class FissureSkill {
    private final KingContext c;
    FissureSkill(KingContext c) { this.c = c; }
    void cast(String uuid) {
        Entity king = c.entity(uuid, EntityType.WITHER_SKELETON);
        if (king == null) return;
        Location origin = king.getLocation(); origin.setY(c.center().getY());
        double[] ux = new double[c.i("king.fissure.lines")], uz = new double[c.i("king.fissure.lines")];
        for (int i = 0; i < c.i("king.fissure.lines"); i++) {
            double a = Math.toRadians(origin.getYaw() + (i - (c.i("king.fissure.lines") - 1) / 2.0) * c.d("king.fissure.angle-step-degrees"));
            ux[i] = -Math.sin(a); uz[i] = Math.cos(a);
        }
        for (Player p : c.world().getPlayers()) {
            c.plugin.text(p, "&6&l大王が地面を叩き割る！ &7（光る線の上から離れろ）");
            p.playSound(p.getLocation(), "entity.ravager.roar", org.bukkit.SoundCategory.MASTER, 2, 0.6f);
        }
        tick(origin, ux, uz, 0);
    }
    private void tick(Location origin, double[] ux, double[] uz, int t) {
        if (t < c.i("king.fissure.warning-frames")) {
            for (int i = 0; i < c.i("king.fissure.lines"); i++) for (double s = 1; s <= c.d("king.fissure.length"); s += 0.7)
                KingContext.particle(Particle.FLAME, origin.clone().add(ux[i] * s, 0.2, uz[i] * s), 0, true);
            c.later(c.i("king.fissure.frame-ticks"), () -> tick(origin, ux, uz, t + 1));
            return;
        }
        KingContext.sound(origin, "entity.generic.explode", 3, 0.5f);
        for (int i = 0; i < c.i("king.fissure.lines"); i++) for (int s = 4; s <= c.d("king.fissure.length"); s += 6)
            c.plugin.dispatch("particle minecraft:lava " + KingContext.position(origin.clone().add(ux[i] * s, 0.3, uz[i] * s)) + " 0.3 0.1 0.3 0 3 force");
        for (Player p : c.fight.arenaPlayers()) {
            Location at = p.getLocation();
            double x = at.getX() - origin.getX(), z = at.getZ() - origin.getZ();
            boolean hit = false;
            if (at.getY() - c.center().getY() < c.d("king.fissure.hit-height")) for (int i = 0; i < c.i("king.fissure.lines"); i++) {
                double dot = x * ux[i] + z * uz[i], ex = x - ux[i] * dot, ez = z - uz[i] * dot;
                if (dot >= 0 && dot <= c.d("king.fissure.length") && ex * ex + ez * ez <= c.d("king.fissure.hit-radius") * c.d("king.fissure.hit-radius")) hit = true;
            }
            if (hit) {
                if (!c.normalDamage(p, c.d("king.fissure.damage"), "fissure")) return;
                p.setVelocity(new Vector(0, c.d("king.fissure.knockback-y"), 0));
                c.plugin.text(p, "&6地割れに巻き込まれた！");
            }
        }
    }
}
