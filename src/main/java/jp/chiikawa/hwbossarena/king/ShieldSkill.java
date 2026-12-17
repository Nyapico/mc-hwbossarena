package jp.chiikawa.hwbossarena.king;

import java.util.List;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

/** hw-kingdoom.sk 1537–1633. Stored incoming damage is in Skript hearts. */
final class ShieldSkill {
    private final KingContext c;
    ShieldSkill(KingContext c) { this.c = c; }
    private double value(String key) { Object v = c.fight.temporary().get(key); return v instanceof Number n ? n.doubleValue() : 0; }
    void damage(EntityDamageByEntityEvent event, Player attacker) {
        if (!c.fight.temporary().containsKey("-hwk::shield") || event.getEntity().getType() != EntityType.WITHER_SKELETON
                || !event.getEntity().getUniqueId().equals(c.fight.kingId())) return;
        String own = "-hwk::shd::" + attacker.getUniqueId();
        c.fight.temporary().put(own, value(own) + event.getDamage() / 2);
        c.fight.temporary().put("-hwk::shdtotal", value("-hwk::shdtotal") + event.getDamage() / 2);
        event.setCancelled(true);
        attacker.playSound(attacker.getLocation(), "block.anvil.land", org.bukkit.SoundCategory.MASTER, 0.5f, 2);
    }
    void cast(String mode, String uuid) {
        if (mode.equalsIgnoreCase("warn")) { warn(c.entity(uuid, EntityType.WITHER_SKELETON)); return; }
        if (mode.equalsIgnoreCase("start")) {
            cleanup();
            c.fight.temporary().put("-hwk::shdtotal", 0d);
            c.fight.temporary().put("-hwk::shield", true);
            Entity king = c.entity(uuid, EntityType.WITHER_SKELETON);
            for (Player p : c.world().getPlayers()) {
                c.plugin.text(p, "&e&l大王が光る盾をまとった！ &7（殴ったダメージは跳ね返る）");
                p.playSound(p.getLocation(), "block.beacon.activate", org.bukkit.SoundCategory.MASTER, 2, 1.6f);
            }
            tick(king, 1);
        } else explode();
    }
    private void bell() { for (Player p : c.world().getPlayers()) p.playSound(p.getLocation(), "block.bell.use", org.bukkit.SoundCategory.MASTER, 2, 2); }
    private void warn(Entity king) {
        if (king == null) return;
        for (Player p : c.world().getPlayers()) {
            c.plugin.text(p, "&e&l大王が盾を張ろうとしている！ &f手を止めろ &7（1 秒後から 3 秒、殴ったダメージは跳ね返る）");
            p.sendActionBar(c.plugin.component("&e&l⚠ 盾が来る — 手を止めろ"));
            p.playSound(p.getLocation(), "entity.elder_guardian.curse", org.bukkit.SoundCategory.MASTER, 1, 1.4f);
            p.playSound(p.getLocation(), "block.beacon.activate", org.bukkit.SoundCategory.MASTER, 2, 1.8f);
            p.playSound(p.getLocation(), "block.bell.use", org.bukkit.SoundCategory.MASTER, 2, 2);
        }
        c.later(3, () -> {
            bell();
            c.later(3, () -> {
                bell(); if (king.isDead()) return;
                for (int a = 0; a < 360; a += 15) for (double y : new double[]{0.2, 2.6}) {
                    double r = Math.toRadians(a);
                    if (jp.chiikawa.hwbossarena.ParticleBudget.keep()) king.getWorld().spawnParticle(Particle.WAX_ON, king.getLocation().add(2.6 * Math.cos(r), y, 2.6 * Math.sin(r)), 2, 0, 0, 0, 0, null, true);
                }
            });
        });
    }
    private void tick(Entity king, int t) {
        if (t > c.i("king.shield.frames") || king == null || king.isDead() || !c.fight.temporary().containsKey("-hwk::shield")) return;
        for (int h = 0; h < 3; h++) for (int a = 0; a < 360; a += 24) {
            double r = Math.toRadians(a + t * 9);
            KingContext.particle(Particle.END_ROD, king.getLocation().add(2.2 * Math.cos(r), 1 + h * 1.6, 2.2 * Math.sin(r)), 0, true);
        }
        c.later(c.i("king.shield.frame-ticks"), () -> tick(king, t + 1));
    }
    private void explode() {
        if (c.fight.temporary().remove("-hwk::shield") == null) return;
        double total = value("-hwk::shdtotal");
        if (total <= 0) return;
        List<Player> ps = c.fight.arenaPlayers();
        for (Player p : ps) {
            if (!c.normalDamage(p, total * 2 * c.d("king.shield.normal-ratio"), "shield")) return;
            c.plugin.text(p, "&e光る盾が弾けた！ 蓄えたダメージが跳ね返った");
        }
        KingContext.sound(c.center(), "block.glass.break", 2, 0.6f);
        for (Player p : ps) if (!p.isDead()) {
            c.fight.setSource("shield");
            try { c.fight.trueDamage().trueDamage(p, total * 2 * c.d("king.shield.true-ratio"), "跳ね返りが防具を貫いた！"); }
            finally { c.fight.setSource(null); }
            if (!c.current()) return;
        }
        for (Player p : ps) if (!p.isDead()) {
            double own = value("-hwk::shd::" + p.getUniqueId());
            if (own > 0) c.fight.trueDamage().trueDamage(p, own * 2 * c.d("king.shield.own-ratio"), "自分の攻撃が跳ね返ってきた！");
            if (!c.current()) return;
        }
        cleanup();
    }
    void cleanup() { c.fight.temporary().keySet().removeIf(k -> k.equals("-hwk::shield") || k.equals("-hwk::shdtotal") || k.startsWith("-hwk::shd::")); }
}
