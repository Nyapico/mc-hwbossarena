package jp.chiikawa.hwbossarena.king;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import jp.chiikawa.hwbossarena.ConsoleLog;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;

/** hw-kingdoom.sk 2314–2498. Only placed air blocks enter the durable shwall list. */
final class ShelterSkill {
    private final KingContext c;
    private final GhostSkill ghosts;
    private LivingEntity rooted;
    private boolean rootedAI;
    private long generation;
    ShelterSkill(KingContext c, GhostSkill ghosts) { this.c = c; this.ghosts = ghosts; }
    void clear() {
        generation++;
        if(rooted!=null) {rooted.setAI(rootedAI);end(rooted.getUniqueId());rooted=null;}
        else end(c.fight.kingId());
        var store = c.plugin.store();
        List<String> pending = new ArrayList<>();
        for (String entry : store.yaml().getStringList("hwk.shwall")) {
            String[] p = entry.split(",");
            World world = Bukkit.getWorld(p[0]);
            if (world == null) { pending.add(entry); continue; }
            world.getBlockAt(new Location(world, Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]))).setType(Material.AIR);
        }
        if (store.yaml().contains("hwk.shwall")) {
            store.yaml().set("hwk.shwall", pending.isEmpty() ? null : pending);
            store.save();
        }
        for (Player p : Bukkit.getOnlinePlayers()) p.removeScoreboardTag("hwk_seal");
        c.fight.temporary().remove("-hwk::shelter");
    }
    void damage(EntityDamageEvent event) {
        if (event.getEntity().getType() == EntityType.WITHER_SKELETON
                && c.fight.temporary().containsKey("-hwk::shelter")
                && event.getEntity().getUniqueId().equals(c.fight.kingId())) event.setCancelled(true);
    }
    private record Wall(double ux, double uz, double d, Location center) {}
    private Wall wall(int index, double angle) {
        Location center = c.center();
        double a = Math.toRadians(angle), ux = Math.cos(a), uz = Math.sin(a);
        int edge = 0;
        for (int r = c.i("king.shelter.wall.edge-min"); r <= c.i("king.shelter.wall.edge-max"); r++) {
            double x = center.getX() + r * ux, z = center.getZ() + r * uz;
            if (!c.air(x, center.getY(), z) || !c.air(x, center.getY() + 2, z) || !c.air(x, center.getY() + 4, z)) { edge = r; break; }
        }
        if (edge == 0) edge = c.i("king.shelter.wall.fallback-edge");
        double d = edge - c.d("king.shelter.wall.edge-offset");
        List<Block> blocks = new ArrayList<>();
        List<String> saved = new ArrayList<>(c.plugin.store().yaml().getStringList("hwk.shwall"));
        Set<String> seen = new HashSet<>(saved);
        for (double i = -c.d("king.shelter.wall.half-width"); i <= c.d("king.shelter.wall.half-width"); i += 0.5) for (double s = 0; s <= 0.5; s += 0.5) for (int h = 0; h <= c.i("king.shelter.wall.height"); h++) {
            Location at = center.clone().add((d + s) * ux - i * uz, h, (d + s) * uz + i * ux);
            Block block = c.world().getBlockAt(at);
            String entry = c.world().getName() + "," + at.getBlockX() + "," + at.getBlockY() + "," + at.getBlockZ();
            if (block.getType().isAir() && seen.add(entry)) { blocks.add(block); saved.add(entry); }
        }
        // Save the recovery locations before changing the world, including abrupt plugin reloads.
        c.plugin.store().yaml().set("hwk.shwall", saved.isEmpty() ? null : saved);
        c.plugin.store().save();
        for (Block b : blocks) b.setType(Material.CRYING_OBSIDIAN);
        ConsoleLog.emit("HWSHELTER|wall|" + index + "|" + KingContext.number(angle) + "|edge=" + edge + "|d=" + KingContext.number(d));
        return new Wall(ux, uz, d, center.add((d + 0.25) * ux, 0, (d + 0.25) * uz));
    }
    private void end(UUID id) {
        if(c.plugin.triggers()!=null)c.plugin.triggers().endShelter(id);
    }
    static long chargeFrames(jp.chiikawa.hwbossarena.Tuning tuning) { return Math.round(tuning.d("king.shelter.charge-seconds")*2); }
    static long durationTicks(jp.chiikawa.hwbossarena.Tuning tuning) {
        return chargeFrames(tuning)*10 + (long)tuning.i("king.shelter.burn.hits")*tuning.i("king.shelter.burn.interval-ticks");
    }
    void cast(String uuid) {
        if (!(c.entity(uuid, EntityType.WITHER_SKELETON) instanceof LivingEntity king)) {
            end(KingContext.uuid(uuid));
            end(c.fight.kingId());
            return;
        }
        // Only clear a previous cast here; an unconditional END would unlock the new MM cast.
        if(rooted!=null || c.fight.temporary().containsKey("-hwk::shelter")) clear();
        if(c.plugin.triggers()!=null)c.plugin.triggers().shelterStarted(king.getUniqueId());
        c.fight.temporary().put("-hwk::shelter", true);
        Location center = c.center();
        king.teleport(center);
        var snapshot=c.plugin.tuning();
        boolean ai=king.hasAI(); rooted=king;rootedAI=ai;king.setAI(false);
        long duration=durationTicks(snapshot);
        long run=++generation;
        hold(king, center.clone(), duration, ai, run);
        double a = KingContext.random(0, 360);
        int wallCount = Math.max(1, Math.min(2, c.i("king.shelter.walls")));
        Wall[] walls = new Wall[wallCount];
        walls[0] = wall(1, a);
        if (wallCount == 2) walls[1] = wall(2, a + KingContext.random(c.d("king.shelter.wall.second-angle-min"), c.d("king.shelter.wall.second-angle-max")));
        ConsoleLog.emit("HWSHELTER|start|" + KingContext.number(a) + "|" + c.plugin.store().yaml().getStringList("hwk.shwall").size());
        for (Player p : c.world().getPlayers()) {
            p.addScoreboardTag("hwk_seal");
            title(p, "&c&l壁の陰に隠れろ！", "&6大王の炎が来る — " + KingContext.number(chargeFrames(snapshot)/2.0) + " 秒", 60);
            c.plugin.text(p, "&4&l大王が中心で炎を溜めている！ &f光る壁の陰に隠れろ！ &7（壁は " + wallCount + " 枚・スキルは封じられた・エンダーパールは使える）");
            p.playSound(p.getLocation(), "entity.wither.spawn", org.bukkit.SoundCategory.MASTER, 1, 1.4f);
            if (ghosts.isGhost(p)) c.plugin.text(p, "&b&l亡霊へ: &f生きている人の 3 マス以内に寄り添うと、その人を炎から守れる &7（亡霊全体の 2 割以上が 1 人に寄り添う）");
        }
        new Cast(king, center, walls, run).charge(0);
    }
    private void hold(LivingEntity king, Location center, long remaining, boolean ai, long run) {
        if(run!=generation)return;
        if(king.isDead() || !c.fight.temporary().containsKey("-hwk::shelter") || remaining<=0) {
            king.setAI(ai);
            if(rooted==king) {end(king.getUniqueId());rooted=null;}
            return;
        }
        king.teleport(center);
        c.later(1,()->hold(king,center,remaining-1,ai,run));
    }
    private void title(Player p, String title, String sub, int ticks) {
        p.sendTitle(ChatColor.translateAlternateColorCodes('&', title), ChatColor.translateAlternateColorCodes('&', sub), 10, ticks, 20);
    }
    private final class Cast {
        final LivingEntity king;
        final Location center;
        final Wall[] walls;
        final long run;
        final Set<UUID> hit = new HashSet<>();
        Cast(LivingEntity king, Location center, Wall[] walls, long run) { this.king = king; this.center = center; this.walls = walls; this.run=run; }
        void charge(int frame) {
            if(run!=generation)return;
            if (frame >= chargeFrames(c.plugin.tuning())) {
                for (Player p : c.world().getPlayers()) {
                    title(p, "&4&l大王の炎！", "", 20);
                    p.playSound(p.getLocation(), "entity.ender_dragon.growl", org.bukkit.SoundCategory.MASTER, 1.5f, 0.8f);
                }
                burn(0); return;
            }
            if (king.isDead()) { clear(); return; }
            int t = frame + 1;
            for (Wall w : walls) for (int y = 0; y < 12; y++) if (jp.chiikawa.hwbossarena.ParticleBudget.keep()) c.world().spawnParticle(Particle.END_ROD,
                    w.center.clone().add(0, y, 0), 2, 0.3, 0, 0.3, 0, null, true);
            for (int a = 0; a < 360; a += 20) {
                double r = Math.toRadians(a);
                KingContext.particle(Particle.FLAME, center.clone().add((2 + t % 4) * Math.cos(r), 0.3, (2 + t % 4) * Math.sin(r)), 0, true);
            }
            if (t % 2 == 0) for (Player p : c.world().getPlayers()) {
                p.sendActionBar(c.plugin.component("&c&l大王の炎まで " + KingContext.number(Math.max(0, chargeFrames(c.plugin.tuning()) / 2.0 - t / 2.0)) + " 秒 &7— 光る壁の陰へ！"));
                p.playSound(p.getLocation(), "block.note_block.bass", org.bukkit.SoundCategory.MASTER, 1, 0.6f);
            }
            c.later(10, () -> charge(t));
        }
        void burn(int frame) {
            if(run!=generation)return;
            if (frame >= c.i("king.shelter.burn.hits")) { ConsoleLog.emit("HWSHELTER|end"); clear(); return; }
            if (king.isDead()) { clear(); return; }
            int t = frame + 1;
            for (int a = 0; a < 360; a += 10) {
                double r = Math.toRadians(a);
                if (jp.chiikawa.hwbossarena.ParticleBudget.keep()) c.world().spawnParticle(Particle.FLAME, center.clone().add(t * 2.4 * Math.cos(r), 1, t * 2.4 * Math.sin(r)), 2, 0, 0, 0, 0, null, true);
            }
            KingContext.sound(center, "item.firecharge.use", 2, 0.7f);
            List<Player> gl = new ArrayList<>();
            for (Player p : c.world().getPlayers()) if (ghosts.isGhost(p)) gl.add(p);
            int need = Math.max(1, (int) Math.ceil(gl.size() * c.d("king.shelter.ghost-guard.ratio")));
            Map<UUID, Integer> guards = new HashMap<>();
            if (!gl.isEmpty()) {
                List<Player> alive = c.fight.arenaPlayers();
                for (Player g : gl) {
                    double best = c.d("king.shelter.ghost-guard.range") + 0.01;
                    Player nearest = null;
                    for (Player p : alive) if (!ghosts.isGhost(p) && p.getWorld().equals(g.getWorld())) {
                        double distance = KingContext.distance(g, p);
                        if (distance < best) { best = distance; nearest = p; }
                    }
                    if (nearest != null) guards.merge(nearest.getUniqueId(), 1, Integer::sum);
                }
            }
            for (Player p : c.fight.arenaPlayers()) {
                if (ghosts.isGhost(p)) continue;
                double px = p.getLocation().getX() - center.getX(), pz = p.getLocation().getZ() - center.getZ();
                boolean safe = false;
                for (Wall w : walls) {
                    double ps = px * w.ux + pz * w.uz, pt = px * -w.uz + pz * w.ux;
                    if (ps >= w.d + 0.5 && Math.abs(pt) <= c.d("king.shelter.wall.half-width") * ps / w.d) safe = true;
                }
                int count = guards.getOrDefault(p.getUniqueId(), 0);
                if (count >= need) {
                    safe = true;
                    if (jp.chiikawa.hwbossarena.ParticleBudget.keep()) c.world().spawnParticle(Particle.SOUL, p.getLocation(), 12, 0.6, 1, 0.6, 0.02, null, true);
                    p.sendActionBar(c.plugin.component("&b&l亡霊に守られている &7（" + count + " 人）"));
                }
                if (!safe) {
                    c.fight.setSource("shelter");
                    try {
                        double hp = KingContext.maxHealth(p) * c.d("king.shelter.burn.max-hp-ratio");
                        if (hit.add(p.getUniqueId())) c.fight.trueDamage().trueDamage(p, hp, "大王の炎に焼かれた！ 壁の陰に隠れろ");
                        else c.fight.trueDamage().quiet(p, hp);
                    } finally { c.fight.setSource(null); }
                    if (!c.current()) return;
                }
            }
            c.later(c.i("king.shelter.burn.interval-ticks"), () -> burn(t));
        }
    }
}
