package jp.chiikawa.hwbossarena.king;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import jp.chiikawa.hwbossarena.ConsoleLog;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Silverfish;
import org.bukkit.entity.Vex;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;

/** hw-kingdoom.sk 1883–2020. Spawn NBT and command spelling match the source. */
final class SoulsSkill {
    private final KingContext c;
    private final Set<LivingEntity> owned = new LinkedHashSet<>();
    SoulsSkill(KingContext c) { this.c = c; }
    private Location spot(double angle) {
        Location center = c.center();
        for (int attempt = 0; attempt < c.i("king.souls.placement-attempts"); attempt++) {
            double a = Math.toRadians(angle + KingContext.random(-c.d("king.souls.angle-jitter-degrees"), c.d("king.souls.angle-jitter-degrees")));
            Location l = center.clone().add(c.d("king.souls.spawn-radius") * Math.cos(a), 0, c.d("king.souls.spawn-radius") * Math.sin(a));
            if (c.air(l.getX(), l.getY(), l.getZ()) && !c.air(l.getX(), l.getY() - 1, l.getZ())
                    && c.clearPath(center.getX(), center.getZ(), l.getX(), l.getZ())) return l;
        }
        double a = Math.toRadians(angle);
        return center.clone().add(c.d("king.souls.spawn-radius") * Math.cos(a), 0, c.d("king.souls.spawn-radius") * Math.sin(a));
    }
    void cast(String uuid) {
        if (!(c.entity(uuid, EntityType.WITHER_SKELETON) instanceof LivingEntity king)) return;
        double base = KingContext.random(0, 360);
        List<LivingEntity> souls = new ArrayList<>();
        for (int n = 1; n <= c.i("king.souls.ground-count") + c.i("king.souls.flying-count"); n++) {
            Location l = spot(base + n * (360.0 / (c.i("king.souls.ground-count") + c.i("king.souls.flying-count"))));
            LivingEntity e;
            if (n <= c.i("king.souls.ground-count")) {
                e = c.world().spawn(l, Silverfish.class);
                c.plugin.dispatch("data merge entity " + e.getUniqueId() + " {NoAI:1b,Silent:1b,Glowing:1b,PersistenceRequired:1b,CustomNameVisible:1b,Tags:[\"hwsoul\",\"hwsoulground\"],CustomName:{text:\"地を這う魂\",color:\"dark_aqua\"},Health:1f,attributes:[{id:\"minecraft:max_health\",base:1d}]}");
            } else {
                e = c.world().spawn(l.add(0, c.d("king.souls.flying-height"), 0), Vex.class);
                c.plugin.dispatch("data merge entity " + e.getUniqueId() + " {NoAI:1b,Silent:1b,Glowing:1b,NoGravity:1b,PersistenceRequired:1b,CustomNameVisible:1b,Tags:[\"hwsoul\",\"hwsoulfly\"],CustomName:{text:\"空を飛ぶ魂\",color:\"aqua\"},Health:1f,attributes:[{id:\"minecraft:max_health\",base:1d}]}");
            }
            souls.add(e); owned.add(e);
        }
        KingContext.sound(king, "entity.wither.ambient", 2, 0.5f);
        tick(king, souls, 0);
    }
    private void kill(LivingEntity e) {
        e.damage(Double.POSITIVE_INFINITY, DamageSource.builder(DamageType.GENERIC_KILL).build());
        if (e.isValid()) e.remove();
        owned.remove(e);
    }
    private void finish(List<LivingEntity> souls) {
        for (LivingEntity e : souls) { if (!e.isDead()) kill(e); owned.remove(e); }
    }
    private void tick(LivingEntity king, List<LivingEntity> souls, int t) {
        if (t >= c.i("king.souls.frames")) { finish(souls); return; }
        t++;
        if (!c.fight.active() || king.isDead() || souls.isEmpty()) { finish(souls); return; }
        Location kl = king.getLocation();
        c.state("souls", souls.size());
        List<LivingEntity> gone = new ArrayList<>();
        for (LivingEntity e : souls) {
            if (e.isDead()) { gone.add(e); continue; }
            boolean fly = e.getScoreboardTags().contains("hwsoulfly");
            Location at = e.getLocation();
            double x = kl.getX() - at.getX(), z = kl.getZ() - at.getZ(), d = Math.hypot(x, z);
            if (d <= c.d("king.souls.heal-range")) {
                KingContext.heal(king, c.d("king.souls.heal"));
                ConsoleLog.emit("HWHEAL|souls|" + KingContext.number(c.d("king.souls.heal")) + "|" + fly);
                KingContext.sound(kl, "entity.allay.item_given", 2, 0.5f);
                gone.add(e); kill(e);
            } else {
                double step = fly ? c.d("king.souls.flying-step") : c.d("king.souls.ground-step");
                Location next = new Location(c.world(), at.getX() + x / d * step, c.center().getY() + (fly ? c.d("king.souls.flying-height") : 0), at.getZ() + z / d * step);
                e.teleport(next);
                if (t % 2 == 0) if (jp.chiikawa.hwbossarena.ParticleBudget.keep()) c.world().spawnParticle(Particle.SOUL_FIRE_FLAME, next.clone().add(0, 0.3, 0), 2, 0.1, 0.1, 0.1, 0, null, true);
                if (!fly) for (Player p : c.fight.arenaPlayers()) if (!e.isDead() && KingContext.distance(p.getLocation(), next) <= c.d("king.souls.catch-radius")) {
                    if (!c.normalDamage(p, c.d("king.souls.catch-damage"), "soulcatch")) return;
                    c.plugin.text(p, "&3魂を受け止めた！");
                    gone.add(e); kill(e);
                }
            }
        }
        for (Player p : c.world().getPlayers()) if (c.fight.deadPlayers().contains(p.getUniqueId()) && p.getGameMode() == GameMode.SPECTATOR)
            for (LivingEntity e : souls) if (!e.isDead() && KingContext.distance(p, e) <= c.d("king.souls.ghost-catch-radius")) {
                c.plugin.text(p, "&3魂を祓った！");
                p.playSound(p.getLocation(), "entity.allay.death", org.bukkit.SoundCategory.MASTER, 1, 1.4f);
                gone.add(e); kill(e);
            }
        for (LivingEntity e : gone) { souls.remove(e); owned.remove(e); }
        int frame = t;
        c.later(c.i("king.souls.frame-ticks"), () -> tick(king, souls, frame));
    }
    void damage(EntityDamageEvent event) {
        Entity victim = event.getEntity();
        if ((victim.getType() != EntityType.SILVERFISH && victim.getType() != EntityType.VEX) || !victim.getScoreboardTags().contains("hwsoul")) return;
        Entity attacker = event instanceof EntityDamageByEntityEvent by ? by.getDamager() : null;
        if (attacker instanceof Projectile p) attacker = p.getShooter() instanceof Entity e ? e : null;
        if (!(attacker instanceof Player) || (victim.getScoreboardTags().contains("hwsoulfly") && event.getCause() != EntityDamageEvent.DamageCause.PROJECTILE)) event.setCancelled(true);
    }
    void cleanup(boolean wipe) {
        if (!wipe && c.world() != null) {
            c.plugin.dispatch("kill @e[tag=hwsoul]");
            for (LivingEntity e : List.copyOf(owned)) if (!e.isDead()) e.remove();
        }
        owned.clear();
    }
}
