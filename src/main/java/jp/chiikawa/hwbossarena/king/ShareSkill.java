package jp.chiikawa.hwbossarena.king;

import java.util.List;
import jp.chiikawa.hwbossarena.TrueDamage;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

/** hw-kingdoom.sk 1312–1380. Horizontal circle; the final check uses the last sampled location. */
final class ShareSkill {
    private final KingContext c;
    ShareSkill(KingContext c) { this.c = c; }
    void cast() {
        List<Player> ps = c.fight.arenaPlayers();
        if (ps.isEmpty()) return;
        Player target = KingContext.random(ps);
        for (Player p : c.world().getPlayers()) {
            c.plugin.text(p, "&c&l" + target.getName() + " に炎の円が付いた！ &7（みんなで入ってダメージを分け合え）");
            p.playSound(p.getLocation(), "block.bell.resonate", org.bukkit.SoundCategory.MASTER, 1.5f, 1.4f);
        }
        c.plugin.dispatch("effect give " + target.getName() + " minecraft:glowing 10 0 true");
        tick(target, target.getLocation(), 0);
    }
    private boolean inside(Player p, Location at) {
        double x = p.getLocation().getX() - at.getX(), z = p.getLocation().getZ() - at.getZ();
        return x * x + z * z <= c.d("king.share.radius") * c.d("king.share.radius");
    }
    private void tick(Player target, Location at, int t) {
        if (t >= c.i("king.share.frames")) { explode(at); return; }
        if (!c.fight.active()) return;
        if (!target.isOnline() || target.isDead() || !TrueDamage.playable(target)) {
            for (Player p : c.world().getPlayers()) c.plugin.text(p, "&7炎の円が消えた。");
            return;
        }
        Location sampled = target.getLocation();
        c.state("share", target.getName());
        Location floor = sampled.clone(); floor.setY(c.center().getY());
        for (int a = 0; a < 360; a += 5) {
            double r = Math.toRadians(a);
            KingContext.particle(Particle.FLAME, floor.clone().add(c.d("king.share.radius") * Math.cos(r), 0.2, c.d("king.share.radius") * Math.sin(r)), 0, true);
        }
        List<Player> ps = c.fight.arenaPlayers();
        long count = ps.stream().filter(p -> inside(p, floor)).count();
        for (Player p : ps) p.sendActionBar(c.plugin.component("&c&l炎の円 &f— " + (int) Math.ceil((c.i("king.share.frames") - t - 1) * c.i("king.share.frame-ticks") / 20.0)
                + " 秒後にダメージを分け合う（いま " + count + " 人）"));
        c.later(c.i("king.share.frame-ticks"), () -> tick(target, sampled, t + 1));
    }
    private void explode(Location at) {
        Location floor = at.clone(); floor.setY(c.center().getY());
        List<Player> inside = c.fight.arenaPlayers().stream().filter(p -> inside(p, floor)).toList();
        c.plugin.dispatch("particle minecraft:flame " + KingContext.position(floor.clone().add(0, 0.5, 0)) + " 2.5 0.3 2.5 0.05 200 force");
        KingContext.sound(floor, "entity.generic.explode", 2, 0.8f);
        if (inside.isEmpty()) return;
        double damage = inside.size() == 1 ? c.d("king.share.solo-damage") : c.d("king.share.total-damage") / inside.size();
        for (Player p : inside) {
            c.fight.trueDamage().trueDamage(p, damage, "炎の円 — " + inside.size() + " 人で分け合った（" + KingContext.number(damage) + "）");
            if (!c.current()) return;
        }
    }
}
