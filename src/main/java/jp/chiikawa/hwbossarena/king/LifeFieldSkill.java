package jp.chiikawa.hwbossarena.king;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import jp.chiikawa.hwbossarena.ConsoleLog;
import jp.chiikawa.hwbossarena.FightTracker;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/** hw-kingdoom.sk 2021–2146. Uses the executable 1.5%/7.5% values rather than the older comment. */
final class LifeFieldSkill {
    private final KingContext c;
    LifeFieldSkill(KingContext c) { this.c = c; }
    void cast(String uuid) {
        if (!(c.entity(uuid, EntityType.WITHER_SKELETON) instanceof LivingEntity king)) return;
        List<Location> centers = new ArrayList<>();
        Location center = c.center();
        for (int attempt = 0; attempt < c.i("king.lifefield.placement-attempts") && centers.size() < c.i("king.lifefield.circles"); attempt++) {
            double a = Math.toRadians(KingContext.random(0, 360)), r = KingContext.random(c.d("king.lifefield.min-radius"), c.d("king.lifefield.max-radius"));
            Location l = center.clone().add(r * Math.cos(a), 0, r * Math.sin(a));
            if (c.air(l.getX(), l.getY(), l.getZ()) && !c.air(l.getX(), l.getY() - 1, l.getZ())
                    && c.clearPath(center.getX(), center.getZ(), l.getX(), l.getZ()) && centers.stream().noneMatch(v -> v.distance(l) < c.d("king.lifefield.min-spacing"))) centers.add(l);
        }
        if (centers.isEmpty()) return;
        for (Location l : centers) ConsoleLog.emit("HWFIELD|" + KingContext.number(l.getX()) + "|" + KingContext.number(l.getZ()));
        c.plugin.dispatch("hwfield start " + centers.stream().map(l -> KingContext.number(l.getX()) + "," + KingContext.number(l.getZ())).collect(Collectors.joining(";")));
        tick(king, centers, 1);
    }
    private boolean inside(Location at, List<Location> centers, double radiusSquared) {
        for (Location center : centers) {
            double x = at.getX() - center.getX(), z = at.getZ() - center.getZ();
            if (x * x + z * z <= radiusSquared) return true;
        }
        return false;
    }
    private void tick(LivingEntity king, List<Location> centers, int t) {
        if (t > c.i("king.lifefield.warning-frames")) { resolve(king, centers); return; }
        if (!c.fight.active()) { c.plugin.dispatch("hwfield end"); return; }
        for (Location center : centers) {
            for (double a = 0; a < 360; a += 3.6) {
                double r = Math.toRadians(a);
                KingContext.particle(Particle.END_ROD, center.clone().add(c.d("king.lifefield.safe-radius") * Math.cos(r), 0.2, c.d("king.lifefield.safe-radius") * Math.sin(r)), 0, true);
            }
            if (t % 2 == 0) for (int h = 1; h <= 4; h++) KingContext.particle(Particle.END_ROD, center.clone().add(0, 0.5 + h * 0.7, 0), 0, true);
        }
        for (int n = 0; n < 30; n++) {
            double a = Math.toRadians(KingContext.random(0, 360)), r = Math.sqrt(KingContext.random(0, 1)) * 60;
            Location l = c.center().add(r * Math.cos(a), 0.2, r * Math.sin(a));
            if (!inside(l, centers, 20)) KingContext.particle(Particle.FLAME, l, 0, true);
        }
        if (t % 4 == 0) for (Player p : c.fight.arenaPlayers()) p.sendActionBar(c.plugin.component("&4&l生気の陣 &f" + KingContext.number(Math.max(0, (c.i("king.lifefield.warning-frames") - t) * c.i("king.lifefield.frame-ticks") / 20.0)) + " 秒 &7（光る円の中へ）"));
        c.later(c.i("king.lifefield.frame-ticks"), () -> tick(king, centers, t + 1));
    }
    private void resolve(LivingEntity king, List<Location> centers) {
        c.plugin.dispatch("hwfield end");
        if (king.isDead()) return;
        double heal = 0, hf = 1;
        int n = c.fight.arenaPlayers().size();
        for (Player p : c.world().getPlayers()) if (c.fight.deadPlayers().contains(p.getUniqueId())) n++;
        if (n >= c.i("king.lifefield.large-party-players")) hf = c.d("king.lifefield.large-party-heal-multiplier");
        for (Player p : c.fight.arenaPlayers()) if (!inside(p.getLocation(), centers, c.d("king.lifefield.safe-radius") * c.d("king.lifefield.safe-radius"))) {
            c.fight.trueDamage().trueDamage(p, FightTracker.maxHealth(p) * c.d("king.lifefield.max-hp-ratio"), "生気を吸われた！（円の外にいた）");
            if (!c.current()) return;
            double h = Math.min(KingContext.maxHealth(king) * c.d("king.lifefield.heal-per-player-ratio") * hf, KingContext.maxHealth(king) * c.d("king.lifefield.heal-cap-ratio") * hf - heal);
            if (h > 0) {
                heal += h; KingContext.heal(king, h);
                ConsoleLog.emit("HWHEAL|lifefield|" + KingContext.number(h) + "|" + p.getName());
            }
        }
        KingContext.sound(king, "entity.warden.sonic_boom", 2, 0.6f);
    }
}
