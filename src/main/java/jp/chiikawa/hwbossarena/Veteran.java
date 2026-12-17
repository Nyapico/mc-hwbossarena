package jp.chiikawa.hwbossarena;

import java.util.*;
import org.bukkit.entity.Player;

/**
 * 11-12 熟練補正。召喚時の参加者それぞれの、そのボスの本番討伐数（練習は数えない・両闘技場の記録を合算）を数え、
 * 多い順に上位半分（端数切り上げ）の平均で、ボスの体力と、プレイヤーへ与えるダメージ全部を少しずつ上げる。
 * 値は <boss>.veteran.{hp,damage}-{per-kill,max}。体力は召喚時に掛け、ダメージはボスの UUID ごとに覚えておく。
 */
public final class Veteran {
    private static final Map<UUID, double[]> byBoss = new HashMap<>();
    private Veteran() {}

    public static double damage(UUID boss) { double[] v = boss == null ? null : byBoss.get(boss); return v == null ? 1 : v[1]; }
    public static double hp(UUID boss) { double[] v = boss == null ? null : byBoss.get(boss); return v == null ? 1 : v[0]; }
    /** 11-12 被弾 1 回ごとに足す確定ダメージ（定数）。 */
    public static double flat(UUID boss) { double[] v = boss == null ? null : byBoss.get(boss); return v == null ? 0 : v[2]; }
    /** 11-12 魔弾・氷槍などの召喚数に足す数（整数）。 */
    public static int summons(UUID boss) { double[] v = boss == null ? null : byBoss.get(boss); return v == null ? 0 : (int) v[3]; }

    /** 上位半分の平均。 */
    static double topHalfAverage(List<Integer> counts) {
        if (counts.isEmpty()) return 0;
        List<Integer> sorted = new ArrayList<>(counts); sorted.sort(Comparator.reverseOrder());
        int top = (sorted.size() + 1) / 2;
        return sorted.subList(0, top).stream().mapToInt(Integer::intValue).average().orElse(0);
    }

    /** 体力を決める直前に呼ぶ。戻り値は体力の倍率。設定が無いボスは 1。 */
    public static double apply(HwBossArena plugin, String boss, String label, UUID id, List<Player> players) {
        Tuning t = plugin.tuning(); String key = boss + ".veteran.";
        if (t.get(key + "hp-per-kill") == null || plugin.kills() == null) return 1;
        Map<String, Integer> kills = new HashMap<>(); Set<String> seen = new HashSet<>();
        for (KillRecords.Kill k : plugin.kills().all()) {
            if (k.practice() || !k.boss().equals(boss) || !seen.add(k.startMs() + "|" + String.join(",", k.players()))) continue;
            for (String name : new HashSet<>(k.players())) kills.merge(name.toLowerCase(Locale.ROOT), 1, Integer::sum);
        }
        List<Integer> counts = new ArrayList<>(); StringJoiner detail = new StringJoiner(",");
        for (Player p : players) {
            int n = kills.getOrDefault(p.getName().toLowerCase(Locale.ROOT), 0);
            counts.add(n); detail.add(p.getName() + ":" + n);
        }
        double avg = topHalfAverage(counts);
        // 11-13 平均 neutral-kills 回を境に、下は弱く・上は強く（どちらも 1 回ごとに少しずつ・上限つき）
        double x = avg - (t.get(key + "neutral-kills") == null ? 0 : t.d(key + "neutral-kills"));
        double hp, damage, flat = 0; int summons = 0;
        if (x >= 0) {
            hp = 1 + Math.min(t.d(key + "hp-max"), x * t.d(key + "hp-per-kill"));
            damage = 1 + Math.min(t.d(key + "damage-max"), x * t.d(key + "damage-per-kill"));
            if (t.get(key + "true-per-kill") != null) flat = Math.min(t.d(key + "true-max"), x * t.d(key + "true-per-kill"));
            if (t.get(key + "summon-per-kill") != null) summons = (int) Math.min(t.d(key + "summon-max"), Math.floor(x * t.d(key + "summon-per-kill") + 1e-9));
        } else {
            hp = 1 - Math.min(t.d(key + "weak-hp-max"), -x * t.d(key + "weak-hp-per-kill"));
            damage = 1 - Math.min(t.d(key + "weak-damage-max"), -x * t.d(key + "weak-damage-per-kill"));
            // 11-13 平均 weak-summon-below 回未満は魔弾・氷槍の 1 回の数を weak-summon 減らす（最低 1）
            if (t.get(key + "weak-summon-below") != null && avg < t.d(key + "weak-summon-below")) summons = -(int) Math.round(t.d(key + "weak-summon"));
        }
        byBoss.clear(); byBoss.put(id, new double[]{hp, damage, flat, summons});
        ConsoleLog.emit("HWCAST|Veteran@" + id + "|avg=" + ConsoleLog.number(avg) + "|hp=" + ConsoleLog.number(hp)
                + "|damage=" + ConsoleLog.number(damage) + "|true=" + ConsoleLog.number(flat) + "|summons=" + summons + "|counts=" + detail);
        // 11-12 告知は既定で出さない（announce: true のときだけ）。ログは常に残す
        if (x > 0 && !players.isEmpty() && Boolean.TRUE.equals(t.get(key + "announce"))) {
            String text = String.format(Locale.ROOT, "&5&l熟練の挑戦者たち… &d%sの体力 +%d%%・攻撃 +%.1f%% &7（上位半分の平均討伐 %.1f 回）",
                    label, Math.round((hp - 1) * 100), (damage - 1) * 100, avg);
            for (Player p : players.get(0).getWorld().getPlayers()) plugin.text(p, text);
        }
        return hp;
    }
}
