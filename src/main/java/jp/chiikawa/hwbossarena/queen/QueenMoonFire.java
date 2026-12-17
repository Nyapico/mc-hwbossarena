package jp.chiikawa.hwbossarena.queen;

import java.util.*;
import jp.chiikawa.hwbossarena.HwBossArena;
import jp.chiikawa.hwbossarena.Tuning;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;

/** 通常魔弾と氷槍。月・戦闘と同じ所有権で予約から着弾表示まで回収する。 */
final class QueenMoonFire {
    private final HwBossArena plugin;
    private final QueenGimmicks owner;
    private final QueenDisplays fx = new QueenDisplays();
    final QueenLanceHealth stuck;
    private final Random random = new Random();
    private final List<MagicOrb> orbs = new ArrayList<>();
    private final List<Lance> lances = new ArrayList<>();
    /** 11-07 氷槍が刺さった所から地を這う氷。当たると月の蝕み＋鈍化。 */
    private static final class Crawler {
        final Tuning tuning; final Location pos; final Vector dir; double traveled;
        /** 同じ氷槍から出た 8 本で共有。1本の氷槍につき 1 人 1 回だけ当たる。 */
        final Set<UUID> hit;
        Crawler(Tuning tuning, Location pos, Vector dir, Set<UUID> hit) { this.tuning = tuning; this.pos = pos; this.dir = dir; this.hit = hit; }
    }
    private final List<Crawler> crawlers = new ArrayList<>();
    private int orbReady, lanceReady;
    private long sequence;
    private static final String PREFIX = "bosses.queen.gimmicks.moon.";

