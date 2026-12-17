package jp.chiikawa.hwbossarena.queen;

import io.lumine.mythic.bukkit.MythicBukkit;
import java.util.*;
import jp.chiikawa.hwbossarena.HwBossArena;
import jp.chiikawa.hwbossarena.Tuning;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;

/** 第2ラウンドの戦闘所有ギミック。刻限だけは月落としの停止時間も数える。 */
final class QueenRoundTwo implements Listener {
    private static final String PREFIX="bosses.queen.gimmicks.";
    private static final Color CYAN=Color.fromRGB(140,235,255);
    private final HwBossArena plugin;
    private final QueenGimmicks owner;
    private final QueenDisplays fx=new QueenDisplays();
    private final Random random=new Random();
    private final List<Share> shares=new ArrayList<>();
    private final List<Pillar> pillars=new ArrayList<>();
    private final Map<UUID,Shadow> shadows=new LinkedHashMap<>();
    private ThreadLink thread;
    private int started, shareAt, pillarAt, shadowAt, threadAt, dawnStage=-1;
    private boolean running, dawn;
    private long sequence;

    private record Share(String key,Player target,boolean full,int end,Tuning tuning) {}
    private static final class Pillar {
        final String key; final Location floor; final Tuning tuning; final int start,end;
        int passed, nextHit;
        Pillar(String key,Location floor,Tuning tuning,int start,int end) {
            this.key=key;this.floor=floor;this.tuning=tuning;this.start=start;this.end=end;nextHit=start;
        }
    }
    private static final class Shadow {
        final String key; final Tuning tuning; final LivingEntity hitbox;
        final int end; final double max;
        Location floor; double health;
        Shadow(String key,Tuning tuning,LivingEntity hitbox,Location floor,int end) {
            this.key=key;this.tuning=tuning;this.hitbox=hitbox;this.floor=floor;this.end=end;
            max=health=n(tuning,"shadow.health",40);
        }
    }
    private record ThreadLink(String key,Player a,Player b,int start,int end,Tuning tuning,List<double[]> ranges) {}

    QueenRoundTwo(HwBossArena plugin,QueenGimmicks owner) {
        this.plugin=plugin;this.owner=owner;
        if(!owner.simulatedFire())Bukkit.getPluginManager().registerEvents(this,plugin);
    }
    private static double n(Tuning tuning,String key,double fallback) {
        Object value=tuning.get(PREFIX+key);
        return value instanceof Number number && Double.isFinite(number.doubleValue()) && number.doubleValue()>=0
                ?number.doubleValue():fallback;
    }
    private static int ticks(Tuning tuning,String key,double fallback) {
        return Math.max(1,(int)Math.round(n(tuning,key,fallback)*20));
    }
    private double n(String key,double fallback) {return n(plugin.tuning(),key,fallback);}
    private int ticks(String key,double fallback) {return ticks(plugin.tuning(),key,fallback);}
    private String key(String name) {return "round2/"+name+"/"+(++sequence);}
    private static void tag(Entity entity) {entity.addScoreboardTag("hwq_fx");entity.setPersistent(false);}

