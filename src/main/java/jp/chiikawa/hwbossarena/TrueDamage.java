package jp.chiikawa.hwbossarena;

import org.bukkit.GameMode;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;

/** Skript hwkDoom / hwkDR / hwkTrue / hwkTrueQ. Damage amounts are HP. */
public final class TrueDamage {
    private final HwBossArena plugin;
    private final FightTracker fight;

    public TrueDamage(HwBossArena plugin, FightTracker fight) {
        this.plugin = plugin;
        this.fight = fight;
    }

    public static boolean playable(Player player) {
        return player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE;
    }

    public double reduce(Player player, double damage) {
        var tags = player.getScoreboardTags();
        if (tags.contains("hwpot_inv")) return 0;
        // 11-07 大魔女の秘薬（HalloweenPotions）は軽減率を hwpot_dr<百分率> のタグで示す。数字をそのまま読む（値を変えても追従する）
        int best = 0;
        for (String tag : tags) {
            if (!tag.startsWith("hwpot_dr")) continue;
            try {
                int pct = Integer.parseInt(tag.substring("hwpot_dr".length()));
                if (pct > best && pct < 100) best = pct;   // 複数あれば大きいほう
            } catch (NumberFormatException ignored) { }
        }
        return best > 0 ? damage * (1 - best / 100.0) : damage;
    }

    public void doom(Player player, String why) {
        if (player.getScoreboardTags().contains("hwpot_inv") || !playable(player)) return;
        plugin.text(player, "&4&l" + why);
        player.playSound(player.getLocation(), "entity.wither.hurt", 1, 0.6f);
        kill(player);
    }

    public void trueDamage(Player player, double damage, String why) {
        apply(player, damage, why, true);
    }

    public void apply(Player player, double damage, String why) { trueDamage(player, damage, why); }

    public void quiet(Player player, double damage) {
        apply(player, damage, fight.source() == null ? "quiet" : fight.source(), false);
    }

    private void apply(Player player, double damage, String why, boolean announce) {
        if (!playable(player)) return;
        if (plugin.guardian() != null && plugin.guardian().invulnerable(player)) return;
        double reduced = reduce(player, damage);
        if (!(reduced > 0)) return;
        double left = player.getHealth() - reduced;
        fight.logTrue(player, reduced, why);
        if (announce) {
            String message = switch (why) {
                case "月の結界" -> "結界が弾けた！";
                case "星座つなぎ" -> "星の光が乱れた！";
                case "魔法陣の色合わせ" -> "陣の光に呑まれた！";
                case "月光の柱守り" -> "月光が満ちた！";
                default -> why;
            };
            plugin.text(player, "&4&l" + message);
            player.playSound(player.getLocation(), "entity.wither.hurt", 1, 0.8f);
        }
        if (left <= 0) {
            fight.setInTrue(true);
            try { lethal(player); }
            finally { fight.setInTrue(false); }
        } else {
            player.setHealth(left);
        }
    }

    /**
     * 11-07 防具無視ダメージで倒れるとき。GENERIC_KILL（/kill と同じ）は不死のトーテムも守護天使も通らないので、
     * 防具を無視する MAGIC で致死量を与える。トーテム・守護天使が働けば生き残る。
     */
    private void lethal(Player player) {
        player.damage(Double.POSITIVE_INFINITY, DamageSource.builder(DamageType.MAGIC).build());
    }

    /** 確定死（doom）用。Skript 2.16 EffKill uses an infinite GENERIC_KILL damage, including its death cause. */
    private void kill(Player player) {
        player.damage(Double.POSITIVE_INFINITY, DamageSource.builder(DamageType.GENERIC_KILL).build());
    }
}
