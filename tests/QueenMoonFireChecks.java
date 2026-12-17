package jp.chiikawa.hwbossarena.queen;

import static jp.chiikawa.hwbossarena.queen.QueenGimmickChecks.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import jp.chiikawa.hwbossarena.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

/** 実際のtickループで周回・選定・飛行・三連射・破壊時回収を検査する。 */
final class QueenMoonFireChecks {
    private static int checks;
    private static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError("moonfire: "+why);}
    private static void near(double a,double b,String why){check(Math.abs(a-b)<1e-5,why+" ("+a+" / "+b+")");}
    private static Object value(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    private static void change(Object o,String name,Object v)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);f.set(o,v);}
    private static List<?> list(String name)throws Exception{return (List<?>)value(run.moonFire,name);}
    private static ItemDisplay display(Object o)throws Exception{return (ItemDisplay)value(o,"display");}
    private static Location origin(){var c=plugin.boss("queen").center();return new Location(world,c.get(0),c.get(1)+18,c.get(2));}
    private static void fresh(Mob boss,Person a,Person b)throws Exception{
        reset(boss);set("moonMagicAt",Integer.MAX_VALUE);set("moonDeadline",Integer.MAX_VALUE);
        a.mode=b.mode=GameMode.SURVIVAL;a.online=b.online=true;a.dead=b.dead=false;
        a.at=origin().add(150,-18,0);b.at=origin().add(-150,-18,0);
        a.hits.clear();b.hits.clear();a.potions.clear();b.potions.clear();a.damageTransform=b.damageTransform=null;
    }
    @SuppressWarnings("unchecked")
    static void run(HwBossArena owner,Mob boss,Person a,Person b)throws Exception {
        Field tf=HwBossArena.class.getDeclaredField("tuning");tf.setAccessible(true);
        AtomicReference<Tuning> ref=(AtomicReference<Tuning>)tf.get(owner);Tuning saved=ref.get();
        String defaults=Files.readString(Path.of("src/main/resources/config.yml"));
        try {
            fresh(boss,a,b);int born=now();run.command("orb",boss);
            List<?> orbs=list("orbs");check(orbs.size()==3,"three simultaneous orbs");
            List<Location> starts=new ArrayList<>();
            for(Object orb:orbs) {
                ItemDisplay d=display(orb);starts.add(d.getLocation());
                double radius=(double)value(orb,"radius");
                check(radius>=6&&radius<=20,"independent orbit radius six to twenty");
                near(d.getLocation().distance(origin()),radius,"sampled orbit radius at moon height");
                near(d.getLocation().getY(),83,"moon height");
                near(d.getTransformation().getScale().x,0,"orb initially scale zero");
                check(d.getScoreboardTags().containsAll(Set.of("hwq_fx","hwq_orb")),"owned orb tags");
                int release=(int)value(orb,"release")-born;
                check(release>=100&&release<=240,"individual release in five to twelve seconds");
            }
            for(int i=0;i<3;i++) {
                Vector v=starts.get(i).toVector().subtract(origin().toVector());
                Vector w=starts.get((i+1)%3).toVector().subtract(origin().toVector());
                near(v.dot(w)/v.length()/w.length(),-.5,"120 degree spacing at unequal radii");
            }
            check(orbs.stream().map(o->{try{return value(o,"radius");}catch(Exception e){throw new RuntimeException(e);}}).distinct().count()>1,"radii sampled per orb");
            rawAdvance(15);near(display(orbs.getFirst()).getTransformation().getScale().x,.1,"half scale at fifteen ticks");
            rawAdvance(15);near(display(orbs.getFirst()).getTransformation().getScale().x,.2,"full scale at thirty ticks");
            // 1/4周で90度、生成位置からの弦は6√2。最短離脱より前。
            near(display(orbs.getFirst()).getLocation().distance(starts.getFirst()),(double)value(orbs.getFirst(),"radius")*Math.sqrt(2),"one orbit takes six seconds");
            rawAdvance(129);run.command("orb",boss);check(orbs.size()==3,"cooldown through tick 159");
            rawAdvance(1);run.command("orb",boss);check(orbs.size()==6,"eight second cooldown");

            fresh(boss,a,b);
            for(int i=0;i<5;i++){change(run.moonFire,"orbReady",now());run.command("orb",boss);}
            check(list("orbs").size()==12&&live("hwq_orb")+live("hwq_orb_red")+live("hwq_orb_cyan")+live("hwq_orb_gold")+live("hwq_orb_violet")==12,"whole burst rejected above twelve live orbs");
            fresh(boss,a,b);run.command("orb",boss);Object nearestOrb=list("orbs").getFirst();
            int nearestTick=(int)value(nearestOrb,"release");rawAdvance(nearestTick-now()-1);
            double nearestAngle=(double)value(nearestOrb,"angle")+(double)value(nearestOrb,"sign")*(nearestTick-(int)value(nearestOrb,"born"))*Math.PI*2/120;
            Location nearestAt=origin().add(Math.cos(nearestAngle)*(double)value(nearestOrb,"radius"),0,Math.sin(nearestAngle)*(double)value(nearestOrb,"radius"));
            a.at=nearestAt.clone().add(15,0,0);b.at=nearestAt.clone().add(3,0,0);rawAdvance(1);
            check(value(nearestOrb,"target")==b.p,"closer of two survival players chosen at release");
            // 二方向が実際に選ばれることを固定seedで検査。
            Set<Double> directions=new HashSet<>();
            for(int i=0;i<16;i++) {
                fresh(boss,a,b);((Random)value(run.moonFire,"random")).setSeed(i*9187L);
                run.command("orb",boss);directions.add((double)value(list("orbs").getFirst(),"sign"));
            }
            check(directions.equals(Set.of(-1d,1d)),"both orbit directions available per cast");

            fresh(boss,a,b);run.curse(a.p,false);run.command("orb",boss);Object orb=list("orbs").getFirst();
            int release=(int)value(orb,"release");rawAdvance(release-now()-1);
            // 発射直前に最も近い人を入れ替える。呪い持ちのaも対象。
            double angle=(double)value(orb,"angle")+(double)value(orb,"sign")*(release-(int)value(orb,"born"))*Math.PI*2/120;
            Location launch=origin().add(Math.cos(angle)*(double)value(orb,"radius"),0,Math.sin(angle)*(double)value(orb,"radius"));
            a.at=launch.clone().add(6,0,0);b.at=launch.clone().add(.1,0,0);b.mode=GameMode.CREATIVE;
            rawAdvance(1);check(value(orb,"target")==a.p,"nearest eligible player selected at release regardless of curse");
            Location before=display(orb).getLocation();Vector old=((Vector)value(orb,"direction")).clone();
            a.at.add(0,0,20);rawAdvance(1);
            near(display(orb).getLocation().distance(before),.7,"fourteen blocks per second");
            Vector desired=a.at.clone().add(0,1,0).toVector().subtract(before.toVector()).normalize();
            Vector expected=old.clone().multiply(.91).add(desired.clone().multiply(.09)).normalize();
            near(((Vector)value(orb,"direction")).distance(expected),0,"turn rate point zero nine is 1.5x old point zero six");
            check(old.angle((Vector)value(orb,"direction"))>0,"homing turns toward moving target");
            int expiry=(int)value(orb,"expires");a.at=origin().add(150,0,0);rawAdvance(expiry-now()-1);
            check(display(orb).isValid(),"flight exists through 159 ticks");rawAdvance(1);
            check(!display(orb).isValid(),"flight expires at eight seconds after release");

            fresh(boss,a,b);run.command("orb",boss);orb=list("orbs").getFirst();release=(int)value(orb,"release");
            rawAdvance(release-now());Player selected=(Player)value(orb,"target");
            Person victim=selected==a.p?a:b;victim.at=display(orb).getLocation().clone().subtract(0,1,0);rawAdvance(1);
            check(victim.hits.contains(9.36*1.8)&&victim.damageSource==boss,"orb collision deals nine point three six from queen");
            fresh(boss,a,b);a.mode=GameMode.SPECTATOR;b.mode=GameMode.CREATIVE;run.command("orb",boss);run.command("lance",boss);
            check(list("orbs").isEmpty()&&list("lances").isEmpty(),"no casts without eligible players");

            fresh(boss,a,b);a.at=origin().add(8,-18,0);b.mode=GameMode.SPECTATOR;
            int start=now();run.command("lance",boss);List<?> lances=new ArrayList<>(list("lances"));
            check(lances.size()==3&&live("hwq_ring_orange")==0,"three spears without warning rings even with one player");
            Location floor=a.at.clone();
            for(int i=0;i<3;i++) {
                Object lance=lances.get(i);ItemDisplay d=display(lance);Location source=d.getLocation();
                near(source.distance(origin()),10,"lance source radius ten");near(source.getY(),83,"lance height");
                check(((Location)value(lance,"floor")).distanceSquared(floor)<1e-9,"initial nearest-player preview");
                check((int)value(lance,"launch")==start+20+i*20,"launch gap exactly twenty ticks after appearance");
            }
            for(int i=0;i<3;i++) {
                Vector u=((Location)value(lances.get(i),"source")).toVector().subtract(origin().toVector());
                Vector v=((Location)value(lances.get((i+1)%3),"source")).toVector().subtract(origin().toVector());
                near(u.dot(v)/u.length()/v.length(),-.5,"lances spawn on circle edge 120 degrees apart");
            }
            a.at.add(20,0,0);a.mode=GameMode.SPECTATOR;b.mode=GameMode.SURVIVAL;b.at=floor.clone().add(3,0,0);rawAdvance(10);
            near(display(lances.getFirst()).getTransformation().getScale().x,.7,"lance half appearance");
            rawAdvance(9);check(lances.stream().noneMatch(l->{try{return (boolean)value(l,"flying");}catch(Exception e){throw new RuntimeException(e);}}),"no launches before twenty ticks");
            for(int i=0;i<3;i++) {
                Object lance=lances.get(i);int launchTick=(int)value(lance,"launch");rawAdvance(launchTick-now());
                check((boolean)value(lance,"flying"),"spear launches at reserved tick");
                near(((Location)value(lance,"floor")).distance(b.at),0,"target refreshed at launch");
                near(display(lance).getLocation().distance((Location)value(lance,"source")),1.5,"spear travels one point five per tick");
            }
            rawAdvance(30);check(a.hits.isEmpty()&&b.hits.equals(List.of(12.48d*1.8,12.48d*1.8,12.48d*1.8)),"fixed impact hits radius-three boundary three times after original target moves");
            check(b.potions.get(PotionEffectType.SLOWNESS).getAmplifier()==1,"MM level one retains Bukkit slowness II at impact");
            check(b.potions.get(PotionEffectType.SLOWNESS).getDuration()==40,"stuck aura refreshes slowness for forty ticks");
            check(live("hwq_ring_orange")==0,"warnings removed at impact");
            for(Object lance:lances) {
                ItemDisplay d=display(lance);Vector dir=(Vector)value(lance,"direction");
                Location tip=d.getLocation().clone().add(dir.clone().multiply(1.6*1.4/2));
                near(tip.distance(((Location)value(lance,"floor")).clone().add(dir.clone().multiply(.9))),0,"tip embedded point nine along original flight axis");
                Vector3f axis=d.getTransformation().getLeftRotation().transform(new Vector3f(0,1,0));
                near(axis.x,dir.getX(),"model Y points along flight X");near(axis.y,dir.getY(),"model Y points along flight Y");near(axis.z,dir.getZ(),"model Y points along flight Z");
            }
            Object last=lances.getLast();int end=(int)value(last,"end");
            check(end-now()>240,"stuck lifetime is fifteen seconds");
            b.potions.clear();rawAdvance(10);check(b.potions.containsKey(PotionEffectType.SLOWNESS),"aura reapplied after entering within ten ticks");
            b.at=floor.clone().add(6.001,0,0);b.potions.clear();rawAdvance(10);check(b.potions.isEmpty(),"outside radius three does not refresh");
            rawAdvance(end-now()-1);
            check(display(last).isValid(),"stuck spear kept for 299 ticks");rawAdvance(1);check(!display(last).isValid(),"stuck spear removed at three hundred ticks");
            // 足元が半径外でも、飛行線分が拡張された当たり箱を通れば命中する。
            fresh(boss,a,b);a.at=origin().add(8,-18,0);b.mode=GameMode.SPECTATOR;run.command("lance",boss);floor=a.at.clone();
            a.mode=GameMode.SPECTATOR;b.mode=GameMode.SURVIVAL;
            for(int i=0;i<3;i++) {b.at=floor.clone();rawAdvance(i==0?20:1);b.at=floor.clone().add(3.001,0,0);rawAdvance(19);}
            rawAdvance(10);
            check(a.hits.isEmpty()&&b.hits.equals(List.of(12.48d*1.8,12.48d*1.8,12.48d*1.8)),"swept lance hits bounding box beyond foot-position radius");
            // 第二プレイヤーの当たり箱を、全氷槍の飛行線分と着弾範囲から離す。
            fresh(boss,a,b);a.at=origin().add(8,-18,0);b.mode=GameMode.SPECTATOR;run.command("lance",boss);floor=a.at.clone();
            a.mode=GameMode.SPECTATOR;b.mode=GameMode.SURVIVAL;
            for(int i=0;i<3;i++) {b.at=floor.clone();rawAdvance(i==0?20:1);b.at=floor.clone().add(0,0,8);rawAdvance(19);}
            rawAdvance(10);
            check(a.hits.isEmpty()&&b.hits.isEmpty(),"outside swept lance hitboxes and impact radius escapes");

            // 月破壊で浮遊・飛行・予兆を同時回収し、復活までは再生成できない。
            fresh(boss,a,b);run.command("orb",boss);run.command("lance",boss);run.command("moonbreak",boss);rawAdvance(1);
            check(list("orbs").isEmpty()&&list("lances").isEmpty()&&live("hwq_orb")==0&&live("hwq_lance")==0&&live("hwq_ring_orange")==0,"shatter immediately removes pending projectiles and rings");
            run.command("orb",boss);run.command("lance",boss);rawAdvance(40);
            check(live("hwq_orb")==0&&live("hwq_lance")==0,"moon down cannot create or launch");
            fresh(boss,a,b);run.command("orb",boss);orb=list("orbs").getFirst();rawAdvance((int)value(orb,"release")-now());run.command("moonbreak",boss);rawAdvance(1);
            check(live("hwq_orb")==0&&list("orbs").isEmpty(),"shatter removes flying orb too");

            fresh(boss,a,b);a.at=origin().add(8,-18,0);b.mode=GameMode.SPECTATOR;
            // 出現20tick + 発射間隔20tick×2 + 最長飛行を待つ。
            run.command("lance",boss);rawAdvance(90);
            @SuppressWarnings("unchecked") Map<UUID,QueenLanceHealth.Stuck> stuck=(Map<UUID,QueenLanceHealth.Stuck>)value(run.moonFire.stuck,"spears");
            check(stuck.size()==3,"three living stuck hitboxes");
            QueenLanceHealth.Stuck spear=stuck.values().iterator().next();
            near(spear.health,45,"stuck HP starts at forty-five");
            int refresh=spear.refresh;
            rawAdvance(refresh-now()-1);check(spear.refresh==refresh,"aura does not refresh before ten-tick interval");
            rawAdvance(1);check(spear.refresh==refresh+10,"aura refreshes exactly every ten ticks");
            check(effects.stream().noneMatch(f->!f.removed && f.entity instanceof TextDisplay),"no lance HP text display is spawned");
            near(run.moonFire.stuck.credit(spear,a.p,20),20,"first player hit");
            near(spear.health,25,"damage reduces HP");
            check(effects.stream().noneMatch(f->!f.removed && f.entity instanceof TextDisplay),"damage does not create HP text display");
            near(run.moonFire.stuck.credit(spear,a.p,24),24,"remaining nonlethal damage");rawAdvance(1);
            check(spear.display.isValid(),"forty four damage does not shatter");
            near(run.moonFire.stuck.credit(spear,a.p,1),1,"forty five total damage");rawAdvance(1);
            check(!spear.display.isValid()&&!spear.hitbox.isValid(),"forty five damage shatters all owned entities");
            QueenLanceHealth.Stuck surviving=stuck.values().iterator().next();
            run.command("moonbreak",boss);rawAdvance(1);
            check(surviving.display.isValid()&&stuck.size()==2,"moon shatter retains stuck spears");
            run.cleanup();rawAdvance(1);check(surviving.display.isValid(),"fight end retains stuck spears");
            rawAdvance(stuck.values().stream().mapToInt(s->s.end).max().orElse(now())-now());check(stuck.isEmpty(),"detached spears still expire after fight end");

            Tuning changed=Tuning.parse("bosses:\n  queen:\n    gimmicks:\n      moon:\n        orb:\n          speed: 20\n          damage: 18.72\n        lance:\n          launch-gap-ticks: 10\n          damage: 24.96\n",defaults).retainBosses(saved);
            fresh(boss,a,b);run.command("orb",boss);orb=list("orbs").getFirst();ref.set(changed);rawAdvance((int)value(orb,"release")-now());
            before=display(orb).getLocation();rawAdvance(1);near(display(orb).getLocation().distance(before),.7,"reserved orb retains speed across reload");
            fresh(boss,a,b);run.command("orb",boss);orb=list("orbs").getFirst();rawAdvance((int)value(orb,"release")-now());before=display(orb).getLocation();rawAdvance(1);
            near(display(orb).getLocation().distance(before),1,"next orb uses reloaded speed");
            fresh(boss,a,b);run.command("lance",boss);lances=list("lances");
            check((int)value(lances.get(1),"launch")-(int)value(lances.get(0),"launch")==10,"next spears use reloaded launch gap");
            for(String invalid:List.of("orb:\n          orbit-radius-min: 21", "orb:\n          turn-rate: 1.1", "lance:\n          stuck-hp: 0", "lance:\n          slow-refresh-ticks: 0", "orb:\n          max-alive: 12.5", "orb:\n          release-min-seconds: 13", "lance:\n          launch-gap-ticks: 0", "lance:\n          count: 2.5", "lance:\n          speed-per-tick: 0")) {
                boolean rejected=false;
                try{Tuning.parse("bosses:\n  queen:\n    gimmicks:\n      moon:\n        "+invalid+"\n",defaults);}catch(IllegalArgumentException e){rejected=true;}
                check(rejected,"invalid projectile setting rejected: "+invalid);
            }
            run.cleanup();run.moonFire.shutdown();check(effects.stream().allMatch(f->f.removed),"fight cleanup removes every owned display");
        } finally {run.cleanup();run.moonFire.shutdown();ref.set(saved);}
        System.out.println("PASS: queen moonfire random-radius/120-degrees/speed/turn-rate/release/nearest/homing/cap/triple/300-tick-aura/90-HP/shatter/detached/reload "+checks+" checks");
    }
}
