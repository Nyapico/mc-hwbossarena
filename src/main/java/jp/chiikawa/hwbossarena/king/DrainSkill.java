package jp.chiikawa.hwbossarena.king;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** hw-kingdoom.sk 1449–1490. The first damage/heal is frame 4 (tick 15). */
final class DrainSkill {
    private final KingContext c;
    DrainSkill(KingContext c) { this.c = c; }
    void cast(String uuid) {
        if (!(c.entity(uuid, EntityType.WITHER_SKELETON) instanceof LivingEntity king)) return;
        for (Player p : c.world().getPlayers()) {
            c.plugin.text(p, "&4&l大王が魂を吸っている！ &7（20 マスより離れろ）");
            p.playSound(p.getLocation(), "entity.warden.heartbeat", org.bukkit.SoundCategory.MASTER, 2, 0.6f);
        }
        tick(king, 1);
    }
    private void tick(LivingEntity king, int t) {
        if (t > c.i("king.drain.frames") || !c.fight.active() || king.isDead()) return;
        List<Player> connected = new ArrayList<>();
        for (Player p : c.fight.arenaPlayers()) {
            double distance = KingContext.distance(p, king);
            if (distance > c.d("king.drain.range")) continue;
            connected.add(p);
            Location from = king.getLocation().add(0, 2.5, 0);
            Vector v = p.getLocation().add(0, 1, 0).toVector().subtract(from.toVector());
            int n = (int) Math.ceil(distance / 1.2);
            for (int j = 0; j <= n; j++) KingContext.particle(Particle.SOUL, from.clone().add(v.clone().multiply((double) j / Math.max(n, 1))), 0, true);
        }
        for (Player p : connected) p.sendActionBar(c.plugin.component("&4&l魂を吸われている &7— 20 マスより離れろ"));
        if (t % c.i("king.drain.hit-interval-frames") == 0) {
            for (Player p : connected) {
                c.fight.setSource("drain");
                try { c.fight.trueDamage().quiet(p, c.d("king.drain.damage")); }
                finally { c.fight.setSource(null); }
                if (!c.current()) return;
            }
            KingContext.heal(king, KingContext.maxHealth(king) * c.d("king.drain.heal-max-hp-ratio") * connected.size());
        }
        c.later(c.i("king.drain.frame-ticks"), () -> tick(king, t + 1));
    }
}
