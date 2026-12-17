package jp.chiikawa.hwbossarena.king;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import jp.chiikawa.hwbossarena.ConsoleLog;
import jp.chiikawa.hwbossarena.FightTracker;
import jp.chiikawa.hwbossarena.HwBossArena;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.attribute.Attribute;
import org.bukkit.scheduler.BukkitTask;

/** Shared API access and owned waits. No active check is added inside Skript loops. */
final class KingContext {
    final HwBossArena plugin;
    final FightTracker fight;
    private final Set<BukkitTask> tasks = new LinkedHashSet<>();
    private long generation;
    private long executingGeneration;

    KingContext(HwBossArena plugin) { this.plugin = plugin; fight = plugin.fight(); }
    double d(String path) {return plugin.tuning().d(path);}
    int i(String path) {return plugin.tuning().i(path);}
    World world() { return plugin.controller().world(); }
    Location center() { return plugin.boss("king").location(world().getName()); }
    void later(long ticks, Runnable action) {
        long run = executingGeneration;
        var snapshot = plugin.tuning();
        if (run != generation) return;
        BukkitTask[] handle = new BukkitTask[1];
        handle[0] = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            tasks.remove(handle[0]);
            if (run == generation) plugin.withTuning(snapshot, () -> during(() -> { action.run(); return null; }));
        }, ticks);
        tasks.add(handle[0]);
    }
    <T> T during(java.util.function.Supplier<T> action) {
        long previous = executingGeneration;
        executingGeneration = generation;
        try { return action.get(); }
        finally { executingGeneration = previous; }
    }
    void cancel() {
        generation++;
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
    }
    boolean current() { return executingGeneration == generation; }
    boolean air(double x, double y, double z) {
        return world().getBlockAt(new Location(world(), x, y, z)).getType().isAir();
    }
    /** hwkClearPath: sample both ends at floor + 2, at most one block apart. */
    boolean clearPath(double ax, double az, double bx, double bz) {
        double dx = bx - ax, dz = bz - az;
        int n = (int) Math.ceil(Math.hypot(dx, dz));
        for (int i = 0; i <= n; i++) {
            double f = (double) i / Math.max(n, 1);
            if (!air(ax + dx * f, center().getY() + 2, az + dz * f)) return false;
        }
        return true;
    }
    Entity entity(String text, EntityType type) {
        UUID uuid = uuid(text);
        Entity entity = uuid == null ? null : Bukkit.getEntity(uuid);
        return entity != null && entity.getType() == type && entity.getWorld().equals(world()) ? entity : null;
    }
    static UUID uuid(String text) {
        try { return UUID.fromString(text); } catch (IllegalArgumentException e) { return null; }
    }
    static String number(double value) { return ConsoleLog.number(value); }
    static double random(double min, double max) { return min == max ? min : ThreadLocalRandom.current().nextDouble(min, max); }
    static <T> T random(java.util.List<T> values) { return values.get(ThreadLocalRandom.current().nextInt(values.size())); }
    static boolean recent(long timestamp, long millis) { return timestamp != 0 && Math.abs(System.currentTimeMillis() - timestamp) < millis; }
    void state(String field, Object value) {
        fight.temporary().put("-hwkst::" + field, value);
        fight.temporary().put("-hwkst::" + field + "t", System.currentTimeMillis());
    }
    String state(String field) {
        Object time = fight.temporary().get("-hwkst::" + field + "t");
        Object value = fight.temporary().get("-hwkst::" + field);
        return time instanceof Long t && recent(t, 1500) && value != null ? value.toString() : null;
    }
    boolean normalDamage(Player player, double hp, String source) {
        player.setNoDamageTicks(0);
        fight.setSource(source);
        try { player.damage(hp); }
        finally { fight.setSource(null); }
        return current();
    }
    static double distance(Entity a, Entity b) { return distance(a.getLocation(), b.getLocation()); }
    static double distance(Location a, Location b) { return a.getWorld().equals(b.getWorld()) ? a.distance(b) : Double.POSITIVE_INFINITY; }
    static double maxHealth(LivingEntity entity) { return entity.getAttribute(Attribute.MAX_HEALTH).getValue(); }
    static void heal(LivingEntity entity, double hp) { entity.setHealth(Math.min(entity.getHealth() + hp, maxHealth(entity))); }
    static String position(Location l) { return number(l.getX()) + " " + number(l.getY()) + " " + number(l.getZ()); }
    static void sound(Location at, String name, float volume, float pitch) { at.getWorld().playSound(at, name, org.bukkit.SoundCategory.MASTER, volume, pitch); }
    static void sound(Entity at, String name, float volume, float pitch) {
        at.getWorld().playSound(at, name, org.bukkit.SoundCategory.MASTER, volume, pitch);
    }
    static void particle(Particle particle, Location at, double speed, boolean force) {
        if (jp.chiikawa.hwbossarena.ParticleBudget.keep()) at.getWorld().spawnParticle(particle, at, 1, 0, 0, 0, speed, null, force);
    }
}