    private enum OrbColor {
        WHITE("hwq_orb",Color.WHITE,Particle.END_ROD),
        RED("hwq_orb_red",Color.RED,Particle.FLAME),
        CYAN("hwq_orb_cyan",Color.AQUA,Particle.SNOWFLAKE),
        YELLOW("hwq_orb_gold",Color.YELLOW,Particle.WAX_ON),
        PURPLE("hwq_orb_violet",Color.PURPLE,Particle.PORTAL);
        final String model; final Color glow; final Particle trail;
        OrbColor(String model,Color glow,Particle trail) {this.model=model;this.glow=glow;this.trail=trail;}
        String id() {return name().toLowerCase(Locale.ROOT);}
        double number(Tuning t,String key) {return n(t,"orb.colors."+id()+"."+key);}
    }
    private OrbColor chooseColor(Tuning t) {
        double total=0;
        for(OrbColor color:OrbColor.values())total+=color.number(t,"weights");
        // All weights zero disables special colors without a failed cast.
        if(total<=0)return OrbColor.WHITE;
        double roll=random.nextDouble()*total;
        for(OrbColor color:OrbColor.values())if((roll-=color.number(t,"weights"))<0)return color;
        return OrbColor.WHITE;
    }
    private static final class MagicOrb {
        final String key;
        final OrbColor color;
        final Tuning tuning;
        final Location origin;
        final int born, release;
        final double angle, sign, radius;
        final ItemDisplay display;
        Player target;
        Vector direction;
        int expires;
        MagicOrb(String key, OrbColor color, Tuning tuning, Location origin, int born, int release,
                 double angle, double sign, double radius, ItemDisplay display) {
            this.key=key;this.color=color;this.tuning=tuning;this.origin=origin;this.born=born;this.release=release;
            this.angle=angle;this.sign=sign;this.radius=radius;this.display=display;
        }
    }
    private static final class Lance {
        final String key;
        final Set<UUID> hit=new HashSet<>();
        final Tuning tuning;
        final Location source;
        Location floor;
        Vector direction;
        final ItemDisplay display;
        final int born, launch;
        int end;
        boolean flying;
        Lance(String key,Tuning tuning,Location source,Location floor,Vector direction,
              ItemDisplay display,int born,int launch) {
            this.key=key;this.tuning=tuning;this.source=source;this.floor=floor;
            this.direction=direction;this.display=display;this.born=born;this.launch=launch;
        }
    }
    QueenMoonFire(HwBossArena plugin,QueenGimmicks owner) {this.plugin=plugin;this.owner=owner;this.stuck=new QueenLanceHealth(plugin,owner);}
    private static double n(Tuning t,String key) {return t.d(PREFIX+key);}
    /** 11-07 人数ごとの表（1人目から。表より多い人数は最後の値）。 */
    private static int byPlayers(Tuning t,String key,int players) {
        java.util.List<Double> table=t.dl(PREFIX+key);
        if(table==null||table.isEmpty())return 1;
        return Math.max(1,(int)Math.round(table.get(Math.max(0,Math.min(table.size()-1,players-1)))));
    }
    private static int ticks(Tuning t,String key) {return Math.max(1,(int)Math.round(n(t,key)*20));}
    private static String position(Location p) {return p.getX()+","+p.getY()+","+p.getZ();}
    private void log(String name,String fields) {owner.fireLog(name,fields);}
    private String key(String type) {return type+"/"+(++sequence);}
    private Location orbit(Location origin,double radius,double angle) {
        return origin.clone().add(Math.cos(angle)*radius,0,Math.sin(angle)*radius);
    }
    boolean orb() {
        int now=Bukkit.getCurrentTick();Tuning t=plugin.tuning();
        if(!owner.moon.up() || now<orbReady || owner.firePlayers().isEmpty()) return false;
        int players=owner.firePlayers().size();
        int count=byPlayers(t,"orb.count-by-players",players),cap=byPlayers(t,"orb.max-alive-by-players",players);
        // 11-12 熟練補正：1 回の数を増やし、同時に出せる上限も同じ比率で広げる
        int extra=owner.veteranSummons();
        if(extra>0){cap+=extra*Math.max(1,(int)Math.ceil(cap/(double)count));count+=extra;}
        else if(extra<0)count=Math.max(1,count+extra);
        if(orbs.size()+count>cap) {log("OrbCap","alive="+orbs.size()+"|cap="+cap);return false;}
        orbReady=now+ticks(t,"orb.cooldown-seconds");owner.fireVariable("hw_cd_Orb",1);
        double start=random.nextDouble()*Math.PI*2,sign=random.nextBoolean()?1:-1;
        Location origin=owner.moonOrigin();
        int min=ticks(t,"orb.release-min-seconds"),max=ticks(t,"orb.release-max-seconds");
        owner.sound("orb", false);
        log("Orb","count="+count+"|players="+players+"|cap="+cap+"|alive="+(orbs.size()+count)+"|direction="+sign+"|tick="+now);
        for(int i=0;i<count;i++) {
            String key=key("orb");double angle=start+i*Math.PI*2/count;
            double radius=n(t,"orb.orbit-radius-min")+random.nextDouble()*(n(t,"orb.orbit-radius-max")-n(t,"orb.orbit-radius-min"));
            Location at=orbit(origin,radius,angle);
            OrbColor color=chooseColor(t);
            ItemDisplay display=fx.put(key,color.model,at,0,0,0,0);
            display.addScoreboardTag("hwq_orb");display.setGlowing(true);display.setGlowColorOverride(color.glow);
            display.addScoreboardTag("hwq_orb_"+color.id());
            int release=now+min+random.nextInt(max-min+1);
            orbs.add(new MagicOrb(key,color,t,origin.clone(),now,release,angle,sign,radius,display));
            log("OrbSpawn","orb="+key+"|color="+color.id()+"|entity="+display.getUniqueId()+"|source="+position(at)+"|radius="+radius+"|releaseTick="+release+"|tick="+now);
        }
        return true;
    }
    boolean lance() {
        int now=Bukkit.getCurrentTick();Tuning t=plugin.tuning();List<Player> players=owner.firePlayers();
        if(!owner.moon.up() || now<lanceReady || players.isEmpty())return false;
        lanceReady=now+ticks(t,"lance.cooldown-seconds");owner.fireVariable("hw_cd_Lance",1);
        int count=Math.max(1,byPlayers(t,"lance.count-by-players",players.size())+owner.veteranSummons());double angle=random.nextDouble()*Math.PI*2;
        Location origin=owner.moonOrigin();
        owner.sound("lance", false);
        log("Lance","count="+count+"|players="+players.size()+"|tick="+now);
        for(int i=0;i<count;i++) {
            Player target=players.stream().min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(origin))).orElseThrow();Location floor=QueenDisplays.ground(target.getLocation());
            Location source=orbit(origin,n(t,"lance.spawn-radius"),angle+i*Math.PI*2/count);
            Vector direction=floor.toVector().subtract(source.toVector()).normalize();
            String key=key("lance");ItemDisplay display=fx.put(key,"hwq_lance",source,0,0,0,0);
            display.addScoreboardTag("hwq_lance");
            int launch=now+ticks(t,"lance.appear-seconds")+i*(int)n(t,"lance.launch-gap-ticks");
            Lance lance=new Lance(key,t,source,floor,direction,display,now,launch);
            lances.add(lance);pose(lance,source,0);
            log("LanceSpawn","lance="+key+"|entity="+display.getUniqueId()+"|player="+target.getName()+"|source="+position(source)
                    +"|floor="+position(floor)+"|launchTick="+launch+"|tick="+now);
        }
        return true;
    }
    void shiftTimers(int elapsed) {if(orbReady!=0)orbReady+=elapsed;if(lanceReady!=0)lanceReady+=elapsed;}
    void tick(int now) {
        owner.fireVariable("hw_cd_Orb",now<orbReady?1:0);
        owner.fireVariable("hw_cd_Lance",now<lanceReady?1:0);
        tickOrbs(now);tickLances(now);tickCrawlers(now);
    }
    private void tickOrbs(int now) {
        for(Iterator<MagicOrb> it=orbs.iterator();it.hasNext();) {
            MagicOrb orb=it.next();Tuning t=orb.tuning;
            if(orb.target==null) {
                double angle=orb.angle+orb.sign*(now-orb.born)*Math.PI*2/ticks(t,"orb.orbit-seconds");
                double scale=n(t,"orb.scale")*Math.min(1,(now-orb.born)/(double)ticks(t,"orb.appear-seconds"));
                Location at=orbit(orb.origin,orb.radius,angle);
                Location blocked=QueenParticles.blocking(orb.display.getLocation(),at);
                if(blocked!=null) {blockOrb(orb,blocked,now);it.remove();continue;}
                fx.put(orb.key,orb.color.model,at,scale,scale,scale,0);
                int age=now-orb.born, appear=ticks(t,"orb.appear-seconds");
                if(age<appear) {
                    double sigil=1.2*(1-age/(double)appear);
                    fx.put(orb.key+"/sigil","hwq_sigil_white",at,sigil,1,sigil,age*.14);
                    if(age%5==0) {
                        QueenParticles.gather(at,Particle.END_ROD,age,appear,1);
                        QueenParticles.ring(at,sigil/2,0,Particle.DUST,Color.WHITE,3,age*.14);
                    }
                } else fx.remove(orb.key+"/sigil");
                if(now>=orb.release) {
                    orb.target=owner.firePlayers().stream().min(Comparator.comparingDouble(p->p.getLocation().distanceSquared(at))).orElse(null);
                    if(orb.target==null) {fx.remove(orb.key);it.remove();continue;}
                    orb.direction=orb.target.getLocation().add(0,1,0).toVector().subtract(at.toVector()).normalize();
                    orb.expires=now+ticks(t,"orb.lifetime-seconds");
                    log("OrbFire","orb="+orb.key+"|player="+orb.target.getName()+"|source="+position(at)
                            +"|bornTick="+orb.born+"|tick="+now);
                }
            } else {
                if(!owner.fireEligible(orb.target) || now>=orb.expires) {fx.remove(orb.key);it.remove();continue;}
                Location at=orb.display.getLocation(),target=orb.target.getLocation().add(0,1,0);
                Vector desired=target.toVector().subtract(at.toVector());
                if(desired.lengthSquared()>1e-10) {
                    double turn=n(t,"orb.turn-rate");
                    orb.direction.multiply(1-turn).add(desired.normalize().multiply(turn));
                    if(orb.direction.lengthSquared()<1e-10)orb.direction=target.toVector().subtract(at.toVector());
                    orb.direction.normalize();
                }
                Vector step=orb.direction.clone().multiply(n(t,"orb.speed")/20);
                Location to=at.clone().add(step), blocked=QueenParticles.blocking(at,to);
                QueenCollisions.Hit hit=QueenCollisions.first(at,blocked==null?to:blocked,owner.firePlayers(),n(t,"orb.hit-radius"));
                if(hit!=null) {
                    impact(orb,hit.at(),hit.player(),now);
                    fx.clear(orb.key+"/");fx.remove(orb.key);it.remove();continue;
                }
                if(blocked!=null) {blockOrb(orb,blocked,now);it.remove();continue;}
                at.add(step);double scale=n(t,"orb.scale");fx.put(orb.key,orb.color.model,at,scale,scale,scale,0);
            }
            Vector movement;
            if(orb.target!=null)movement=orb.direction;
            else {
                Vector radial=orb.display.getLocation().toVector().subtract(orb.origin.toVector());
                movement=new Vector(-radial.getZ()*orb.sign,0,radial.getX()*orb.sign);
            }
            QueenParticles.trail(orb.display.getLocation(),orb.color.trail,movement,1,orb.color.number(t,"trail-speed"));
            QueenParticles.dust(orb.display.getLocation(),orb.color.glow,1,.1);
        }
    }
    private void impact(MagicOrb orb,Location at,Player direct,int now) {
        owner.sound("orb", true);
        OrbColor color=orb.color;Tuning t=orb.tuning;
        // All colors share the white orb's base damage; the existing damage event applies moon curse.
        double damage=n(t,"orb.damage");
        if(color==OrbColor.RED || color==OrbColor.YELLOW) {
            double radius=color.number(t,"radius");
            for(Player p:owner.firePlayers()) {
                if(p!=direct && p.getLocation().distanceSquared(at)>radius*radius)continue;
                owner.erosionDamage(p,damage,"orb-"+color.id());owner.fireVariable("hw_nohit",0);
                log("OrbHit","orb="+orb.key+"|color="+color.id()+"|player="+p.getName()+"|damage="+damage+"|tick="+now);
            }
            if(color==OrbColor.RED) {
                QueenParticles.burst(at,Particle.EXPLOSION,3,.6);
                QueenParticles.dust(at,color.glow,12,radius/2);
                at.getWorld().playSound(at,Sound.ENTITY_GENERIC_EXPLODE,1,1.2f);
            } else {
                // Concentric yellow rings make the full configured impact radius visible.
                for(int i=1;i<=4;i++)QueenParticles.ring(at,radius*i/4,0,Particle.DUST,color.glow,16,0);
                QueenParticles.shockwave(at,Particle.WAX_ON,32,.35,0);
            }
        } else if(direct!=null) {
            owner.erosionDamage(direct,damage,"orb-"+color.id());owner.fireVariable("hw_nohit",0);
            if(color==OrbColor.CYAN || color==OrbColor.PURPLE) {
                PotionEffectType type=color==OrbColor.CYAN?PotionEffectType.SLOWNESS:PotionEffectType.DARKNESS;
                direct.addPotionEffect(new PotionEffect(type,
                        Math.max(1,(int)Math.round(color.number(t,"effect-seconds")*20)),
                        (int)color.number(t,"effect-amplifier")));
                QueenParticles.dust(at,color.glow,8,.5);
                QueenParticles.burst(at,color.trail,12,.5);
            } else QueenParticles.whiteImpact(at);
            log("OrbHit","orb="+orb.key+"|color="+color.id()+"|player="+direct.getName()+"|damage="+damage+"|tick="+now);
        } else QueenParticles.whiteImpact(at);
    }
    private void blockOrb(MagicOrb orb,Location at,int now) {
        impact(orb,at,null,now);fx.clear(orb.key+"/");fx.remove(orb.key);
        log("OrbBlock","orb="+orb.key+"|color="+orb.color.id()+"|at="+position(at)+"|tick="+now);
    }
    private void tickLances(int now) {
        for(Iterator<Lance> it=lances.iterator();it.hasNext();) {
            Lance lance=it.next();Tuning t=lance.tuning;double scale=n(t,"lance.scale");
            if(lance.end!=0) {
                it.remove();continue;
            }
            if(now<lance.launch) {
                owner.firePlayers().stream().min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(lance.source)))
                        .ifPresent(p -> { lance.floor=QueenDisplays.ground(p.getLocation());
                            lance.direction=lance.floor.toVector().subtract(lance.source.toVector()).normalize(); });
                pose(lance,lance.source,scale*Math.min(1,(now-lance.born)/(double)ticks(t,"lance.appear-seconds")));
                fx.put(lance.key+"/sigil","hwq_sigil_cyan",lance.source,2,1,2,(now-lance.born)*.12);
                if((now-lance.born)%6==0) {
                    QueenParticles.gather(lance.source,Particle.END_ROD,now-lance.born,lance.launch-lance.born,1);
                    QueenParticles.ring(lance.source,.8,0,Particle.DUST,Color.AQUA,3,(now-lance.born)*.12);
                }
                continue;
            }
            if(!lance.flying) {
                List<Player> candidates=owner.firePlayers();
                if(candidates.isEmpty()) {fx.remove(lance.key);fx.remove(lance.key+"/sigil");it.remove();continue;}
                Player target=candidates.get(random.nextInt(candidates.size()));
                lance.floor=QueenDisplays.ground(target.getLocation());
                lance.direction=lance.floor.toVector().subtract(lance.source.toVector()).normalize();
                lance.flying=true;fx.remove(lance.key+"/sigil");
                log("LanceFire","lance="+lance.key+"|floor="+position(lance.floor)+"|tick="+now);
            }
            QueenParticles.trail(lance.display.getLocation(),Particle.END_ROD,lance.direction,2,.3);
            QueenParticles.dust(lance.display.getLocation(),Color.AQUA,1,.12);
            Location at=lance.display.getLocation();double step=n(t,"lance.speed-per-tick");
            Location to=at.distance(lance.floor)<=step?lance.floor:at.clone().add(lance.direction.clone().multiply(step));
            for(Player p:owner.firePlayers())if(!lance.hit.contains(p.getUniqueId())
                    && QueenCollisions.intersection(at,to,p,n(t,"lance.hit-radius"))!=null) {
                lanceHit(lance,p,now);
            }
            if(at.distance(lance.floor)<=step) {
                // モデルはY軸全長1.6。飛行軸に沿い、先端だけを指定量埋める。
                Location stuck=lance.floor.clone().subtract(lance.direction.clone().multiply(n(t,"lance.model-length")*scale/2-n(t,"lance.stuck-depth")));
                pose(lance,stuck,scale);lance.end=now+ticks(t,"lance.stuck-seconds");
                this.stuck.add(lance.key,t,lance.floor,lance.display,lance.end);
                fx.release(lance.key);
                for(Player p:owner.firePlayers())if(!lance.hit.contains(p.getUniqueId())
                        && p.getLocation().distanceSquared(lance.floor)<=Math.pow(n(t,"lance.hit-radius"),2)) lanceHit(lance,p,now);
                QueenParticles.sphere(lance.floor,Particle.END_ROD,24,.45);
                QueenParticles.dust(lance.floor,Color.AQUA,6,.65);
                at.getWorld().playSound(lance.floor,Sound.BLOCK_GLASS_BREAK,1,.6f);
                owner.sound("lance", true);
                log("LanceImpact","lance="+lance.key+"|floor="+position(lance.floor)+"|display="+position(stuck)+"|tick="+now);
                spawnCrawlers(t,lance.floor,lance.direction,now);
            } else pose(lance,at.add(lance.direction.clone().multiply(step)),scale);
        }
    }
    private void spawnCrawlers(Tuning t,Location floor,Vector flight,int now) {
        if(!Boolean.TRUE.equals(t.get(PREFIX+"lance.crawler.enabled")))return;
        int count=Math.max(1,(int)n(t,"lance.crawler.count"));
        double base=Math.atan2(flight.getZ(),flight.getX());Set<UUID> shared=new HashSet<>();
        for(int i=0;i<count;i++) {
            double a=base+i*Math.PI*2/count;
            crawlers.add(new Crawler(t,floor.clone(),new Vector(Math.cos(a),0,Math.sin(a)),shared));
        }
        log("LanceCrawl","count="+count+"|at="+position(floor)+"|tick="+now);
    }
    private void tickCrawlers(int now) {
        for(Iterator<Crawler> it=crawlers.iterator();it.hasNext();) {
            Crawler c=it.next();Tuning t=c.tuning;
            double step=n(t,"lance.crawler.speed")/20.0, radius=n(t,"lance.crawler.hit-radius");
            c.pos.add(c.dir.clone().multiply(step));c.traveled+=step;
            Location ground=QueenDisplays.ground(c.pos.clone().add(0,1,0));c.pos.setY(ground.getY());
            Location fx=c.pos.clone().add(0,.15,0);
            QueenParticles.emit(fx,Particle.SNOWFLAKE,2,.15,.02,.15,.01,null);
            QueenParticles.dust(fx,Color.AQUA,1,.1);
            for(Player p:owner.firePlayers()) {
                if(c.hit.contains(p.getUniqueId()))continue;
                Location l=p.getLocation();
                if(Math.abs(l.getY()-c.pos.getY())>1.2 || Math.hypot(l.getX()-c.pos.getX(),l.getZ()-c.pos.getZ())>radius)continue;
                c.hit.add(p.getUniqueId());
                owner.erosion.add(p,(int)owner.n("erosion.sources.lance-crawler",0));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,ticks(t,"lance.crawler.slow-seconds"),(int)n(t,"lance.crawler.slow-amplifier")));
                p.getWorld().playSound(l,Sound.BLOCK_POWDER_SNOW_STEP,1,.7f);
                owner.fireVariable("hw_nohit",0);
                log("LanceCrawlHit","player="+p.getName()+"|tick="+now);
            }
            if(c.traveled>=n(t,"lance.crawler.range"))it.remove();
        }
    }
    private void lanceHit(Lance lance,Player p,int now) {
        owner.sound("lance", true);
        Tuning t=lance.tuning;lance.hit.add(p.getUniqueId());
        owner.erosionDamage(p,n(t,"lance.damage"),"lance");owner.fireVariable("hw_nohit",0);
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,ticks(t,"lance.impact-slow-seconds"),(int)n(t,"lance.slow-amplifier")));
        log("LanceHit","lance="+lance.key+"|player="+p.getName()+"|damage="+n(t,"lance.damage")+"|tick="+now);
    }
    private void pose(Lance lance,Location at,double scale) {
        ItemDisplay display=fx.put(lance.key,"hwq_lance",at,scale,scale,scale,0);
        Vector d=lance.direction;double x=d.getZ(),z=-d.getX(),w=1+d.getY();
        double norm=Math.sqrt(x*x+z*z+w*w);
        if(norm<1e-8)QueenDisplays.pose(display,scale,scale,scale,1,0,0,0);
        else QueenDisplays.pose(display,scale,scale,scale,x/norm,0,z/norm,w/norm);
    }
    void clearProjectiles() {fx.cleanup();orbs.clear();lances.clear();crawlers.clear();}
    void cleanup() {clearProjectiles();orbReady=lanceReady=0;}
    void shutdown() {cleanup();stuck.cleanup();}
}
