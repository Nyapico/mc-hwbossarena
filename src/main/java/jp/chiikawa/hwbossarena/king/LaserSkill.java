package jp.chiikawa.hwbossarena.king;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** hw-kingdoom.sk 798–950. Active is tested once per three-second cycle, not per frame. */
final class LaserSkill {
    private final KingContext c;
    LaserSkill(KingContext c) { this.c = c; }
    void cast(double x, double z) {
        if (c.world() == null) return;
        List<Location> points = new ArrayList<>();
        double floor = c.center().getY();
        for (int tries = 0; points.size() < c.i("king.laser.points") && tries < c.i("king.laser.point-attempts"); tries++) {
            double angle = Math.toRadians(KingContext.random(0, 360)), radius = KingContext.random(c.d("king.laser.min-radius"), c.d("king.laser.max-radius"));
            double px = x + radius * Math.cos(angle), pz = z + radius * Math.sin(angle);
            double y = floor + KingContext.random(c.d("king.laser.min-height"), c.d("king.laser.max-height"));
            if (c.air(px, y, pz) && !c.air(px, floor - 1, pz) && c.clearPath(x, z, px, pz))
                points.add(new Location(c.world(), px, y, pz));
        }
        if (points.size() < 2) return;
        for (Player p : c.world().getPlayers()) {
            c.plugin.text(p, "&b&l大王が光の格子を張った！ &7（炎の線に触れるな）");
            p.playSound(p.getLocation(), "block.beacon.activate", org.bukkit.SoundCategory.MASTER, 2, 1.4f);
        }
        cycle(points, new Location(c.world(), x, floor, z), 1);
    }
    private void cycle(List<Location> points, Location origin, int cycle) {
        if (cycle > c.i("king.laser.cycles") || !c.fight.active()) return;
        List<Line> lines = new ArrayList<>();
        for (int tries = 0; lines.size() < c.i("king.laser.lines") && tries < c.i("king.laser.line-attempts"); tries++) {
            Location a = KingContext.random(points), b = KingContext.random(points);
            if (a == b) continue;
            double distance = Math.hypot(b.getX() - a.getX(), b.getZ() - a.getZ());
            if (distance >= c.d("king.laser.min-length") && distance <= c.d("king.laser.max-length")) lines.add(new Line(a, b));
        }
        KingContext.sound(origin, "block.respawn_anchor.charge", 1.5f, 1.8f);
        frame(points, lines, origin, cycle, 1);
    }
    private void frame(List<Location> points, List<Line> lines, Location origin, int cycle, int step) {
        if (step > c.i("king.laser.frames")) { cycle(points, origin, cycle + 1); return; }
        for (Location point : points) for (double height : new double[]{-0.3, 0, 0.3})
            KingContext.particle(Particle.SOUL_FIRE_FLAME, point.clone().add(0, height, 0), 0, true);
        for (Line line : lines) {
            int n = (int) Math.ceil(line.delta.length() / (step <= c.i("king.laser.warning-frames") ? 1.5 : 0.5));
            for (int j = 0; j <= n; j++)
                KingContext.particle(step <= c.i("king.laser.warning-frames") ? Particle.END_ROD : Particle.FLAME,
                        line.a.clone().add(line.delta.clone().multiply((double) j / n)), 0, true);
        }
        if (step > c.i("king.laser.warning-frames")) for (Player p : c.fight.arenaPlayers()) {
            String key = "-hwkl::cd::" + p.getUniqueId();
            Long last = (Long) c.fight.temporary().get(key);
            if (last != null && KingContext.recent(last, c.i("king.laser.hit-cooldown-ms"))) continue;
            Location body = p.getLocation().add(0, c.d("king.laser.player-height"), 0);
            if (lines.stream().noneMatch(line -> line.hits(body, c.d("king.laser.hit-radius")))) continue;
            c.fight.temporary().put(key, System.currentTimeMillis());
            c.fight.setSource("laser");
            try { p.damage(c.d("king.laser.damage")); }
            finally { c.fight.setSource(null); }
            if (!c.current()) return;
            c.plugin.text(p, "&c光の格子に触れた！");
            p.playSound(p.getLocation(), "entity.blaze.hurt", org.bukkit.SoundCategory.MASTER, 1, 1.6f);
        }
        c.later(c.i("king.laser.frame-ticks"), () -> frame(points, lines, origin, cycle, step + 1));
    }
    private record Line(Location a, Vector delta) {
        Line(Location a, Location b) { this(a, b.toVector().subtract(a.toVector())); }
        boolean hits(Location body, double radius) {
            Vector w = body.toVector().subtract(a.toVector());
            double t = Math.max(0, Math.min(1, w.dot(delta) / delta.lengthSquared()));
            return w.subtract(delta.clone().multiply(t)).lengthSquared() <= radius * radius;
        }
    }
    void cleanup() { c.fight.temporary().keySet().removeIf(key -> key.startsWith("-hwkl::")); }
}
