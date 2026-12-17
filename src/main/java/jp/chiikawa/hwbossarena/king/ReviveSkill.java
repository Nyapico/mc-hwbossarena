package jp.chiikawa.hwbossarena.king;

import java.util.ArrayList;
import java.util.List;
import jp.chiikawa.hwbossarena.ConsoleLog;
import jp.chiikawa.hwbossarena.FightTracker;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** hw-kingdoom.sk 951–1141 except 958–962 (FightTracker already counts damage). */
final class ReviveSkill {
    private final KingContext c;
    ReviveSkill(KingContext c) { this.c = c; }
    private int uses(Player p) { return c.fight.temporary().get("-hwkr::used::" + p.getUniqueId()) instanceof Integer n ? n : 0; }
    private boolean used(Player p) { return uses(p) >= Math.max(1, c.i("common.revive.max-per-player")); }
    void second() {
        if (!c.fight.active() || c.fight.temporary().containsKey("-hwkr::on")) return;
        int down = 0, eligible = 0;
        for (Player p : Bukkit.getOnlinePlayers()) if (c.fight.deadPlayers().contains(p.getUniqueId())) {
            down++;
            if (!used(p)) eligible++;
        }
        if (eligible == 0) return;
        int n = c.fight.arenaPlayers().size() + down;
        double interval = n >= c.i("common.revive.players-tier4") ? c.d("common.revive.interval-tier4-seconds") : n >= c.i("common.revive.players-tier3") ? c.d("common.revive.interval-tier3-seconds") : n >= c.i("common.revive.players-tier2") ? c.d("common.revive.interval-tier2-seconds") : c.d("common.revive.interval-tier1-seconds");
        double ratio = (double) down / n;
        if (ratio >= c.d("common.revive.dead-high-ratio")) interval *= c.d("common.revive.dead-high-multiplier");
        else if (ratio >= c.d("common.revive.dead-low-ratio")) interval *= c.d("common.revive.dead-low-multiplier");
        interval = Math.max(c.d("common.revive.min-interval-seconds"), interval);
        Long last = (Long) c.fight.temporary().get("-hwkr::last");
        if (last != null && (System.currentTimeMillis() - last) / 1000.0 < interval) return;
        start();
    }
    /** 11-09 管理者の /hwbossarena revive。間隔を無視してすぐ出す。出せたら true */
    boolean force() {
        if (!c.fight.active() || c.fight.temporary().containsKey("-hwkr::on")) return false;
        start();
        return c.fight.temporary().containsKey("-hwkr::on");
    }
    private void start() {
        c.fight.temporary().put("-hwkr::on", true);
        c.fight.temporary().put("-hwkr::last", System.currentTimeMillis());
        Location center = c.center(), at = null;
        for (int attempt = 0; attempt < c.i("common.revive.placement-attempts"); attempt++) {
            double angle = Math.toRadians(KingContext.random(0, 360)), radius = Math.sqrt(KingContext.random(0, 1)) * c.d("common.revive.spawn-radius");
            double x = center.getX() + radius * Math.cos(angle), z = center.getZ() + radius * Math.sin(angle);
            // 11-09 女王戦では床が 1 段高い（y=65 が埋まる）ので、中心の高さから上下に立てる所を探す
            double y = Double.NaN;
            for (int dy : new int[]{0, 1, -1, 2, 3}) {
                double yy = center.getY() + dy;
                if (c.air(x, yy, z) && c.air(x, yy + 1, z) && !c.air(x, yy - 1, z)) { y = yy; break; }
            }
            if (!Double.isNaN(y) && c.clearPath(center.getX(), center.getZ(), x, z)) {
                at = new Location(c.world(), x, y, z);
                break;
            }
        }
        if (at == null) { c.fight.temporary().remove("-hwkr::on"); ConsoleLog.emit("HWREVIVEFAIL|no-spot"); return; }
        c.fight.setReviveCenter(at);
        ConsoleLog.emit("HWREVIVE|" + KingContext.number(at.getX()) + "|" + KingContext.number(at.getY()) + "|" + KingContext.number(at.getZ()));
        for (Player p : c.world().getPlayers()) {
            c.plugin.text(p, "&a&l復活の円が現れた！ &7（緑の円に 12 秒とどまると、倒れた人を 1 人復活させる）");
            p.playSound(p.getLocation(), "block.beacon.power_select", org.bukkit.SoundCategory.MASTER, 2, 1.2f);
        }
        new Ring(at).tick();
    }
    private final class Ring {
        private final Location at;
        private int ticks;
        private double stay;
        private boolean called;
        Ring(Location at) { this.at = at; }
        void tick() {
            if (ticks >= c.i("common.revive.frames") || !c.fight.active()) { finish(); return; }
            ticks++;
            for (int angle = 0; angle < 360; angle += 10) {
                double radians = Math.toRadians(angle);
                KingContext.particle(Particle.HAPPY_VILLAGER, at.clone().add(c.d("common.revive.radius") * Math.cos(radians), 0.2, c.d("common.revive.radius") * Math.sin(radians)), 0, true);
            }
            if (ticks % 2 == 0) for (int h = 0; h < 6; h++)
                KingContext.particle(Particle.TOTEM_OF_UNDYING, at.clone().add(0, 0.5 + h * 0.8, 0), 0, true);
            List<Player> living = c.fight.arenaPlayers();
            living.removeIf(p -> !inside(p));
            List<Player> ghosts = new ArrayList<>();
            int down = 0;
            for (Player p : c.world().getPlayers()) if (c.fight.deadPlayers().contains(p.getUniqueId())) {
                down++;
                if (p.getGameMode() == GameMode.SPECTATOR && inside(p)) ghosts.add(p);
            }
            if (!living.isEmpty() || !ghosts.isEmpty()) {
                if (!living.isEmpty()) {
                    double fraction = down == 0 ? 0 : Math.min(1, (double) ghosts.size() / down);
                    stay += 1 / (1 - c.d("common.revive.ghost-speedup-ratio") * fraction);
                }
                int sec = (int) Math.floor(stay * c.i("common.revive.frame-ticks") / 20.0);
                c.fight.temporary().put("-hwkst::revive", sec);
                c.fight.temporary().put("-hwkst::revivet", System.currentTimeMillis());
                for (Player p : living) p.sendActionBar(c.plugin.component("&a&l復活の儀式 &f" + sec + "/12 秒 &7（円に誰もいなくなると 0 から・亡霊が入ると速くなる）"));
                for (Player p : ghosts) p.sendActionBar(c.plugin.component("&a&l復活の儀式 &f" + sec + "/12 秒 &7（亡霊が入ると速くなる）"));
            }
            if (!living.isEmpty() && !called) { called = true; callKing(at); }
            if (living.isEmpty() && ghosts.isEmpty()) stay = 0;
            if (stay >= c.i("common.revive.required-stay-frames")) { best(at); ticks = c.i("common.revive.frames"); }
            c.later(c.i("common.revive.frame-ticks"), this::tick);
        }
        private boolean inside(Player p) {
            Location loc = p.getLocation();
            double dx = loc.getX() - at.getX(), dz = loc.getZ() - at.getZ();
            return dx * dx + dz * dz <= c.d("common.revive.radius") * c.d("common.revive.radius");
        }
    }
    private void finish() {
        c.fight.temporary().remove("-hwkr::on");
        c.fight.setReviveCenter(null);
    }
    private void callKing(Location at) {
        Entity entity = c.fight.findKing(c.fight.kingId());
        if (!(entity instanceof LivingEntity king) || king.hasPotionEffect(PotionEffectType.INVISIBILITY)
                || king.getLocation().distance(at) <= c.d("common.revive.king-call-range")) return;
        double angle = Math.toRadians(KingContext.random(0, 360));
        c.plugin.dispatch("execute at " + c.fight.kingId() + " run tp " + c.fight.kingId() + " " + KingContext.number(at.getX() + c.d("common.revive.king-call-radius") * Math.cos(angle))
                + " " + KingContext.number(at.getY()) + " " + KingContext.number(at.getZ() + c.d("common.revive.king-call-radius") * Math.sin(angle)));
        KingContext.sound(at, "entity.enderman.teleport", 2, 0.5f);
    }
    private void best(Location at) {
        double best = -1;
        Player winner = null;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!c.fight.deadPlayers().contains(p.getUniqueId()) || used(p)) continue;
            double damage = c.fight.damage().getOrDefault(p.getUniqueId(), 0.0);
            if (damage > best) { best = damage; winner = p; }
        }
        if (winner == null) return;
        c.fight.setDead(winner.getUniqueId(), false);
        c.fight.temporary().put("-hwkr::used::" + winner.getUniqueId(), uses(winner) + 1);
        winner.setGameMode(GameMode.SURVIVAL);
        winner.setFlySpeed(0.1f);
        winner.teleport(at.clone().add(0, 0.1, 0));
        winner.setHealth(FightTracker.maxHealth(winner));
        winner.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, c.i("common.revive.resistance-ticks"), c.i("common.revive.resistance-amplifier")));
        for (Player p : c.world().getPlayers()) c.plugin.text(p, "&a&l" + winner.getName() + " が復活した！&7（この人の蘇生円 残り " + Math.max(0, Math.max(1, c.i("common.revive.max-per-player")) - uses(winner)) + " 回）");
        KingContext.sound(at, "item.totem.use", 1.5f, 1);
        c.plugin.dispatch("particle minecraft:totem_of_undying " + KingContext.number(at.getX()) + " "
                + KingContext.number(at.getY() + 1) + " " + KingContext.number(at.getZ()) + " 1 1.5 1 0.4 120 force");
    }
    String status() {
        if (c.fight.reviveCenter() == null) return null;
        Long last = (Long) c.fight.temporary().get("-hwkst::revivet");
        Object sec = c.fight.temporary().get("-hwkst::revive");
        return last != null && KingContext.recent(last, 1500) && sec != null ? sec.toString() : null;
    }
    String centerStatus() {
        Location at = c.fight.reviveCenter();
        return at == null ? null : Math.round(at.getX()) + "," + Math.round(at.getZ());
    }
    void cleanup() {
        c.fight.temporary().keySet().removeIf(key -> key.startsWith("-hwkr::") || key.startsWith("-hwkst::revive"));
    }
}
