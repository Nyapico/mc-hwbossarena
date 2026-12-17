package jp.chiikawa.hwbossarena.queen;

import static jp.chiikawa.hwbossarena.queen.QueenGimmickChecks.*;
import jp.chiikawa.hwbossarena.HwBossArena;
import jp.chiikawa.hwbossarena.Tuning;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** 月の表示・独立周期・予兆/衝突・予約済みTuningを実際のtickループで検査。 */
final class QueenMoonChecks {
    private static int checks;
    private static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError("moon: "+why);}
    private static void near(double a,double b,String why){check(Math.abs(a-b)<1e-5,why+" ("+a+" / "+b+")");}
    private static List<?> list(String name)throws Exception{return (List<?>)get(name);}
    private static Object value(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    private static QueenGimmickChecks.Fx fx(String model){return effects.stream().filter(f->!f.removed&&f.item!=null&&f.item.getItemMeta().getItemModel().equals(NamespacedKey.fromString("halloween:"+model))).findFirst().orElseThrow();}
    private static Location center(HwBossArena plugin){var c=plugin.boss("queen").center();return new Location(world,c.get(0),c.get(1),c.get(2));}
    private static void fresh(Mob boss,QueenGimmickChecks.Person a,QueenGimmickChecks.Person b)throws Exception{
        reset(boss);a.mode=b.mode=GameMode.SURVIVAL;a.online=b.online=true;a.dead=b.dead=false;
        a.at=center(plugin).add(6,0,0);b.at=center(plugin).add(-6,0,0);a.hits.clear();b.hits.clear();a.damageTransform=b.damageTransform=null;
        set("moonMagicAt",Integer.MAX_VALUE);set("moonDeadline",Integer.MAX_VALUE);
    }
    private static void fireRain(Mob boss)throws Exception{run.command("rain",boss);}
    @SuppressWarnings("unchecked")
    static void run(HwBossArena owner,Mob boss,QueenGimmickChecks.Person a,QueenGimmickChecks.Person b)throws Exception{
        fresh(boss,a,b);
        var moon=fx("hwq_moon_sphere_full");Location origin=center(owner).add(0,18,0);
        check(moon.at.distanceSquared(origin)<1e-10,"sphere at BossDef.center +18");
        check(moon.tags.containsAll(Set.of("hwq_moon","hwq_fx")),"moon ownership tags");
        check(moon.transform.getScale().equals(new Vector3f(8)),"diameter eight");
        check(live("hwq_moon_full")==0&&live("hwq_moon_new")==0,"old overhead discs absent");
        Location savedBoss=bossAt.clone();bossAt.add(11,3,8);rawAdvance(1);
        check(moon.at.distanceSquared(origin)<1e-10,"moon stays at arena center when queen moves");bossAt=savedBoss;
        rawAdvance((5-(org.bukkit.Bukkit.getCurrentTick()%5))%5);   // 11-08 月の回転は 5 tick ごとに送る
        int transforms=moon.transforms;Quaternionf before=new Quaternionf(moon.transform.getLeftRotation());rawAdvance(5);
        check(moon.transforms==transforms+1,"moon transform sent every five ticks");
        near(Math.abs(before.dot(moon.transform.getLeftRotation())),Math.cos(5*Math.PI/1200),"one rotation per sixty seconds");
        run.command("moon",boss);rawAdvance(1);
        check(live("hwq_moon_sphere_new")==1&&live("hwq_moon_sphere_full")==0,"new moon swaps sphere model");
        check(fx("hwq_moon_sphere_new").at.distanceSquared(origin)<1e-10,"new moon preserves arena origin");
        run.cleanup();check(moon.removed&&live("hwq_moon_sphere_new")==0,"cleanup removes moon");

        // 一人だけを選定し、予兆を置いた後で別の人を半径境界へ移す。
        fresh(boss,a,b);b.mode=GameMode.SPECTATOR;fireRain(boss);
        check(list("moonRains").size()==1&&live("hwq_ring_gold")==1,"one eligible player yields one warning");
        var ring=fx("hwq_ring_gold");check(ring.transform.getScale().equals(new Vector3f(4,1,4)),"warning radius two");
        Location locked=a.at.clone();a.at.add(20,0,0);b.mode=GameMode.SURVIVAL;b.at=locked.clone().add(2,0,0);
        rawAdvance(23);check(a.hits.isEmpty()&&b.hits.isEmpty()&&live("hwq_beam")==0,"warning harmless through tick twenty-three");
        rawAdvance(1);check(a.hits.isEmpty()&&b.hits.equals(List.of(9.6d*1.8)),"fixed warning hits inclusive radius two at tick twenty-four");
        check(b.damageSource==boss,"rain retains queen damage source");
        check(live("hwq_ring_gold")==0&&live("hwq_beam")==1,"warning becomes light beam");
        var beam=fx("hwq_beam");check(Math.abs(beam.at.getY()-origin.getY())<1e-10&&Math.abs(beam.at.getX()-locked.getX())<1e-10&&Math.abs(beam.at.getZ()-locked.getZ())<1e-10,"vertical light beam starts at moon height above warning");
        Vector3f beamEnd=beam.transform.getLeftRotation().transform(new Vector3f(beam.transform.getScale().x,0,0));
        check(beamEnd.y<0&&Math.abs(beamEnd.x)<.0001&&Math.abs(beamEnd.z)<.0001&&Math.abs(beamEnd.length()-17.88)<.0001,"beam reaches reserved floor");
        rawAdvance(7);check(live("hwq_beam")==1&&b.hits.size()==1,"beam visible for eight ticks without repeat hit");rawAdvance(1);
        check(live("hwq_beam")==0&&list("moonRains").isEmpty(),"beam expires exactly eight ticks after impact");
        fresh(boss,a,b);fireRain(boss);check(list("moonRains").size()==2,"rain selects two separated players");rawAdvance(24);
        check(a.hits.equals(List.of(9.6d*1.8))&&b.hits.equals(List.of(9.6d*1.8)),"both selected players receive configured damage");
        fresh(boss,a,b);b.mode=GameMode.SPECTATOR;fireRain(boss);b.mode=GameMode.SURVIVAL;b.at=a.at.clone().add(2.001,0,0);a.at.add(20,0,0);rawAdvance(24);
        check(a.hits.isEmpty()&&b.hits.isEmpty(),"outside rain radius escapes");

        // 通常AI、詠唱、よろけ、結界の排他条件から独立する周期。
        fresh(boss,a,b);run.command("shard",boss);vars.put("hw_auto",0);vars.put("hw_casting",1);vars.put("hw_stun",1);set("moonMagicAt",now()+80);
        rawAdvance(79);check(list("moonRains").isEmpty(),"automatic rain waits eighty ticks");rawAdvance(1);
        check(run.shielded()&&list("moonRains").size()==2,"automatic rain runs during shield/cast/stun with auto disabled");
        int first=now();rawAdvance(79);check(list("moonRains").isEmpty(),"next rain absent before eighty-tick interval");rawAdvance(1);
        check(list("moonRains").size()==2&&now()==first+80,"automatic rain repeats every eighty ticks");
        fresh(boss,a,b);run.command("moon",boss);set("moonDeadline",Integer.MAX_VALUE);rawAdvance(59);
        check(list("darkOrbs").isEmpty(),"new moon waits sixty ticks");rawAdvance(1);
        check(list("darkOrbs").size()==1,"new moon automatically emits one dark orb");
        var autoOrb=list("darkOrbs").getFirst();check(((ItemDisplay)value(autoOrb,"display")).getLocation().distance(origin)<=.600001,"automatic dark orb first tick stays within one step of moon");

        fresh(boss,a,b);b.mode=GameMode.SPECTATOR;a.at=center(owner).add(150,0,0);run.command("moon",boss);set("moonDeadline",Integer.MAX_VALUE);rawAdvance(60);
        check(list("darkOrbs").size()==1,"first automatic dark orb remains in flight");rawAdvance(59);
        check(list("darkOrbs").size()==1,"second dark orb absent before sixty-tick interval");rawAdvance(1);
        check(list("darkOrbs").size()==2,"automatic dark repeats every sixty ticks independently of in-flight orb");
        fresh(boss,a,b);run.command("moon",boss);set("moonMagicAt",Integer.MAX_VALUE);fireRain(boss);
        check(!(boolean)get("full")&&list("moonRains").size()==2,"debug rain works during new moon without changing phase");

        fresh(boss,a,b);b.mode=GameMode.SPECTATOR;run.command("dark",boss);
        check((boolean)get("full"),"debug dark does not change moon phase");check(list("darkOrbs").size()==1,"debug dark selects one player");
        var dark=fx("hwq_void");check(dark.at.distanceSquared(origin)<1e-10,"dark starts at moon");check(dark.transform.getScale().equals(new Vector3f(.6f)),"dark scale point six");
        Location at=dark.at.clone();rawAdvance(9);rawAdvance(1);near(dark.at.distance(at),.6,"dark speed twelve blocks per second");
        var orb=list("darkOrbs").getFirst();Vector old=((Vector)value(orb,"direction")).clone();a.at.add(0,0,25);rawAdvance(1);Vector turned=(Vector)value(orb,"direction");
        check(old.angle(turned)>0&&old.angle(turned)<.2,"dark gently steers toward moving target");
        fresh(boss,a,b);b.mode=GameMode.SPECTATOR;a.at=center(owner);run.command("dark",boss);rawAdvance(50);
        check(a.hits.equals(List.of(9.4d*1.8))&&a.damageSource==boss&&list("darkOrbs").isEmpty(),"dark collides once for queen damage nine point four");
        fresh(boss,a,b);b.mode=GameMode.SPECTATOR;a.at=center(owner).add(150,0,0);run.command("dark",boss);dark=fx("hwq_void");rawAdvance(129);
        check(!dark.removed&&a.hits.isEmpty(),"dark lives through warning plus one hundred nineteen flight ticks");rawAdvance(1);
        check(dark.removed&&list("darkOrbs").isEmpty(),"dark expires six seconds after its half-second warning");
        fresh(boss,a,b);b.mode=GameMode.SPECTATOR;run.command("dark",boss);a.mode=GameMode.SPECTATOR;rawAdvance(1);
        check(list("darkOrbs").isEmpty()&&live("hwq_void")==0,"dark removes itself when target becomes spectator");

        fresh(boss,a,b);b.mode=GameMode.SPECTATOR;run.curse(a.p,false);a.damageTransform=amount->run.incoming(a.p,amount);fireRain(boss);rawAdvance(24);
        near(a.hits.getFirst(),9.6*1.8*1.3,"rain receives queen curse multiplier exactly once");
        fresh(boss,a,b);b.mode=GameMode.SPECTATOR;a.at=center(owner);run.curse(a.p,false);a.damageTransform=amount->run.incoming(a.p,amount);run.command("dark",boss);rawAdvance(50);
        near(a.hits.getFirst(),9.4*1.8*1.3,"dark receives queen curse multiplier exactly once");
        // 砂時計の予約された三連魔弾も、生成tickに月の中心から出る。
        fresh(boss,a,b);b.mode=GameMode.SPECTATOR;run.command("sand",boss);rawAdvance(60);
        check(live("hwq_orb")==1,"sand first orb appears at impact");check(fx("hwq_orb").at.distanceSquared(origin)<1e-10,"sand orb originates at moon");
        var sandOrbs=list("orbs");check(sandOrbs.size()==3,"sand retains three-shot sequence");
        rawAdvance(12);long fromMoon=effects.stream().filter(f->!f.removed&&f.item!=null&&f.item.getItemMeta().getItemModel().equals(NamespacedKey.fromString("halloween:hwq_orb"))&&f.at.distanceSquared(origin)<1e-10).count();
        check(fromMoon==1,"second sand orb also starts at moon");

        Field tf=HwBossArena.class.getDeclaredField("tuning");tf.setAccessible(true);AtomicReference<Tuning> ref=(AtomicReference<Tuning>)tf.get(owner);Tuning saved=ref.get();
        String defaults=Files.readString(Path.of("src/main/resources/config.yml"));
        Tuning changed=Tuning.parse("bosses:\n  queen:\n    gimmicks:\n      moon:\n        rain:\n          damage: 19.2\n          warning-seconds: 0.5\n        dark:\n          damage: 18.8\n          speed: 6\n",defaults).retainBosses(saved);
        try{
            fresh(boss,a,b);b.mode=GameMode.SPECTATOR;fireRain(boss);ref.set(changed);rawAdvance(10);
            check(a.hits.isEmpty(),"reserved rain keeps old warning across reload");rawAdvance(14);
            check(a.hits.equals(List.of(9.6d*1.8)),"reserved rain keeps old damage across reload");
            fresh(boss,a,b);b.mode=GameMode.SPECTATOR;fireRain(boss);rawAdvance(10);
            check(a.hits.equals(List.of(19.2d*1.8)),"next rain uses reloaded warning and damage");
            ref.set(saved);fresh(boss,a,b);b.mode=GameMode.SPECTATOR;a.at=center(owner);run.command("dark",boss);dark=fx("hwq_void");ref.set(changed);at=dark.at.clone();rawAdvance(10);
            near(dark.at.distance(at),.6,"reserved dark keeps old speed after reload");rawAdvance(39);
            check(a.hits.equals(List.of(9.4d*1.8)),"reserved dark keeps old damage across reload");
            fresh(boss,a,b);b.mode=GameMode.SPECTATOR;a.at=center(owner);run.command("dark",boss);dark=fx("hwq_void");at=dark.at.clone();rawAdvance(10);
            near(dark.at.distance(at),.3,"next dark uses reloaded speed");rawAdvance(79);
            check(a.hits.equals(List.of(18.8d*1.8)),"next dark uses reloaded damage");
        }finally{run.cleanup();ref.set(saved);}
        fresh(boss,a,b);fireRain(boss);run.command("dark",boss);run.cleanup();
        check(list("moonRains").isEmpty()&&list("darkOrbs").isEmpty()&&effects.stream().allMatch(f->f.removed),"cleanup removes all moon magic and reservations");
        System.out.println("PASS: queen moon display/rain/dark/sand-origin/reload/cleanup "+checks+" checks");
    }
}
