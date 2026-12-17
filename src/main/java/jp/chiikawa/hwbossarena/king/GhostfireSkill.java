package jp.chiikawa.hwbossarena.king;

import java.util.List;
import jp.chiikawa.hwbossarena.FightTracker;
import jp.chiikawa.hwbossarena.TrueDamage;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** hw-kingdoom.sk 1232–1311. Each invocation owns its holder and pass cooldown. */
final class GhostfireSkill {
    private final KingContext c;
    GhostfireSkill(KingContext c) { this.c = c; }
    void cast() {
        List<Player> ps = c.fight.arenaPlayers();
        if (ps.isEmpty()) return;
        Player holder = KingContext.random(ps);
        for (Player p : c.world().getPlayers()) {
            c.plugin.text(p, "&5&l鬼火が " + holder.getName() + " に取り憑いた！ &7（触れた人に移る）");
            p.playSound(p.getLocation(), "entity.blaze.ambient", org.bukkit.SoundCategory.MASTER, 1.5f, 0.6f);
        }
        glow(holder);
        new Run(holder).tick();
    }
    private void glow(Player p) { p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, c.i("king.ghostfire.glow-ticks"), 0)); }
    private final class Run {
        Player holder, from;
        int t, passed = -99;
        Run(Player holder) { this.holder = holder; }
        void tick() {
            if (t >= c.i("king.ghostfire.frames")) { explode(); return; }
            t++;
            if (!c.fight.active()) return;
            if (!holder.isOnline() || !TrueDamage.playable(holder)) {
                List<Player> ps = c.fight.arenaPlayers();
                if (ps.isEmpty()) return;
                holder = KingContext.random(ps); glow(holder);
                c.plugin.text(holder, "&5鬼火があなたに移った！");
            }
            for (int k = 0; k < 3; k++) {
                double a = Math.toRadians(t * 30 + k * 120);
                KingContext.particle(Particle.SOUL_FIRE_FLAME, holder.getLocation().add(0.7 * Math.cos(a), 2.1, 0.7 * Math.sin(a)), 0, true);
            }
            holder.sendActionBar(c.plugin.component("&5&l鬼火 &f— 爆発まで " + (int) Math.ceil((c.i("king.ghostfire.frames") - t) * c.i("king.ghostfire.frame-ticks") / 20.0) + " 秒 &7（ほかの人に触れて渡せ）"));
            c.state("ghost", holder.getName());
            if (t - passed >= c.i("king.ghostfire.pass-cooldown-frames")) for (Player p : c.fight.arenaPlayers()) {
                if (p.equals(holder) || KingContext.distance(p, holder) > c.d("king.ghostfire.pass-range") || (p.equals(from) && t - passed < c.i("king.ghostfire.return-cooldown-frames"))) continue;
                from = holder; holder = p; passed = t;
                glow(holder); from.removePotionEffect(PotionEffectType.GLOWING);
                c.plugin.text(holder, "&5鬼火を押し付けられた！");
                KingContext.sound(holder, "entity.blaze.shoot", 1, 1.4f);
                break;
            }
            c.later(c.i("king.ghostfire.frame-ticks"), this::tick);
        }
        void explode() {
            Location at = holder.getLocation();
            String pos = KingContext.position(at.clone().add(0, 1, 0));
            c.plugin.dispatch("particle minecraft:explosion_emitter " + pos + " 0 0 0 0 1 force");
            c.plugin.dispatch("particle minecraft:soul_fire_flame " + pos + " 2 1 2 0.1 120 force");
            KingContext.sound(at, "entity.generic.explode", 2, 0.6f);
            holder.removePotionEffect(PotionEffectType.GLOWING);
            for (Player p : c.fight.arenaPlayers()) {
                if (p.equals(holder)) c.fight.trueDamage().trueDamage(p, FightTracker.maxHealth(p) * c.d("king.ghostfire.holder-max-hp-ratio"), "鬼火が爆発した！");
                else if (KingContext.distance(p.getLocation(), at) <= c.d("king.ghostfire.blast-radius")) {
                    if (!c.normalDamage(p, c.d("king.ghostfire.damage"), "ghostfire")) return;
                    c.plugin.text(p, "&5鬼火の爆発に巻き込まれた！");
                }
                if (!c.current()) return;
            }
        }
    }
}
