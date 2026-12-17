package jp.chiikawa.hwbossarena.queen;

import io.lumine.mythic.bukkit.MythicBukkit;
import java.util.*;
import jp.chiikawa.hwbossarena.*;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;

/** 月破壊後も残る、戦闘に所有された破壊可能な投射物偏向点。 */
final class QueenBlackHoles implements Listener {
    private static final String PREFIX="bosses.queen.gimmicks.moon.blackhole.";
    private final HwBossArena plugin;
    private final QueenGimmicks owner;
    private final QueenDisplays fx=new QueenDisplays();
    private final Map<UUID,Hole> holes=new LinkedHashMap<>();
    private final Random random=new Random();
    private long sequence;
    private static final class Hole {
        final String key; final Tuning tuning; final Location center,fixed;
        final LivingEntity hitbox; final double max;
        double health;
        Hole(String key,Tuning tuning,Location center,LivingEntity hitbox) {
            this.key=key;this.tuning=tuning;this.center=center;this.fixed=center.clone().subtract(0,1.04,0);
            this.hitbox=hitbox;max=health=tuning.d(PREFIX+"hp");
        }
    }
    QueenBlackHoles(HwBossArena plugin,QueenGimmicks owner) {this.plugin=plugin;this.owner=owner;}
    private static double n(Tuning t,String key) {return t.d(PREFIX+key);}
    private static void tag(Entity entity) {entity.addScoreboardTag("hwq_fx");entity.addScoreboardTag("hwq_blackhole");entity.setPersistent(false);}
    void spawn() {
        Tuning t=plugin.tuning();
        if(!owner.moon.up() || holes.size()>=(int)n(t,"max-alive"))return;
        double angle=random.nextDouble()*Math.PI*2,radius=Math.sqrt(random.nextDouble())*n(t,"radius");
        Location at=QueenDisplays.ground(owner.arenaFloor().add(Math.cos(angle)*radius,0,Math.sin(angle)*radius));
        at.add(0,n(t,"height-min")+random.nextDouble()*(n(t,"height-max")-n(t,"height-min")),0);
        Location fixed=at.clone().subtract(0,1.04,0);LivingEntity hitbox;
        if(owner.simulatedFire())hitbox=at.getWorld().spawn(fixed,Slime.class);
        else {
            try {hitbox=(LivingEntity)MythicBukkit.inst().getAPIHelper().spawnMythicMob("HW_QueenBlackHole",fixed);}
            catch(Exception e) {throw new IllegalStateException("HW_QueenBlackHole spawn",e);}
        }
        // 幅2.08。矢が吸収半径0.8へ入る手前で衝突でき、HPへ実ダメージが届く。
        ((Slime)hitbox).setSize(4);hitbox.customName(null);hitbox.setCustomNameVisible(false);hitbox.setAI(false);hitbox.setGravity(false);hitbox.setSilent(true);
        hitbox.setCollidable(true);hitbox.setRemoveWhenFarAway(false);hitbox.setMaximumNoDamageTicks(0);
        hitbox.getAttribute(Attribute.MAX_HEALTH).setBaseValue(n(t,"hp"));hitbox.setHealth(n(t,"hp"));
        hitbox.getAttribute(Attribute.ARMOR).setBaseValue(0);hitbox.getAttribute(Attribute.KNOCKBACK_RESISTANCE).setBaseValue(1);
        hitbox.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,PotionEffect.INFINITE_DURATION,0,false,false));tag(hitbox);
        String key="blackhole/"+(++sequence);Hole h=new Hole(key,t,at,hitbox);holes.put(hitbox.getUniqueId(),h);
        double scale=n(t,"scale");tag(fx.put(key,"hwq_void",at,scale,scale,scale,0));
        owner.sound("blackhole", false);
        owner.fireLog("BlackHole","entity="+hitbox.getUniqueId()+"|health="+h.health+"|tick="+Bukkit.getCurrentTick());
    }
    void tick(int now) {
        for(Iterator<Hole> it=holes.values().iterator();it.hasNext();) {
            Hole h=it.next();
            if(h.health<=0 || !h.hitbox.isValid()) {shatter(h);it.remove();continue;}
            h.hitbox.setVelocity(new Vector());
            if(h.hitbox.getLocation().distanceSquared(h.fixed)>.0001)h.hitbox.teleport(h.fixed);
            h.hitbox.getAttribute(Attribute.MAX_HEALTH).setBaseValue(h.max);h.hitbox.setHealth(h.health);h.hitbox.setNoDamageTicks(0);
            double scale=n(h.tuning,"scale"),rotation=now*Math.PI*2/(n(h.tuning,"rotation-seconds")*20);
            fx.put(h.key,"hwq_void",h.center,scale,scale,scale,rotation);
            if(now%4==0) {
                for(int i=0;i<4;i++) {
                double a=random.nextDouble()*Math.PI*2;
                Vector offset=new Vector(Math.cos(a)*1.6,(random.nextDouble()-.5)*1.2,Math.sin(a)*1.6);
                Location from=h.center.clone().add(offset);
                Color color=now%8==0?Color.fromRGB(90,20,125):Color.fromRGB(15,3,22);
                QueenParticles.dust(from,color,1,.02);
                QueenParticles.swirl(from,h.center,Particle.SOUL_FIRE_FLAME,1,.28);
                }
                if(now%8==0)QueenParticles.gather(h.center,Particle.END_ROD,4,1.2,.18);
            }
            double pull=n(h.tuning,"pull-radius"),absorb=n(h.tuning,"absorb-radius"),bend=n(h.tuning,"bend");
            for(Entity entity:h.center.getWorld().getNearbyEntities(h.center,pull,pull,pull)) {
                if(!(entity instanceof Projectile shot) || !(shot.getShooter() instanceof Player))continue;
                Vector to=h.center.toVector().subtract(shot.getLocation().toVector());double distance=to.length();
                if(distance>pull)continue;
                if(distance<=absorb) {owner.sound("blackhole", true);shot.remove();continue;}
                Vector velocity=shot.getVelocity();double speed=velocity.length();if(speed<1e-8)continue;
                // 11-05: 近いほど強く・縁で 0（範囲を広げても遠くは弱く曲げる）
                double near=bend*Math.max(0,1-distance/pull);
                Vector direction=velocity.multiply((1-near)/speed).add(to.multiply(near/distance));
                if(direction.lengthSquared()<1e-10)direction=h.center.toVector().subtract(shot.getLocation().toVector());
                shot.setVelocity(direction.normalize().multiply(speed));
            }
        }
    }
    private void shatter(Hole h) {
        owner.sound("blackhole", true);
        QueenParticles.sphere(h.center,Particle.SOUL_FIRE_FLAME,48,.5);
        QueenParticles.dust(h.center,QueenParticles.PURPLE,6,.7);
        h.center.getWorld().playSound(h.center,Sound.BLOCK_GLASS_BREAK,1,.6f);
        fx.remove(h.key);h.hitbox.remove();owner.fireLog("BlackHoleShatter","health="+h.health);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void protect(EntityDamageEvent event) {
        Hole h=holes.get(event.getEntity().getUniqueId());
        if(h!=null && (h.health<=0 || QueenMoonHealth.attacker(event)==null))event.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void damage(EntityDamageEvent event) {
        Hole h=holes.get(event.getEntity().getUniqueId());if(h==null || h.health<=0)return;
        Player p=QueenMoonHealth.attacker(event);double damage=event.getFinalDamage();
        if(p==null || !Double.isFinite(damage) || damage<=0)return;
        double applied=Math.min(h.health,damage);h.health-=applied;
        owner.fireLog("BlackHoleDamage","player="+p.getName()+"|damage="+applied+"|health="+h.health);
    }
    @EventHandler(ignoreCancelled=true) public void split(SlimeSplitEvent e) {if(holes.containsKey(e.getEntity().getUniqueId()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void heal(EntityRegainHealthEvent e) {if(holes.containsKey(e.getEntity().getUniqueId()))e.setCancelled(true);}
    @EventHandler public void death(EntityDeathEvent e) {if(holes.containsKey(e.getEntity().getUniqueId())) {e.getDrops().clear();e.setDroppedExp(0);}}
    void cleanup() {for(Hole h:holes.values()) {h.hitbox.remove();}holes.clear();fx.cleanup();}
}
