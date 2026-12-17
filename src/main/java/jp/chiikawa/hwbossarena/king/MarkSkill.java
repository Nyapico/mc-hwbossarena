package jp.chiikawa.hwbossarena.king;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import jp.chiikawa.hwbossarena.FightTracker;
import jp.chiikawa.hwbossarena.TrueDamage;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** hw-kingdoom.sk 530–593. Twelve immediate rings separated by ten ticks, then explosions. */
final class MarkSkill {
    private final KingContext c;
    private final ChainSkill chain;
    private long started;
    private String names;
    MarkSkill(KingContext c, ChainSkill chain) { this.c = c; this.chain = chain; }
    boolean recent() { return KingContext.recent(started, c.i("king.mark.status-ms")); }
    String status() { return recent() ? names : null; }
    void cast() {
        if (chain.recent() || recent()) return;
        List<Player> players = c.fight.arenaPlayers();
        Collections.shuffle(players);
        if (players.isEmpty()) return;
        started = System.currentTimeMillis();
        names = null;
        for (Player p : c.world().getPlayers()) {
            c.plugin.text(p, "&5&l大王が呪いの印を刻んだ！ &7（光っている人から離れろ）");
            p.playSound(p.getLocation(), "entity.wither.ambient", org.bukkit.SoundCategory.MASTER, 1.5f, 0.6f);
        }
        List<Player> marked = List.copyOf(players.subList(0, (players.size() + c.i("king.mark.player-divisor") - 1) / c.i("king.mark.player-divisor")));
        names = marked.stream().map(Player::getName).collect(Collectors.joining(","));
        for (Player p : marked) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, c.i("king.mark.glow-ticks"), 0));
            p.sendTitle(ChatColor.translateAlternateColorCodes('&', "&5&l呪われた"),
                    ChatColor.translateAlternateColorCodes('&', "&f6 秒後、周りを巻き込んで爆発する — 仲間から離れろ！"), 10, 60, 20);
            p.playSound(p.getLocation(), "entity.elder_guardian.curse", org.bukkit.SoundCategory.MASTER, 1, 0.8f);
        }
        tick(marked, 0);
    }
    private void tick(List<Player> marked, int tick) {
        if (tick >= c.i("king.mark.warning-frames")) {
            for (Player center : marked) if (center.isOnline() && TrueDamage.playable(center)) {
                c.plugin.dispatch("execute at " + center.getName() + " run particle minecraft:explosion_emitter ~ ~1 ~ 0 0 0 0 1 force");
                KingContext.sound(center, "entity.generic.explode", 2, 0.7f);
                for (Player p : c.fight.arenaPlayers())
                    if (!p.equals(center) && p.getWorld().equals(center.getWorld()) && p.getLocation().distance(center.getLocation()) <= c.d("king.mark.radius"))
                        c.fight.trueDamage().trueDamage(p, Math.max(c.d("king.mark.min-damage"), FightTracker.maxHealth(p) * c.d("king.mark.max-hp-ratio")),
                                center.getName() + " の呪いの爆発に巻き込まれた！");
            }
            return;
        }
        for (Player p : marked) if (p.isOnline()) {
            Location center = p.getLocation();
            for (int angle = 0; angle < 360; angle += 15) {
                double radians = Math.toRadians(angle);
                KingContext.particle(Particle.END_ROD, center.clone().add(c.d("king.mark.radius") * Math.cos(radians), 0.2, c.d("king.mark.radius") * Math.sin(radians)), 0, true);
            }
        }
        c.later(c.i("king.mark.frame-ticks"), () -> tick(marked, tick + 1));
    }
    void cleanup() { started = 0; names = null; }
}