    void start(int now) {
        cleanup();running=true;started=now;
        shareAt=now+ticks("share.period-seconds",40);
        shadowAt=now+ticks("shadow.period-seconds",45);
    }
    void phase(int phase,int now) {
        if(phase>=2 && pillarAt==0)pillarAt=now+ticks("pillar.period-seconds",60);
        if(phase>=3 && threadAt==0)threadAt=now+ticks("thread.period-seconds",50);
    }
    boolean command(String action,int now) {
        switch(action) {
            case "share" -> {if(owner.moon.up())share(now);}
            case "pillar" -> pillar(now);
            case "shadow" -> {if(owner.moon.up())shadow(now);}
            case "dawn" -> {started=now-ticks("dawn.start-seconds",600);tickDawn(now);}
            case "thread" -> thread(now);
            default -> {return false;}
        }
        return true;
    }
    void tick(int now,boolean auto) {
        if(!running)return;
        tickDawn(now);
        if(owner.moonfallActive())return;
        fx.tick(now);
        tickShare(now);tickPillars(now);tickShadows(now);tickThread(now);
        if(!auto || !owner.roundReady() || owner.players().isEmpty())return;
        if(!owner.judgementActive() && owner.moon.up() && now>=shareAt && shares.isEmpty()) {
            share(now);shareAt=now+ticks("share.period-seconds",40);
        }
        if(owner.moon.up() && now>=shadowAt && shadows.isEmpty()) {
            shadow(now);shadowAt=now+ticks("shadow.period-seconds",45);
        }
        if(!owner.judgementActive() && owner.roundPhase()>=2 && pillarAt!=0 && now>=pillarAt && pillars.isEmpty()) {
            pillar(now);pillarAt=now+ticks("pillar.period-seconds",60);
        }
        if(!owner.judgementActive() && owner.roundPhase()>=3 && threadAt!=0 && now>=threadAt && thread==null && owner.players().size()>=2) {
            thread(now);threadAt=now+ticks("thread.period-seconds",50);
        }
    }
    private void share(int now) {
        if(owner.judgementActive())return;
        if(!shares.isEmpty())return;
        List<Player> players=owner.players();if(players.isEmpty())return;
        Tuning t=plugin.tuning();boolean full=owner.fullMoon();
        List<Player> targets=full?List.of(players.get(random.nextInt(players.size()))):players;
        int end=now+ticks(t,full?"share.full-warning-seconds":"share.new-warning-seconds",full?5:6);
        for(Player target:targets) {
            String key=key("share");shares.add(new Share(key,target,full,end,t));
            fx.ring(key,full?"gold":"white",target.getLocation(),n(t,"share.radius",4));
        }
        for(Player p:players)p.sendMessage(Component.text(full?"§6集まれ！":"§f散れ！"));
        owner.sound("share", false);
        owner.log("MoonShare","mode="+(full?"full":"new")+"|targets="+targets.size()+"|impactTick="+end);
    }
    private void tickShare(int now) {
        for(Iterator<Share> it=shares.iterator();it.hasNext();) {
            Share s=it.next();
            if(!owner.eligible(s.target)) {fx.remove(s.key);it.remove();continue;}
            Location at=s.target.getLocation();double radius=n(s.tuning,"share.radius",4);
            fx.ring(s.key,s.full?"gold":"white",at,radius);
            if(now<s.end) {
                if(now%5==0)QueenParticles.rotatingRing(QueenDisplays.ground(at),radius,.15,Particle.END_ROD,8,now*.08,s.full?1:-1);
                continue;
            }
            List<Player> hit=owner.players().stream().filter(p->p.getLocation().distanceSquared(at)<=radius*radius).toList();
            double amount=s.full?n(s.tuning,"share.full-damage",60)/Math.max(1,hit.size()):n(s.tuning,"share.new-damage",18);
            owner.sound("share", true);
            for(Player p:hit)owner.damage(p,amount);
            QueenParticles.shockwave(at,Particle.END_ROD,40,.4,.3);
            owner.log("MoonShareResult","mode="+(s.full?"full":"new")+"|players="+hit.size()+"|damage="+amount);
            fx.remove(s.key);it.remove();
        }
    }
    private void pillar(int now) {
        if(owner.judgementActive())return;
        if(!pillars.isEmpty())return;
        Tuning t=plugin.tuning();int count=Math.max(1,(int)n(t,"pillar.count",3));
        int end=now+ticks(t,"pillar.duration-seconds",8);
        Location center=owner.center();double radius=n(t,"pillar.radius",55);
        for(int i=0;i<count;i++) {
            double angle=i*Math.PI*2/count;
            Location at=QueenDisplays.ground(center.clone().add(Math.cos(angle)*radius,0,Math.sin(angle)*radius));
            String key=key("pillar");pillars.add(new Pillar(key,at,t,now,end));
            fx.beam(key+"/column",at,at.clone().add(0,n(t,"pillar.height",12),0),n(t,"pillar.beam-width",1));
            fx.put(key+"/sigil","hwq_sigil_gold",at.clone().add(0,.12,0),4,1,4,0);
        }
        for(Player p:owner.players())p.sendMessage(Component.text("§6光を遮れ！"));
        owner.sound("pillar", false);
        owner.log("MoonPillar","count="+count+"|endTick="+end);
        tickPillars(now); // 開始tickを含め、8秒を160tickとして数える。
    }
    private void tickPillars(int now) {
        if(pillars.isEmpty())return;
        if(now>=pillars.getFirst().end) {
            owner.sound("pillar", true);
            int full=0;
            for(Pillar p:pillars) {
                boolean filled=p.passed>=(p.end-p.start)*n(p.tuning,"pillar.full-ratio",.5);
                if(filled)full++;
                owner.log("MoonPillarResult","pillar="+p.key+"|passedTicks="+p.passed+"|totalTicks="+(p.end-p.start)+"|full="+filled);
                fx.clear(p.key);
            }
            Tuning t=pillars.getFirst().tuning;
            if(full>0) {
                double ratio=full*n(t,"pillar.fail-max-health-ratio",.10);
                for(Player p:owner.players())plugin.fight().trueDamage().trueDamage(p,owner.incoming(p,owner.erosion.originalMax(p)*ratio),"月光の柱守り");
                owner.heal(full*n(t,"pillar.heal-max-health",.02));
            }
            owner.log("MoonPillarTotal","full="+full+"|count="+pillars.size());pillars.clear();return;
        }
        List<Player> players=owner.players();Location from=owner.queen().getLocation().add(0,1,0);
        for(Pillar p:pillars) {
            Location to=p.floor.clone().add(0,1,0);
            QueenCollisions.Hit blocker=QueenCollisions.first(from,to,players,n(p.tuning,"pillar.beam-width",1)/2);
            if(blocker==null)p.passed++;
            else {
                to=blocker.at();
                if(now>=p.nextHit) {
                    owner.sound("pillar", true);
                    owner.damage(blocker.player(),n(p.tuning,"pillar.block-damage",4));
                    p.nextHit=now+Math.max(1,(int)n(p.tuning,"pillar.hit-interval-ticks",10));
                }
            }
            if(now%2==0)line(from,to,QueenParticles.GOLD,.28);
        }
    }
    private void shadow(int now) {
        if(!shadows.isEmpty())return;
        for(Player p:owner.players())p.sendMessage(Component.text("§8影を止めろ！"));
        Tuning t=plugin.tuning();int count=Math.max(1,(int)n(t,"shadow.count",3));
        Location floor=owner.arenaFloor();
        for(int i=0;i<count;i++) {
            double angle=i*Math.PI*2/count;
            Location at=QueenDisplays.ground(floor.clone().add(Math.cos(angle)*1.4,0,Math.sin(angle)*1.4));
            LivingEntity hitbox;
            if(owner.simulatedFire())hitbox=at.getWorld().spawn(at,Slime.class);
            else {
                try {hitbox=(LivingEntity)MythicBukkit.inst().getAPIHelper().spawnMythicMob("HW_QueenShadow",at);}
                catch(Exception e) {throw new IllegalStateException("HW_QueenShadow spawn",e);}
            }
            ((Slime)hitbox).setSize(2);hitbox.customName(null);hitbox.setCustomNameVisible(false);hitbox.setAI(false);hitbox.setGravity(false);hitbox.setSilent(true);
            hitbox.setCollidable(true);hitbox.setRemoveWhenFarAway(false);hitbox.setMaximumNoDamageTicks(0);
            hitbox.getAttribute(Attribute.MAX_HEALTH).setBaseValue(n(t,"shadow.health",40));
            hitbox.getAttribute(Attribute.ARMOR).setBaseValue(0);hitbox.getAttribute(Attribute.KNOCKBACK_RESISTANCE).setBaseValue(1);
            hitbox.setHealth(n(t,"shadow.health",40));
            hitbox.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,PotionEffect.INFINITE_DURATION,0,false,false));
            tag(hitbox);hitbox.addScoreboardTag("hwq_shadow_hitbox");
            String key=key("shadow");Shadow s=new Shadow(key,t,hitbox,at,now+ticks(t,"shadow.lifetime-seconds",12));
            shadows.put(hitbox.getUniqueId(),s);renderShadow(s,now);
        }
        owner.sound("shadow", false);
        owner.log("MoonShadow","count="+count+"|tick="+now);
    }
    private void renderShadow(Shadow s,int now) {
        double scale=n(s.tuning,"shadow.scale",.8);
        fx.put(s.key,"hwq_void",s.floor.clone().add(0,.55,0),scale,scale,scale,now*.08);
    }
    private void tickShadows(int now) {
        List<Player> players=owner.players();Location center=owner.center();
        for(Iterator<Shadow> it=shadows.values().iterator();it.hasNext();) {
            Shadow s=it.next();
            if(s.health<=0 || !s.hitbox.isValid() || now>=s.end) {
                removeShadow(s,s.health<=0?"destroyed":"expired");it.remove();continue;
            }
            Player target=players.stream().max(Comparator.comparingDouble(p->p.getLocation().distanceSquared(center))).orElse(null);
            if(target!=null) {
                Vector movement=target.getLocation().toVector().subtract(s.floor.toVector());movement.setY(0);
                double distance=movement.length();
                if(distance>1e-8)movement.multiply(Math.min(n(s.tuning,"shadow.speed",4)/20,distance)/distance);
                s.floor=QueenDisplays.ground(s.floor.clone().add(movement).add(0,1,0));
                if(s.floor.distanceSquared(target.getLocation())<=Math.pow(n(s.tuning,"shadow.trigger-radius",1.5),2)) {
                    owner.sound("shadow", true);
                    double radius=n(s.tuning,"shadow.blast-radius",3);
                    for(Player p:players)if(p.getLocation().distanceSquared(s.floor)<=radius*radius)owner.damage(p,n(s.tuning,"shadow.damage",20));
                    QueenParticles.shockwave(s.floor,Particle.SMOKE,48,.4,.4);
                    removeShadow(s,"exploded");it.remove();continue;
                }
            } else s.floor=QueenDisplays.ground(s.floor.clone().add(0,1,0));
            s.hitbox.setVelocity(new Vector());s.hitbox.teleport(s.floor);s.hitbox.setNoDamageTicks(0);
            s.hitbox.getAttribute(Attribute.MAX_HEALTH).setBaseValue(s.max);s.hitbox.setHealth(s.health);
            renderShadow(s,now);
            QueenParticles.rise(s.floor.clone().add(0,.3,0),Particle.SMOKE,2,.08);
            if(now%3==0)QueenParticles.directed(s.floor.clone().add(0,.5,0),Particle.LARGE_SMOKE,new Vector(random.nextDouble()-.5,.5,random.nextDouble()-.5),.1);
        }
    }
    private void removeShadow(Shadow s,String reason) {
        QueenParticles.sphere(s.floor.clone().add(0,.5,0),Particle.SMOKE,36,.32);
        fx.remove(s.key);s.hitbox.remove();
        owner.log("MoonShadowResult","shadow="+s.key+"|reason="+reason+"|health="+s.health);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void protectShadow(EntityDamageEvent event) {
        Shadow s=shadows.get(event.getEntity().getUniqueId());if(s==null)return;
        if(s.health<=0 || QueenMoonHealth.attacker(event)==null)event.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void damageShadow(EntityDamageEvent event) {
        Shadow s=shadows.get(event.getEntity().getUniqueId());if(s==null || s.health<=0)return;
        Player p=QueenMoonHealth.attacker(event);double damage=event.getFinalDamage();
        if(p==null || !Double.isFinite(damage) || damage<=0)return;
        double applied=Math.min(s.health,damage);s.health-=applied;
        owner.log("MoonShadowDamage","player="+p.getName()+"|damage="+applied+"|health="+s.health);
    }
    @EventHandler(ignoreCancelled=true) public void split(SlimeSplitEvent event) {
        if(shadows.containsKey(event.getEntity().getUniqueId()))event.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void healShadow(EntityRegainHealthEvent event) {
        if(shadows.containsKey(event.getEntity().getUniqueId()))event.setCancelled(true);
    }
    @EventHandler public void deathShadow(EntityDeathEvent event) {
        if(shadows.containsKey(event.getEntity().getUniqueId())) {event.getDrops().clear();event.setDroppedExp(0);}
    }
    private void tickDawn(int now) {
        int elapsed=now-started, threshold=ticks("dawn.start-seconds",600);
        if(elapsed<threshold)return;
        int stage=(elapsed-threshold)/ticks("dawn.step-seconds",60);
        if(!dawn) {
            dawn=true;
            for(Player p:owner.players())p.sendMessage(Component.text("§c夜が明けていく…"));
        }
        if(stage!=dawnStage) {
            dawnStage=stage;
            owner.log("QueenDawn","stage="+stage+"|multiplier="+dawnMultiplier()+"|elapsedTicks="+elapsed);
        }
    }
    boolean dawnActive() {return dawn;}
    double dawnMultiplier() {return dawn?1+Math.max(0,dawnStage)*n("dawn.damage-per-step",.1):1;}
    String dawnLabel() {
        if(!running)return "";
        return dawn ? " §c夜が明けていく…" : " §7夜明けが近い…";
    }
    private void thread(int now) {
        if(owner.judgementActive())return;
        if(thread!=null)return;
        List<Player> players=new ArrayList<>(owner.players());if(players.size()<2)return;
        Collections.shuffle(players,random);Tuning t=plugin.tuning();
        thread=new ThreadLink(key("thread"),players.get(0),players.get(1),now,now+ticks(t,"thread.duration-seconds",10),t,ranges(t));
        owner.sound("thread", false);
        owner.log("StarThread","first="+thread.a.getName()+"|second="+thread.b.getName()+"|endTick="+thread.end);
    }
    private static List<double[]> ranges(Tuning t) {
        Object raw=t.get(PREFIX+"thread.ranges");List<double[]> result=new ArrayList<>();
        if(raw instanceof List<?> list)for(Object value:list) {
            if(!(value instanceof String text))continue;
            String[] parts=text.split("-",2);if(parts.length!=2)continue;
            try {
                double min=Double.parseDouble(parts[0].trim()),max=Double.parseDouble(parts[1].trim());
                if(Double.isFinite(min) && Double.isFinite(max) && min>=0 && max>=min)result.add(new double[]{min,max});
            } catch(NumberFormatException ignored) { }
        }
        return result.isEmpty()?List.of(new double[]{8,15},new double[]{12,20},new double[]{5,11},new double[]{10,17},new double[]{7,13}):result;
    }
    private void tickThread(int now) {
        if(thread==null)return;
        ThreadLink s=thread;
        if(now>=s.end || !owner.eligible(s.a) || !owner.eligible(s.b)) {
            owner.log("StarThreadResult",now>=s.end?"end":"player_left");thread=null;fx.clear(s.key);return;
        }
        int step=Math.min(s.ranges.size()-1,(now-s.start)/ticks(s.tuning,"thread.range-seconds",2));
        double[] range=s.ranges.get(step);
        Location a=s.a.getLocation().add(0,1,0),b=s.b.getLocation().add(0,1,0);
        double distance=a.distance(b);boolean safe=distance>=range[0] && distance<=range[1];
        line(a,b,safe?CYAN:Color.RED,.15);
        String message=distance<range[0]?"離れろ！":distance>range[1]?"近づけ！":"その間合いを保て！";
        s.a.sendActionBar(Component.text((safe?"§b":"§c")+message));s.b.sendActionBar(Component.text((safe?"§b":"§c")+message));
        int interval=Math.max(1,(int)n(s.tuning,"thread.hit-interval-ticks",10));
        if(!safe && (now-s.start)%interval==0) {
            owner.sound("thread", true);
            double amount=n(s.tuning,"thread.damage",6);owner.damage(s.a,amount);owner.damage(s.b,amount);
        }
    }
    /** 色付きの粒と線の進行方向を持つ白い粒を併用する。 */
    private static void line(Location from,Location to,Color color,double speed) {
        Vector delta=to.toVector().subtract(from.toVector());double length=delta.length();if(length<1e-8)return;
        int points=Math.min(96,Math.max(1,(int)Math.ceil(length/.75)));
        for(int i=0;i<=points;i++) {
            Location at=from.clone().add(delta.clone().multiply(i/(double)points));
            QueenParticles.emit(at,Particle.DUST,1,0,0,0,0,new Particle.DustOptions(color,.65f));
            if(i%4==0)QueenParticles.directed(at,Particle.END_ROD,delta,speed);
        }
    }
    /** 月落とし割り込みでは刻限の起点・段階を保持する。 */
    void interrupt() {
        shares.clear();pillars.clear();thread=null;
        for(Shadow s:shadows.values()) {s.hitbox.remove();}
        shadows.clear();fx.cleanup();
    }
    void moonBroken() {
        for(Share s:shares)fx.remove(s.key);
        shares.clear();
        for(Shadow s:shadows.values()) {fx.remove(s.key);s.hitbox.remove();}
        shadows.clear();
    }
    void shiftTimers(int elapsed) {
        shareAt+=elapsed;shadowAt+=elapsed;
        if(pillarAt!=0)pillarAt+=elapsed;
        if(threadAt!=0)threadAt+=elapsed;
    }
    void cleanup() {
        interrupt();running=false;dawn=false;dawnStage=-1;started=shareAt=pillarAt=shadowAt=threadAt=0;
    }
}
