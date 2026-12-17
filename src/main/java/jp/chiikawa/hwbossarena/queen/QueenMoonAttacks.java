package jp.chiikawa.hwbossarena.queen;

import java.util.*;
import jp.chiikawa.hwbossarena.*;
import org.bukkit.*;
import org.bukkit.entity.*;

/** 満ち欠けと通常技のロックから独立する月の技。予約・飛行・予兆を同じtickで所有する。 */
final class QueenMoonAttacks {
    private static final String PREFIX="bosses.queen.gimmicks.moon.";
    private final HwBossArena plugin;
    private final QueenGimmicks owner;
    private final QueenDisplays fx=new QueenDisplays();
    private final Random random=new Random();
    private final Map<String,Integer> next=new LinkedHashMap<>();
    private final List<Meteor> meteors=new ArrayList<>();
    private final List<Eye> eyes=new ArrayList<>();
    private final List<Ripple> ripples=new ArrayList<>();
    private long sequence;
    private record Meteor(String key,Tuning tuning,Location source,Location floor,int launch,int impact,Set<UUID> hit) {}
    private static final class Eye {
        final String key; final Tuning tuning; final Player target; final int lock,impact,end;
        Location floor;
        Eye(String key,Tuning tuning,Player target,Location floor,int lock,int impact,int end) {
            this.key=key;this.tuning=tuning;this.target=target;this.floor=floor;this.lock=lock;this.impact=impact;this.end=end;
        }
    }
    private static final class Ripple {
        final String key; final Tuning tuning; final Location center; final int start,end;
        final Set<UUID> hit=new HashSet<>();
        double previous;
        Ripple(String key,Tuning tuning,Location center,int start,int end) {
            this.key=key;this.tuning=tuning;this.center=center;this.start=start;this.end=end;
        }
    }
    QueenMoonAttacks(HwBossArena plugin,QueenGimmicks owner) {this.plugin=plugin;this.owner=owner;}
    private static double n(Tuning t,String key) {return t.d(PREFIX+key);}
    private static int ticks(Tuning t,String key) {return Math.max(1,(int)Math.round(n(t,key)*20));}
    private String key(String type) {return type+"/"+(++sequence);}
    void start(int now) {
        for(String type:List.of("meteor","eye","ripple","blackhole"))next.put(type,now+ticks(plugin.tuning(),type+".interval-seconds"));
    }
    void cast(String type,int now) {
        if(!owner.moon.up())return;
        Tuning t=plugin.tuning();List<Player> players=owner.firePlayers();
        if(type.equals("blackhole")) {owner.blackHoles.spawn();return;}
        if(players.isEmpty())return;
        switch(type) {
            case "meteor" -> meteor(t,players,now);
            case "eye" -> eye(t,players,now);
            case "ripple" -> ripple(t,now);
            default -> { }
        }
    }
    private void meteor(Tuning t,List<Player> players,int now) {
        Location anchor=players.get(random.nextInt(players.size())).getLocation();
        int count=(int)n(t,"meteor.count");double spread=n(t,"meteor.scatter-radius"),spacing=n(t,"meteor.min-spacing");
        List<Location> points=new ArrayList<>();
        for(int attempt=0;attempt<count*100 && points.size()<count;attempt++) {
            double a=random.nextDouble()*Math.PI*2,r=random.nextDouble()*spread;
            Location at=QueenDisplays.ground(anchor.clone().add(Math.cos(a)*r,0,Math.sin(a)*r));
            if(points.stream().allMatch(p->Math.hypot(p.getX()-at.getX(),p.getZ()-at.getZ())>=spacing))points.add(at);
        }
        // 既定の3点は抽選が偏っても円周上に等間隔で確保する。
        if(points.size()<count) {
            points.clear();double angle=random.nextDouble()*Math.PI*2;
            for(int i=0;i<count;i++) {
                double a=angle+i*Math.PI*2/count;
                points.add(QueenDisplays.ground(anchor.clone().add(Math.cos(a)*spread,0,Math.sin(a)*spread)));
            }
        }
        int launch=now+ticks(t,"meteor.warning-seconds"),impact=launch+ticks(t,"meteor.flight-seconds");
        for(Location at:points) {
            String key=key("meteor");meteors.add(new Meteor(key,t,owner.moonOrigin(),at,launch,impact,new HashSet<>()));
            fx.ring(key+"/ring","orange",at,n(t,"meteor.radius"));
        }
        owner.sound("meteor", false);
        owner.fireLog("Meteor","count="+points.size()+"|tick="+now+"|impactTick="+impact);
    }
    private void eye(Tuning t,List<Player> players,int now) {
        Player target=players.get(random.nextInt(players.size()));String key=key("eye");
        int lock=now+ticks(t,"eye.follow-seconds"),impact=lock+ticks(t,"eye.delay-seconds");
        Eye eye=new Eye(key,t,target,QueenDisplays.ground(target.getLocation()),lock,impact,impact+ticks(t,"eye.beam-seconds"));
        eyes.add(eye);fx.ring(key+"/ring","cyan",eye.floor,n(t,"eye.radius"));
        owner.sound("eye", false);
        owner.fireLog("Eye","player="+target.getName()+"|tick="+now+"|lockTick="+lock+"|impactTick="+impact);
    }
    private void ripple(Tuning t,int now) {
        String key=key("ripple");int start=now+ticks(t,"ripple.warning-seconds");
        Location center=owner.arenaFloor();ripples.add(new Ripple(key,t,center,start,start+ticks(t,"ripple.expand-seconds")));
        fx.ring(key+"/warning","white",center,n(t,"ripple.warning-radius"));
        center.getWorld().playSound(center,Sound.ENTITY_WARDEN_SONIC_BOOM,.25f,.7f);
        owner.sound("ripple", false);
        owner.fireLog("Ripple","tick="+now+"|startTick="+start);
    }
    void tick(int now,boolean automatic) {
        fx.tick(now);
        if(owner.moon.up() && automatic)for(String type:new ArrayList<>(next.keySet()))if(now>=next.get(type)) {
            cast(type,now);next.put(type,now+ticks(plugin.tuning(),type+".interval-seconds"));
        }
        for(Iterator<Meteor> it=meteors.iterator();it.hasNext();) {
            Meteor m=it.next();
            if(now<m.launch)continue;
            fx.remove(m.key+"/ring");
            double duration=m.impact-m.launch;
            Location from=m.source.clone().add(m.floor.toVector().subtract(m.source.toVector()).multiply(Math.clamp((now-m.launch-1)/duration,0,1)));
            Location to=m.source.clone().add(m.floor.toVector().subtract(m.source.toVector()).multiply(Math.clamp((now-m.launch)/duration,0,1)));
            for(Player p:owner.firePlayers())if(!m.hit.contains(p.getUniqueId())
                    && QueenCollisions.intersection(from,to,p,n(m.tuning,"meteor.radius"))!=null) {
                owner.sound("meteor", true);
                m.hit.add(p.getUniqueId());hit(p,n(m.tuning,"meteor.damage"));
            }
            if(now>=m.impact) {
                owner.sound("meteor", true);
                for(Player p:owner.firePlayers())if(!m.hit.contains(p.getUniqueId()) && Math.abs(p.getY()-m.floor.getY())<=3
                        && Math.hypot(p.getX()-m.floor.getX(),p.getZ()-m.floor.getZ())<=n(m.tuning,"meteor.radius"))hit(p,n(m.tuning,"meteor.damage"));
                QueenParticles.sphere(m.floor,Particle.SOUL_FIRE_FLAME,40,.45);
                QueenParticles.burst(m.floor,Particle.EXPLOSION,3,1.1);
                m.floor.getWorld().playSound(m.floor,Sound.BLOCK_GLASS_BREAK,1,.7f);
                owner.fireLog("MeteorImpact","tick="+now);fx.clear(m.key+"/");
                fx.timedEmbers(m.key+"/impact",m.floor,2.5,now+30);it.remove();continue;
            }
            double fraction=(now-m.launch)/(double)(m.impact-m.launch),scale=n(m.tuning,"meteor.scale");
            Location at=m.source.clone().add(m.floor.toVector().subtract(m.source.toVector()).multiply(fraction));
            fx.put(m.key+"/orb","hwq_orb_violet",at,scale,scale,scale,0);
            {
                QueenParticles.dust(at,QueenParticles.PURPLE,1,.12);
                QueenParticles.trail(at,Particle.FIREWORK,m.floor.toVector().subtract(m.source.toVector()),1,.35);
            }
        }
        for(Iterator<Eye> it=eyes.iterator();it.hasNext();) {
            Eye e=it.next();
            if(now>=e.end || (now<e.lock && !owner.fireEligible(e.target))) {fx.clear(e.key+"/");it.remove();continue;}
            if(now<=e.lock && owner.fireEligible(e.target))e.floor=QueenDisplays.ground(e.target.getLocation());
            if(now<e.impact) {
                fx.ring(e.key+"/ring","cyan",e.floor,n(e.tuning,"eye.radius"));
                QueenParticles.eyeSpiral(e.floor,n(e.tuning,"eye.radius"),now);
                if(now==e.lock)QueenParticles.eyeInward(e.floor,n(e.tuning,"eye.radius"));
                continue;
            }
            if(now==e.impact) {
                owner.sound("eye", true);
                area(e.floor,n(e.tuning,"eye.radius"),n(e.tuning,"eye.damage"));fx.remove(e.key+"/ring");
                QueenParticles.flash(e.floor);
                QueenParticles.sphere(e.floor,Particle.ELECTRIC_SPARK,24,.45);
                double height=Math.max(1,owner.moonOrigin().getY()-e.floor.getY());
                for(int i=0;i<12;i++)QueenParticles.burst(e.floor.clone().add(0,height*i/11,0),Particle.END_ROD,1,.08);
                e.floor.getWorld().playSound(e.floor,Sound.ENTITY_LIGHTNING_BOLT_IMPACT,1,1.4f);
                owner.fireLog("EyeImpact","tick="+now);
            }
            Location top=e.floor.clone();top.setY(owner.moonOrigin().getY());
            fx.beam(e.key+"/beam",top,e.floor,n(e.tuning,"eye.beam-thickness"));
        }
        for(Iterator<Ripple> it=ripples.iterator();it.hasNext();) {
            Ripple r=it.next();
            if(now<r.start) {
                if((r.start-now)%10==0)QueenParticles.ring(r.center,n(r.tuning,"ripple.warning-radius"),.3,Particle.END_ROD,null,4,now*.1);
                continue;
            }
            fx.remove(r.key+"/warning");
            if(now==r.start) {
                owner.sound("ripple", true);
                QueenParticles.shockwave(r.center,Particle.END_ROD,72,.7,.18);
                QueenParticles.shockwave(r.center,Particle.CLOUD,24,.35,.18);
            }
            double radius=n(r.tuning,"ripple.radius")*Math.min(1,(now-r.start)/(double)(r.end-r.start));
            fx.ring(r.key+"/wave","white",r.center,Math.max(.001,radius));
            if(now>r.start && (now-r.start)%5==0) {
                QueenParticles.shockwave(r.center,Particle.END_ROD,24,.12,.18,radius);
                QueenParticles.shockwave(r.center,Particle.CLOUD,12,.08,.18,radius);
            }
            double half=n(r.tuning,"ripple.band")/2;
            for(Player p:owner.firePlayers()) {
                double distance=Math.hypot(p.getX()-r.center.getX(),p.getZ()-r.center.getZ());
                if(p.isOnGround() && !r.hit.contains(p.getUniqueId()) && distance>=r.previous-half && distance<=radius+half) {
                    owner.sound("ripple", true);
                    r.hit.add(p.getUniqueId());owner.damageWithBonus(p,n(r.tuning,"ripple.damage"),"moon.ripple.true-bonus",3);owner.fireVariable("hw_nohit",0);
                    owner.fireLog("RippleHit","player="+p.getName()+"|tick="+now);
                }
            }
            r.previous=radius;
            if(now>=r.end) {fx.clear(r.key+"/");it.remove();}
        }
    }
    private void hit(Player p,double damage) {owner.erosionDamage(p,damage,"meteor");owner.fireVariable("hw_nohit",0);}
    private void area(Location at,double radius,double damage) {
        for(Player p:owner.firePlayers())if(Math.abs(p.getY()-at.getY())<=3 && Math.hypot(p.getX()-at.getX(),p.getZ()-at.getZ())<=radius) {owner.erosionDamage(p,damage,"eye");owner.fireVariable("hw_nohit",0);}
    }
    void shiftTimers(int elapsed) {next.replaceAll((key,at)->at+elapsed);}
    void clearAttacks() {fx.cleanup();meteors.clear();eyes.clear();ripples.clear();}
    void cleanup() {clearAttacks();next.clear();}
}
