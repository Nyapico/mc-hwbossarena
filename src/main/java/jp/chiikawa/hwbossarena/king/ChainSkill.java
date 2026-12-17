package jp.chiikawa.hwbossarena.king;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import jp.chiikawa.hwbossarena.FightTracker;
import jp.chiikawa.hwbossarena.TrueDamage;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

/** hw-kingdoom.sk 82–219: pairs, teams, 80 scans with a final 5-tick wait. */
final class ChainSkill {
    private final KingContext c;
    private MarkSkill mark;
    private long started;
    private String pairs;
    private int teams;
    private static final String[] COLORS = {"red", "blue", "green", "yellow", "aqua", "light_purple", "gold", "white",
            "dark_aqua", "dark_green", "dark_red", "dark_blue", "dark_purple", "gray", "dark_gray", "black"};
    ChainSkill(KingContext c) { this.c = c; }
    void setMark(MarkSkill mark) { this.mark = mark; }
    boolean recent() { return KingContext.recent(started, c.i("king.chain.status-ms")); }
    String status() { return recent() ? pairs : null; }

    void cast() {
        if (recent() || mark.recent()) return;
        List<Player> players = c.fight.seenPlayers();
        Collections.shuffle(players);
        if (players.size() < 2) return;
        started = System.currentTimeMillis();
        pairs = null;
        for (Player p : c.world().getPlayers()) {
            c.plugin.text(p, "&4&l呪いの鎖！ &7光っている相方から 12 マスより離れるな！（伸びきると引き寄せられる！）");
            p.playSound(p.getLocation(), "block.chain.break", org.bukkit.SoundCategory.MASTER, 2, 0.5f);
        }
        List<Pair> run = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (int i = 1; i <= players.size() / 2; i++) {
            Player a = players.get(i * 2 - 2), b = players.get(i * 2 - 1);
            Location to = a.getLocation();
            to.setYaw(b.getLocation().getYaw()); to.setPitch(b.getLocation().getPitch());
            b.teleport(to);
            KingContext.sound(to, "block.chain.place", 1, 0.6f);
            String team = "hwchain" + i;
            c.plugin.dispatch("team remove " + team);
            c.plugin.dispatch("team add " + team);
            c.plugin.dispatch("team modify " + team + " color " + COLORS[(i - 1) % 16]);
            c.plugin.dispatch("team join " + team + " " + a.getName());
            c.plugin.dispatch("team join " + team + " " + b.getName());
            teams = Math.max(teams, i);
            names.add(a.getName() + "-" + b.getName());
            pairs = String.join(",", names);
            a.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, c.i("king.chain.duration-ticks"), 0));
            b.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, c.i("king.chain.duration-ticks"), 0));
            c.plugin.text(a, "&4&l呪いの鎖 &7— &f" + b.getName() + " &7と 20 秒つながれた。&c12 マスを超えるとダメージを受けて引き戻される！");
            c.plugin.text(b, "&4&l呪いの鎖 &7— &f" + a.getName() + " &7と 20 秒つながれた。&c12 マスを超えるとダメージを受けて引き戻される！");
            run.add(new Pair(a, b));
        }
        tick(run, 0);
    }

    private void tick(List<Pair> run, int tick) {
        if (tick >= c.i("king.chain.frames")) {
            for (int i = 0; i < run.size(); i++) {
                c.plugin.dispatch("team remove hwchain" + (i + 1));
                Pair p = run.get(i);
                if (!p.done) {
                    c.plugin.text(p.a, "&7呪いの鎖が解けた。");
                    c.plugin.text(p.b, "&7呪いの鎖が解けた。");
                }
            }
            return;
        }
        for (Pair p : run) {
            if (p.done) continue;
            Player a = p.a, b = p.b;
            if (!a.isOnline() || !b.isOnline()) p.done = true;
            else if (a.isDead()) { p.done = true; c.plugin.text(b, "&7相方が倒れ、呪いの鎖が解けた。"); }
            else if (b.isDead()) { p.done = true; c.plugin.text(a, "&7相方が倒れ、呪いの鎖が解けた。"); }
            else if (!TrueDamage.playable(a) || !TrueDamage.playable(b) || !a.getWorld().equals(b.getWorld())) p.done = true;
            else {
                double distance = a.getLocation().distance(b.getLocation());
                if (p.cooldown > 0) p.cooldown--;
                if (distance > c.d("king.chain.max-distance") && p.cooldown <= 0) {
                    p.cooldown = c.i("king.chain.hit-cooldown-frames");
                    c.fight.trueDamage().trueDamage(a, FightTracker.maxHealth(a) * c.d("king.chain.max-hp-ratio"), "呪いの鎖が伸び切った！ 引き戻される");
                    c.fight.trueDamage().trueDamage(b, FightTracker.maxHealth(b) * c.d("king.chain.max-hp-ratio"), "呪いの鎖が伸び切った！ 引き戻される");
                    yank(a, b, distance); yank(b, a, distance);
                }
                if (distance > 0) {
                    Location from = a.getLocation().add(0, 1, 0);
                    Vector vector = b.getLocation().add(0, 1, 0).toVector().subtract(from.toVector());
                    int steps = Math.max(1, (int) Math.ceil(distance / 0.3));
                    for (int k = 0; k <= steps; k++)
                        KingContext.particle(distance > 7.5 ? Particle.FLAME : Particle.SOUL_FIRE_FLAME,
                                from.clone().add(vector.clone().multiply((double) k / steps)), 0, true);
                }
            }
        }
        c.later(c.i("king.chain.frame-ticks"), () -> tick(run, tick + 1));
    }

    private void yank(Player p, Player to, double distance) {
        Vector v = to.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0).normalize();
        p.setVelocity(v.multiply(Math.min(c.d("king.chain.pull-max"), distance * c.d("king.chain.pull-per-distance"))).setY(c.d("king.chain.pull-y")));
        KingContext.sound(p, "block.chain.break", 1.5f, 0.6f);
    }
    void cleanup(boolean wipe) {
        // Wipe removes 1–16 before the mob cleanup, exactly as in Skript.
        for (int i = wipe ? 17 : 1; i <= Math.max(16, teams); i++) c.plugin.dispatch("team remove hwchain" + i);
        teams = 0; started = 0; pairs = null;
    }
    private static final class Pair {
        final Player a, b;
        boolean done;
        int cooldown;
        Pair(Player a, Player b) { this.a = a; this.b = b; }
    }
}
