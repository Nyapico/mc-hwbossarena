package jp.chiikawa.hwbossarena.king;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.MagmaCube;
import org.bukkit.entity.Player;

/** hw-kingdoom.sk 410–498: air/ground/path checks and four-tick target tags. */
final class TurretSkill {
    private final KingContext c;
    private final Set<Player> tagged = new HashSet<>();
    TurretSkill(KingContext c) { this.c = c; }
    void cast(double ax, double az) {
        if (c.world() == null) return;
        int have = 0, beam = 0;
        for (MagmaCube cube : c.world().getEntitiesByClass(MagmaCube.class)) {
            String name = ChatColor.stripColor(cube.getName());
            if (!name.contains("浮遊砲台")) continue;
            have++;
            if (name.contains("光線")) beam++;
        }
        int count = Math.min(c.i("king.turret.per-cast"), c.i("king.turret.max-count") - have);
        if (count <= 0) return;
        double offset = KingContext.random(0, 360);
        Location center = c.center();
        for (int i = 1; i <= count; i++) {
            for (int attempt = 0; attempt < c.i("king.turret.placement-attempts"); attempt++) {
                double angle = Math.toRadians(offset + i * c.d("king.turret.angle-step-degrees") + KingContext.random(-c.d("king.turret.angle-jitter-degrees"), c.d("king.turret.angle-jitter-degrees")));
                double radius = KingContext.random(c.d("king.turret.min-radius"), c.d("king.turret.max-radius"));
                double x = ax + radius * Math.cos(angle), z = az + radius * Math.sin(angle);
                double dx = x - center.getX(), dz = z - center.getZ(), distance = Math.hypot(dx, dz);
                if (distance > c.d("king.turret.arena-radius")) { x = center.getX() + dx * c.d("king.turret.arena-radius") / distance; z = center.getZ() + dz * c.d("king.turret.arena-radius") / distance; }
                double y = center.getY() + c.d("king.turret.height");
                if (c.air(x, y, z) && c.air(x, y + 1, z) && c.air(x, y + 2, z)
                        && !c.air(x, center.getY() - 1, z) && c.clearPath(ax, az, x, z)) {
                    String mob = beam < have * c.d("king.turret.beam-ratio") ? "HW_KingTurretBeam" : "HW_KingTurret";
                    c.plugin.dispatch("mm m spawn " + mob + " 1 " + c.world().getName() + "," + KingContext.number(x) + "," + KingContext.number(y) + "," + KingContext.number(z));
                    if (mob.equals("HW_KingTurretBeam")) beam++;
                    have++;
                    break;
                }
            }
        }
    }
    void aim(String uuid, double radius) {
        if (c.fight.locked()) return;
        Entity cube = c.entity(uuid, EntityType.MAGMA_CUBE);
        if (cube == null) return;
        List<Player> players = c.fight.seenPlayers();
        players.removeIf(p -> p.getLocation().distance(cube.getLocation()) > radius);
        if (players.isEmpty()) return;
        Player p = KingContext.random(players);
        p.addScoreboardTag("hw_tgt"); tagged.add(p);
        // Each invocation removes its own tag after four ticks, even if another invocation refreshed it.
        c.later(c.i("king.turret.aim-tag-ticks"), () -> { p.removeScoreboardTag("hw_tgt"); tagged.remove(p); });
    }
    void cleanup(boolean wipe) {
        tagged.forEach(p -> p.removeScoreboardTag("hw_tgt")); tagged.clear();
        if (!wipe) {
            c.plugin.dispatch("mm m kill HW_KingTurret");
            c.plugin.dispatch("mm m kill HW_KingTurretBeam");
        }
    }
}
