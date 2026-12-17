package jp.chiikawa.hwbossarena.king;

import java.util.List;
import jp.chiikawa.hwbossarena.TrueDamage;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.util.Vector;

/** hw-kingdoom.sk 1821–1882. No active/alive checks after casting. */
final class UpliftSkill {
    private final KingContext c;
    UpliftSkill(KingContext c) { this.c = c; }
    void cast(String uuid) {
        Entity king = c.entity(uuid, EntityType.WITHER_SKELETON);
        if (king == null) return;
        Location at = king.getLocation();
        List<Player> ps = c.fight.arenaPlayers().stream().filter(p -> KingContext.distance(p.getLocation(), at) <= c.d("king.uplift.radius") && TrueDamage.playable(p)).toList();
        if (ps.isEmpty()) return;
        KingContext.sound(at, "entity.evoker.prepare_attack", 2, 0.6f);
        for (Player p : ps) p.setVelocity(new Vector((at.getX() - p.getLocation().getX()) * c.d("king.uplift.pull-speed"), c.d("king.uplift.pull-y"), (at.getZ() - p.getLocation().getZ()) * c.d("king.uplift.pull-speed")));
        c.later(c.i("king.uplift.launch-delay-ticks"), () -> {
            for (Player p : ps) if (p.isOnline() && TrueDamage.playable(p)) {
                c.fight.temporary().put("-hwk::nofall::" + p.getUniqueId(), true);
                p.setVelocity(new Vector(0, c.d("king.uplift.launch-y"), 0));
                c.plugin.text(p, "&6&l打ち上げられた！");
            }
            KingContext.sound(at, "entity.firework_rocket.launch", 2, 0.5f);
            c.later(c.i("king.uplift.explode-delay-ticks"), () -> explode(king, at, ps));
        });
    }
    private void explode(Entity king, Location at, List<Player> ps) {
        Location top = at.clone().add(0, c.d("king.uplift.explode-height"), 0);
        String prefix = "execute at " + king.getUniqueId() + " run particle minecraft:";
        c.plugin.dispatch(prefix + "explosion_emitter " + KingContext.position(top) + " 0 0 0 0 1 force");
        c.plugin.dispatch(prefix + "flame " + KingContext.position(top) + " 2 2 2 0.2 80 force");
        KingContext.sound(top, "entity.generic.explode", 3, 0.7f);
        for (Player p : ps) if (p.isOnline() && TrueDamage.playable(p)) {
            double x = p.getLocation().getX() - top.getX(), z = p.getLocation().getZ() - top.getZ(), d = Math.hypot(x, z);
            if (d < 0.5) { double a = Math.toRadians(KingContext.random(0, 360)); x = Math.cos(a); z = Math.sin(a); d = 1; }
            if (!c.normalDamage(p, c.d("king.uplift.damage"), "uplift")) return;
            p.setVelocity(new Vector(x / d * c.d("king.uplift.knockback"), c.d("king.uplift.knockback-y"), z / d * c.d("king.uplift.knockback")));
        }
        c.later(c.i("king.uplift.nofall-ticks"), () -> { for (Player p : ps) c.fight.temporary().remove("-hwk::nofall::" + p.getUniqueId()); });
    }
    void damage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p && event.getCause() == EntityDamageEvent.DamageCause.FALL
                && c.fight.temporary().remove("-hwk::nofall::" + p.getUniqueId()) != null) event.setCancelled(true);
    }
    void cleanup() { c.fight.temporary().keySet().removeIf(k -> k.startsWith("-hwk::nofall::")); }
}
