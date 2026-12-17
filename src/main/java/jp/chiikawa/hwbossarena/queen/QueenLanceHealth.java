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

/** 着地した槍は戦闘終了・月破壊から独立して寿命まで残る。disable時は全回収。 */
final class QueenLanceHealth implements Listener {
    private static final String PREFIX="bosses.queen.gimmicks.moon.lance.";
    private final HwBossArena plugin;
    private final QueenGimmicks owner;
    private final Map<UUID,Stuck> spears=new LinkedHashMap<>();
    static final class Stuck {
        final String key;
        final UUID queen;
        final Tuning tuning;
        final Location floor, fixed;
        final ItemDisplay display;
        final LivingEntity hitbox;
        final int end;
        final double max;
        double health;
        int refresh;
        Stuck(String key,UUID queen,Tuning tuning,Location floor,Location fixed,ItemDisplay display,
              LivingEntity hitbox,int end) {
            this.key=key;this.queen=queen;this.tuning=tuning;this.floor=floor.clone();this.fixed=fixed;
            this.display=display;this.hitbox=hitbox;this.end=end;
            max=health=tuning.d(PREFIX+"stuck-hp");
        }
    }
    QueenLanceHealth(HwBossArena plugin,QueenGimmicks owner) {this.plugin=plugin;this.owner=owner;}
    private static double n(Stuck s,String key) {return s.tuning.d(PREFIX+key);}
    private static void tag(Entity e) {e.addScoreboardTag("hwq_fx");e.addScoreboardTag("hwq_lance_stuck");e.setPersistent(false);}
    void add(String key,Tuning t,Location floor,ItemDisplay display,int end) {
        // 直径1.04の透明Slime。地面から1.04の判定が斜めに刺さった表示と重なる。
        Location fixed=floor.clone();LivingEntity hitbox;
        if(owner.simulatedFire()) hitbox=floor.getWorld().spawn(fixed,Slime.class);
        else {
            try {hitbox=(LivingEntity)MythicBukkit.inst().getAPIHelper().spawnMythicMob("HW_StuckLance",fixed);}
            catch(Exception e) {throw new IllegalStateException("HW_StuckLance spawn",e);}
        }
        ((Slime)hitbox).setSize(2);hitbox.customName(null);hitbox.setCustomNameVisible(false);hitbox.setAI(false);hitbox.setGravity(false);hitbox.setSilent(true);
        hitbox.setCollidable(true);hitbox.setRemoveWhenFarAway(false);hitbox.setMaximumNoDamageTicks(0);
        hitbox.getAttribute(Attribute.MAX_HEALTH).setBaseValue(t.d(PREFIX+"stuck-hp"));
        hitbox.getAttribute(Attribute.ARMOR).setBaseValue(0);hitbox.getAttribute(Attribute.KNOCKBACK_RESISTANCE).setBaseValue(1);
        hitbox.setHealth(t.d(PREFIX+"stuck-hp"));
        hitbox.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,PotionEffect.INFINITE_DURATION,0,false,false));
        hitbox.addScoreboardTag("hwq_lance_hitbox");tag(hitbox);tag(display);
        Stuck s=new Stuck(key,owner.fireOwner(),t,floor,fixed,display,hitbox,end);
        spears.put(hitbox.getUniqueId(),s);
        log(s,"LanceHP","entity="+hitbox.getUniqueId()+"|health="+s.health+"|endTick="+end);
    }
    private static void log(Stuck s,String name,String fields) {
        Bukkit.getConsoleSender().sendMessage("HWCAST|"+name+"@"+s.queen+"|lance="+s.key+"|"+fields+"|tick="+Bukkit.getCurrentTick());
    }
    void tick(int now) {
        for(Iterator<Stuck> it=spears.values().iterator();it.hasNext();) {
            Stuck s=it.next();
            if(now>=s.end || s.health<=0 || !s.hitbox.isValid() || !s.display.isValid()) {
                shatter(s,now>=s.end?"expired":"destroyed");it.remove();continue;
            }
            s.hitbox.setVelocity(new org.bukkit.util.Vector());
            if(s.hitbox.getLocation().distanceSquared(s.fixed)>.0001)s.hitbox.teleport(s.fixed);
            s.hitbox.getAttribute(Attribute.MAX_HEALTH).setBaseValue(s.max);
            s.hitbox.setHealth(s.health);s.hitbox.setNoDamageTicks(0);
            if(now>=s.refresh) {
                s.refresh=now+(int)n(s,"slow-refresh-ticks");
                for(Player p:s.floor.getWorld().getPlayers()) {
                    if(!p.isOnline() || p.isDead() || p.getGameMode()==GameMode.SPECTATOR || p.getGameMode()==GameMode.CREATIVE)continue;
                    if(p.getLocation().distanceSquared(s.floor)<=Math.pow(n(s,"slow-radius"),2))
                        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,(int)Math.round(n(s,"slow-seconds")*20),(int)n(s,"slow-amplifier")));
                }
            }
        }
    }
    private void shatter(Stuck s,String reason) {
        QueenParticles.sphere(s.display.getLocation(),Particle.END_ROD,48,.45);
        QueenParticles.dust(s.display.getLocation(),Color.AQUA,6,.5);
        s.floor.getWorld().playSound(s.floor,Sound.BLOCK_GLASS_BREAK,1,1.3f);
        s.display.remove();s.hitbox.remove();
        log(s,"LanceShatter","reason="+reason+"|health="+s.health);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void protect(EntityDamageEvent event) {
        Stuck s=spears.get(event.getEntity().getUniqueId());if(s==null)return;
        if(s.health<=0 || QueenMoonHealth.attacker(event)==null)event.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void damage(EntityDamageEvent event) {
        Stuck s=spears.get(event.getEntity().getUniqueId());if(s==null)return;
        Player p=QueenMoonHealth.attacker(event);if(p!=null)credit(s,p,event.getFinalDamage());
    }
    double credit(Stuck s,Player p,double damage) {
        if(s.health<=0 || !Double.isFinite(damage) || damage<=0)return 0;
        double applied=Math.min(s.health,damage);s.health-=applied;
        log(s,"LanceDamage","player="+p.getName()+"|damage="+applied+"|health="+s.health);
        if(s.health<=0) {
            // 11-07 壊した人（最後の一撃）の月の蝕みを戻す
            int back=owner.erosion.reduce(p,(int)owner.n("erosion.lance-break-levels",1));
            if(back>0) {
                p.getWorld().spawnParticle(org.bukkit.Particle.END_ROD,p.getLocation().add(0,1,0),jp.chiikawa.hwbossarena.ParticleBudget.count(12),.3,.5,.3,.02);
                p.playSound(p.getLocation(),org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_CHIME,1,1.4f);
            }
            log(s,"LanceBreakCure","player="+p.getName()+"|levels="+back);
        }
        return applied;
    }
    @EventHandler(ignoreCancelled=true) public void split(SlimeSplitEvent event) {if(spears.containsKey(event.getEntity().getUniqueId()))event.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void heal(EntityRegainHealthEvent event) {if(spears.containsKey(event.getEntity().getUniqueId()))event.setCancelled(true);}
    @EventHandler public void death(EntityDeathEvent event) {if(spears.containsKey(event.getEntity().getUniqueId())) {event.getDrops().clear();event.setDroppedExp(0);}}
    void cleanup() {for(Stuck s:spears.values()){s.display.remove();s.hitbox.remove();}spears.clear();}
}
