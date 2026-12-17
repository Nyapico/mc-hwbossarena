package jp.chiikawa.hwbossarena.king;

import jp.chiikawa.hwbossarena.TrueDamage;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** hw-kingdoom.sk 1491–1536. Ties select the last seen player; only online is checked while held. */
final class GrabSkill {
    private final KingContext c;
    GrabSkill(KingContext c) { this.c = c; }
    void cast(String uuid) {
        Entity king = c.entity(uuid, EntityType.WITHER_SKELETON);
        if (king == null) return;
        double best = c.d("king.grab.range"); Player target = null;
        for (Player p : c.fight.seenPlayers()) {
            double d = KingContext.distance(p, king);
            if (d <= best) { best = d; target = p; }
        }
        if (target == null) return;
        for (Player p : c.world().getPlayers()) c.plugin.text(p, "&6&l大王が " + target.getName() + " を掴んだ！");
        KingContext.sound(king, "entity.ravager.attack", 2, 0.6f);
        tick(king, target, 0);
    }
    private void tick(Entity king, Player target, int t) {
        if (t >= c.i("king.grab.hold-frames")) { launch(target); return; }
        if (!target.isOnline()) return;
        Location at = king.getLocation(); double a = Math.toRadians(at.getYaw());
        at.add(-c.d("king.grab.hold-distance") * Math.sin(a), c.d("king.grab.hold-height"), c.d("king.grab.hold-distance") * Math.cos(a));
        Location facing = target.getLocation(); at.setYaw(facing.getYaw()); at.setPitch(facing.getPitch());
        target.teleport(at);
        c.later(c.i("king.grab.frame-ticks"), () -> tick(king, target, t + 1));
    }
    private void launch(Player target) {
        if (!TrueDamage.playable(target)) return;
        double x = target.getLocation().getX() - c.center().getX(), z = target.getLocation().getZ() - c.center().getZ();
        double d = Math.hypot(x, z);
        if (d < 0.5) { double a = Math.toRadians(KingContext.random(0, 360)); x = Math.cos(a); z = Math.sin(a); d = 1; }
        target.setVelocity(new Vector(x / d * c.d("king.grab.throw-speed"), c.d("king.grab.throw-y"), z / d * c.d("king.grab.throw-speed")));
        c.fight.trueDamage().trueDamage(target, target.getHealth() * c.d("king.grab.current-hp-ratio"), "大王に投げ飛ばされた！");
        if (!c.current() || !c.normalDamage(target, c.d("king.grab.damage"), "grab")) return;
        KingContext.sound(target, "entity.player.attack.knockback", 2, 0.6f);
    }
}
