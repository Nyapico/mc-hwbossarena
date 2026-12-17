package jp.chiikawa.hwbossarena.queen;

import java.util.ArrayDeque;
import java.util.Deque;
import jp.chiikawa.hwbossarena.HwBossArena;
import jp.chiikawa.hwbossarena.TrueDamage;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;

/** 張り付き対策。灼けは呪い・夜明け倍率を通さずTrueDamageへ渡す。 */
final class QueenPressure {
    private final HwBossArena plugin;
    private final QueenGimmicks gimmicks;
    private record Hit(int tick, double damage) {}
    private final Deque<Hit> hits = new ArrayDeque<>();
    private int scorchAt, armorEnd, armorReady;
    private double reduction;
    private static final Color SILVER = Color.fromRGB(205, 215, 230);

    QueenPressure(HwBossArena plugin, QueenGimmicks gimmicks) {
        this.plugin = plugin; this.gimmicks = gimmicks;
    }
    double meleeMultiplier() {
        return gimmicks.now() < armorEnd ? 1 - reduction : 1;
    }
    void melee(double damage) {
        int t = gimmicks.now();
        if (gimmicks.moonfallActive() || t < armorReady || !(damage > 0) || !Double.isFinite(damage)) return;
        prune(t);
        hits.addLast(new Hit(t, damage));
    }
    private void prune(int t) {
        int window = gimmicks.ticks("armor.window-seconds", 5);
        while (!hits.isEmpty() && t - hits.peekFirst().tick() >= window) hits.removeFirst();
    }
    void armor(String trigger) {
        int t = gimmicks.now();
        if (gimmicks.moonfallActive() || t < armorReady) return;
        armorEnd = t + gimmicks.ticks("armor.duration-seconds", 6);
        armorReady = armorEnd + gimmicks.ticks("armor.cooldown-seconds", 10);
        reduction = Math.min(1, gimmicks.n("armor.melee-reduction", .6));
        hits.clear();
        Location at = gimmicks.queen().getLocation();
        for (int i = 0; i < 24; i++) {
            double a = i * Math.PI * 2 / 24, x = Math.cos(a), z = Math.sin(a);
            QueenParticles.emit(at.clone().add(x, 1, z), Particle.END_ROD, 0, x, .05, z, .18, null);
        }
        at.getWorld().playSound(at, "block.amethyst_block.resonate", 1, 1.3f);
        gimmicks.log("Armor", "trigger=" + trigger + "|durationTicks=" + (armorEnd-t) + "|reduction=" + reduction);
    }
    void tick(int t) {
        if (armorEnd != 0 && t >= armorEnd) { armorEnd = 0; gimmicks.log("ArmorResult", "end"); }
        prune(t);
        if (t >= armorReady && !hits.isEmpty()) {
            double max = gimmicks.queen().getAttribute(Attribute.MAX_HEALTH).getValue();
            if (hits.stream().mapToDouble(Hit::damage).sum() >= max * gimmicks.n("armor.threshold-ratio", .05)) armor("melee");
        }
        Location at = gimmicks.queen().getLocation();
        if (t < armorEnd && t % 5 == 0) {
            QueenParticles.dust(at.clone().add(0, 1, 0), SILVER, 2, .6);
            QueenParticles.rise(at.clone().add(0, .4, 0), Particle.END_ROD, 2, .035);
        }
        double radius = gimmicks.n("scorch.radius", 3);
        if (t % 5 == 0) {
            // 径方向へ位置も進め、薄い深紅の流れを足元から半径の縁まで示す。
            for (int i = 0; i < 12; i++) {
                double a = i * Math.PI * 2 / 12, x = Math.cos(a), z = Math.sin(a);
                double r = radius * (1 + Math.floorMod(t / 5, 6)) / 6.0;
                QueenParticles.emit(at.clone().add(x*r, .15, z*r), Particle.DUST, 0, x, 0, z, .08,
                        new Particle.DustOptions(QueenParticles.CRIMSON, .6f));
            }
        }
        if (scorchAt == 0) { scorchAt = t + 10; return; }
        if (t < scorchAt) return;
        scorchAt = t + 10;
        var nearby = gimmicks.queen().getWorld().getPlayers().stream()
                .filter(p -> p.isOnline() && !p.isDead() && p.getHealth() > 0 && TrueDamage.playable(p))
                .filter(p -> p.getLocation().distanceSquared(at) <= radius*radius).toList();
        if (nearby.isEmpty()) return;
        double perSecond = Math.min(gimmicks.n("scorch.max-ratio", .05), gimmicks.n("scorch.base-ratio", .02)
                + gimmicks.n("scorch.per-player-ratio", .01) * (nearby.size()-1));
        String previous = plugin.fight().source();
        plugin.fight().setSource("scorch");
        try { for (Player p : nearby) plugin.fight().trueDamage().quiet(p, gimmicks.erosion.originalMax(p) * perSecond / 2 * gimmicks.veteranDamage()); }
        finally { plugin.fight().setSource(previous); }
        gimmicks.log("Scorch", "players=" + nearby.size() + "|perSecond=" + perSecond + "|pulse=" + perSecond/2);
    }
    void cleanup() { hits.clear(); scorchAt = armorEnd = armorReady = 0; reduction = 0; }
}
