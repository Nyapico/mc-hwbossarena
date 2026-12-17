package jp.chiikawa.hwbossarena.queen;

import java.util.ArrayDeque;
import java.util.Deque;
import org.bukkit.Color;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Mob;

/** 11-07 案1: 直近の与ダメージが物理か魔法に偏ると、その種類への耐性がつく。軽減した量は戦闘ごとに記録する。 */
final class QueenResist {
    private record Hit(int tick, boolean magic, double amount) {}
    private static final Color SILVER = Color.fromRGB(205, 215, 230);
    private final QueenGimmicks gimmicks;
    private final Deque<Hit> hits = new ArrayDeque<>();
    /** [0]=物理 [1]=魔法。耐性前（防具前）の与ダメージと、耐性で減らした量。 */
    private final double[] dealt = new double[2], saved = new double[2];
    private int logAt;
    private double lastPhysical = -1, lastMagic = -1;

    QueenResist(QueenGimmicks gimmicks) { this.gimmicks = gimmicks; }

    private void prune(int t) {
        int window = gimmicks.ticks("resist.window-seconds", 20);
        while (!hits.isEmpty() && t - hits.peekFirst().tick() >= window) hits.removeFirst();
    }

    /** 0〜1。その種類のダメージに掛ける軽減率。 */
    double resistance(boolean magic) {
        prune(gimmicks.now());
        double physical = 0, magical = 0;
        for (Hit h : hits) { if (h.magic()) magical += h.amount(); else physical += h.amount(); }
        double total = physical + magical;
        Mob queen = gimmicks.queen();
        if (queen == null || !(total > 0)) return 0;
        if (total < queen.getAttribute(Attribute.MAX_HEALTH).getValue() * gimmicks.n("resist.min-window-ratio", .005)) return 0;
        double share = (magic ? magical : physical) / total, threshold = gimmicks.n("resist.threshold", .7);
        if (share <= threshold || threshold >= 1) return 0;
        return Math.max(0, Math.min(1, gimmicks.n("resist.max", .5))) * Math.min(1, (share - threshold) / (1 - threshold));
    }

    void record(boolean magic, double before, double reduced, boolean window) {
        if (!(before > 0) || !Double.isFinite(before)) return;
        if (window) hits.addLast(new Hit(gimmicks.now(), magic, before));
        int i = magic ? 1 : 0;
        dealt[i] += before;
        if (reduced > 0 && Double.isFinite(reduced)) saved[i] += reduced;
    }

    void tick(int t) {
        double physical = resistance(false), magic = resistance(true);
        Mob queen = gimmicks.queen();
        if (queen != null && t % 10 == 0) {
            if (physical > .05) QueenParticles.dust(queen.getLocation().add(0, 1.2, 0), SILVER, (int) Math.ceil(physical * 8), .7);
            if (magic > .05) QueenParticles.dust(queen.getLocation().add(0, 1.2, 0), QueenParticles.PURPLE, (int) Math.ceil(magic * 8), .7);
        }
        if (t < logAt) return;
        logAt = t + gimmicks.ticks("resist.log-interval-seconds", 5);
        if (Math.abs(physical - lastPhysical) < 1e-3 && Math.abs(magic - lastMagic) < 1e-3) return;
        lastPhysical = physical; lastMagic = magic;
        gimmicks.log("Resist", "physical=" + f(physical) + "|magic=" + f(magic)
                + "|physicalSaved=" + f(saved[0]) + "|magicSaved=" + f(saved[1]));
    }

    /** 戦闘の終わりに1行。hwfightlog が拾う。 */
    void summary() {
        if (dealt[0] + dealt[1] <= 0) return;
        gimmicks.log("ResistSummary", "physicalDealt=" + f(dealt[0]) + "|magicDealt=" + f(dealt[1])
                + "|physicalSaved=" + f(saved[0]) + "|magicSaved=" + f(saved[1]));
    }

    void cleanup() {
        summary();
        hits.clear();
        dealt[0] = dealt[1] = saved[0] = saved[1] = 0;
        logAt = 0; lastPhysical = lastMagic = -1;
    }

    private static String f(double v) { return String.format(java.util.Locale.ROOT, "%.2f", v); }
}
