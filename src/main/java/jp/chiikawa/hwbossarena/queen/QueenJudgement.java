package jp.chiikawa.hwbossarena.queen;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;

/** 開始時刻を基準にした月の審判。通常技用のMMロックは取得しない。 */
final class QueenJudgement {
    private final QueenGimmicks owner;
    private final QueenDisplays fx = new QueenDisplays();
    private final List<Location> circles = new ArrayList<>(), impacts = new ArrayList<>();
    private int nextAt, round, roundAt, impactAt, endAt;
    private boolean active, struck;
    QueenJudgement(QueenGimmicks owner) { this.owner=owner; }
    private double n(String key,double fallback) { return owner.counterNumber("judgement."+key,fallback); }
    private int ticks(String key,int fallback) { return Math.max(1,(int)n(key,fallback)); }
    private int cycle() { return Math.max(1,(int)Math.round(n("cycle-seconds",120)*20)); }
    boolean active() { return active; }
    void start(int now) { cleanup();nextAt=now+cycle(); }
    void begin(int now) {
        if(active || owner.moonfallActive())return;
        active=true;round=0;
        owner.log("Judgement","start");
        place(now);
    }
    void tick(int now,boolean auto) {
        if(owner.moonfallActive()) {
            if(active)cancel();
            if(nextAt!=0 && now>=nextAt)nextAt=QueenGimmickRules.nextPeriod(nextAt,cycle(),now);
            return;
        }
        if(auto && nextAt!=0 && now>=nextAt) {
            nextAt=QueenGimmickRules.nextPeriod(nextAt,cycle(),now);
            begin(now);
        }
        if(!active)return;
        if(now>=endAt) {
            fx.cleanup();circles.clear();impacts.clear();
            if(round>=ticks("rounds",6)) {cancel();owner.log("JudgementResult","end");return;}
            place(now);
        }
        if(!struck && now>=impactAt) {
            struck=true;
            double radius=n("radius",3),ratio=n("damage-ratio",.6);
            for(Player p:owner.players()) {
                boolean safe=circles.stream().anyMatch(c->horizontal(p.getLocation(),c)<=radius*radius);
                Location floor=QueenDisplays.ground(p.getLocation());
                p.playSound(p.getLocation(),"entity.warden.sonic_boom",1,.6f);
                if(safe)QueenParticles.whiteImpact(floor.clone().add(0,.2,0));
                else {
                    impacts.add(floor);
                    QueenParticles.shockwave(floor,QueenParticles.CRIMSON,48,.3,.18);
                    double damage=owner.erosion.originalMax(p)*ratio;
                    owner.judgementDamage(p,damage);
                    owner.log("JudgementHit","player="+p.getName()+"|damage="+damage+"|round="+round);
                }
            }
        }
        if(struck) {
            if(now%2==0)for(Location at:impacts)
                QueenParticles.shockwave(at,QueenParticles.CRIMSON,40,.3+(now-impactAt)*.18,.18);
            return;
        }
        if((now-roundAt)%20==0)for(Player p:owner.players())
            p.playSound(p.getLocation(),"block.bell.use",1,(float)(1.3+.2*((now-roundAt)/20)));
        for(int i=0;i<circles.size();i++) {
            Location c=circles.get(i);
            boolean last=impactAt-now<=20;
            org.bukkit.Color glow=last?org.bukkit.Color.fromRGB(255,200,40):org.bukkit.Color.fromRGB(255,255,230);
            // 11-07 安全地帯を目立たせる: 輪と光の柱を発光（Java は壁越しの縁取り）、床の中を光の粒で塗る
            var ring=fx.ring("judge/ring/"+i,last?"gold":"white",c,n("radius",3));
            if(ring!=null){ring.setGlowing(true);ring.setGlowColorOverride(glow);}
            var beam=fx.beam("judge/beam/"+i,c.clone().add(0,.15,0),c.clone().add(0,.15+n("beam-height",12),0),n("beam-thickness",.35));
            if(beam!=null){beam.setGlowing(true);beam.setGlowColorOverride(glow);}
            if(now%2==0)QueenParticles.inwardRing(c,n("radius",3),8,.18,now*.07);
            if(now%2==0){double r=n("radius",3);var floor=QueenDisplays.ground(c).add(0,.15,0);
                for(int k=0;k<14;k++){double a=Math.random()*Math.PI*2,d=Math.sqrt(Math.random())*r*.95;
                    QueenParticles.dust(floor.clone().add(Math.cos(a)*d,0,Math.sin(a)*d),glow,1,0);}}
        }
    }
    private void place(int now) {
        round++;roundAt=now;impactAt=now+ticks("warning-ticks",80);endAt=impactAt+ticks("after-ticks",20);struck=false;
        int count=ticks("count",6),attempts=ticks("placement-attempts",240);
        double max=Math.max(0,Math.min(n("max-radius",54),62-n("wall-margin",8)));
        var random=java.util.concurrent.ThreadLocalRandom.current();
        for(int i=0;i<count;i++) {
            Location candidate=null;
            for(int attempt=0;attempt<attempts;attempt++) {
                double a=random.nextDouble()*Math.PI*2,r=Math.sqrt(random.nextDouble())*max;
                candidate=QueenDisplays.ground(owner.center().add(Math.cos(a)*r,2,Math.sin(a)*r));
                double relaxed=Math.max(0,(attempt-attempts/2)/(double)Math.max(1,attempts-attempts/2-1));
                double spacing=n("min-spacing",12)*(1-.8*relaxed);
                Location chosen=candidate;
                if(circles.stream().allMatch(c->horizontal(c,chosen)>=spacing*spacing))break;
            }
            circles.add(candidate);
        }
        for(Player p:owner.players())p.sendTitle("§f光の陣へ！","",0,35,5);
        owner.log("JudgementRound","round="+round+"|count="+circles.size());
    }
    private static double horizontal(Location a,Location b) {
        double x=a.getX()-b.getX(),z=a.getZ()-b.getZ();return x*x+z*z;
    }
    void cancel() {active=false;fx.cleanup();circles.clear();impacts.clear();}
    void cleanup() {cancel();nextAt=round=roundAt=impactAt=endAt=0;}
}
