package jp.chiikawa.hwbossarena.queen;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.*;
import jp.chiikawa.hwbossarena.HwBossArena;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.potion.PotionEffectType;
import jp.chiikawa.hwbossarena.queen.QueenGimmickChecks.Person;

/** 既存の偽tick/プレイヤー環境で呪い・反撃・報酬を検査する。 */
public final class QueenCounterChecks {
    private static int checks;
    private static Runnable reset;
    private static IntConsumer advance;
    private static Supplier<QueenGimmicks> current;
    private static ToLongFunction<String> live;
    private static Mob boss;
    private static Person a,b;
    private static Map<String,Integer> vars;
    private static QueenCounters counter() throws Exception {return (QueenCounters)field(current.get(),"counters");}
    public static void run(HwBossArena plugin,Mob queen,Runnable restart,IntConsumer ticks,
                           Supplier<QueenGimmicks> run,Person first,Person second,Map<String,Integer> variables,
                           ToLongFunction<String> models) throws Exception {
        reset=restart;advance=ticks;current=run;live=models;boss=queen;a=first;b=second;vars=variables;
        fresh();QueenCounters c=counter();
        c.melee(a.p);c.melee(a.p);c.melee(b.p);
        check(c.stacks(a.p)==2&&c.stacks(b.p)==1,"curse belongs to each melee attacker");
        check(close(c.scale(a.p,100),106)&&close(c.scale(b.p,100),103),"three percent incoming multiplier per stack");
        advance.accept(59);check(c.stacks(a.p)==2,"curse keeps stacks for first 59 ticks");
        advance.accept(1);check(c.stacks(a.p)==1,"first curse decay exactly after 60 ticks");
        advance.accept(39);check(c.stacks(a.p)==1,"following curse decay waits 40 ticks");
        advance.accept(1);check(c.stacks(a.p)==0,"following curse decay exactly after 40 ticks");
        c.add(a.p,1000);check(c.stacks(a.p)==20,"curse caps at configured twenty stacks");
        c.add(a.p,-1010);check(c.stacks(a.p)==0&&close(c.scale(a.p,14),14),"negative rewards clamp at zero");
        c.melee(a.p);advance.accept(59);c.melee(a.p);advance.accept(59);
        check(c.stacks(a.p)==2,"a new melee hit restarts decay delay");
        advance.accept(1);check(c.stacks(a.p)==1,"restarted delay expires at 60 ticks");
        c.clear(a.p);check(c.stacks(a.p)==0,"explicit clear resets curse");
        c.add(a.p,4);a.dead=true;advance.accept(1);check(c.stacks(a.p)==0,"death removes curse");a.dead=false;
        c.add(a.p,4);a.online=false;advance.accept(1);check(c.stacks(a.p)==0,"quit removes curse");a.online=true;
        c.add(a.p,4);c.cleanup();check(c.stacks(a.p)==0,"cleanup removes curse");

        fresh();c=counter();a.at=boss.getLocation().add(4,0,0);b.at=boss.getLocation().add(6,0,0);
        c.start(false);check(live.applyAsLong("hwq_ring_crimson")==1,"manual ring renders crimson warning without eight hits");
        advance.accept(15);check(a.hits.isEmpty(),"ring warning is harmless through tick 15");
        advance.accept(1);check(a.hits.equals(List.of(14d*1.8))&&b.hits.isEmpty(),"ring impacts exactly at tick 16 within radius five");
        check(a.velocity!=null&&a.velocity.getX()>0&&a.potions.containsKey(PotionEffectType.SLOWNESS),"ring pushes outward and applies slow");
        check(a.potions.get(PotionEffectType.SLOWNESS).getDuration()==40,"ring slow lasts two seconds");
        check(live.applyAsLong("hwq_ring_crimson")==0,"ring warning disappears at impact");
        c.start(false);check(live.applyAsLong("hwq_ring_crimson")==0,"manual ring preserves cooldown");
        advance.accept(144);c.start(false);check(live.applyAsLong("hwq_ring_crimson")==1,"ring can restart after 160 ticks");
        c.cleanup();check(live.applyAsLong("hwq_ring_crimson")==0,"counter cleanup reclaims warning");

        fresh();c=counter();a.at=boss.getLocation().add(4,0,0);b.at=boss.getLocation().add(6,0,0);
        c.start(true);check(live.applyAsLong("hwq_ring_crimson")==1,"manual blade bypasses proximity wait");
        advance.accept(19);check(a.hits.isEmpty(),"blade warning harmless through tick 19");
        advance.accept(1);check(a.hits.equals(List.of(12d*1.8))&&b.hits.isEmpty(),"blade hits once at tick 20 within radius five");
        check(live.applyAsLong("hwq_beam")==1,"blade renders sweep beam after warning");
        advance.accept(10);check(a.hits.equals(List.of(12d*1.8))&&live.applyAsLong("hwq_beam")==0,"blade sweep ends after ten ticks without repeat damage");
        c.start(true);check(live.applyAsLong("hwq_ring_crimson")==0,"manual blade preserves cooldown");
        advance.accept(90);c.start(true);check(live.applyAsLong("hwq_ring_crimson")==1,"blade can restart after 120 ticks");

        fresh();c=counter();Location original=boss.getLocation();
        a.at=original.clone().add(1,0,0);Location moved=original.clone().add(12,0,0);b.at=moved.clone().add(1,0,0);
        c.start(true);advance.accept(10);boss.teleport(moved);advance.accept(1);
        check(owned("counter-blade").getLocation().distanceSquared(moved.clone().add(0,.12,0))<.000001,"blade warning follows moving queen");
        advance.accept(8);check(a.hits.isEmpty()&&b.hits.isEmpty(),"moving blade remains harmless before warning ends");
        advance.accept(1);check(a.hits.isEmpty()&&b.hits.equals(List.of(12d*1.8)),"moving blade hits new location and leaves old location safe");
        check(owned("counter-sweep").getLocation().distanceSquared(moved.clone().add(0,1,0))<.000001,"blade sweep starts at queen current center");
        Location swept=moved.clone().add(0,0,3);boss.teleport(swept);advance.accept(1);
        check(owned("counter-sweep").getLocation().distanceSquared(swept.clone().add(0,1,0))<.000001,"blade sweep continues following moving queen");
        c.cleanup();boss.teleport(original);

        for(String key:List.of("hw_casting","hw_stun")) {
            fresh();vars.put(key,1);c=counter();c.start(false);c.start(true);
            check(live.applyAsLong("hwq_ring_crimson")==0,"both counters blocked by "+key);
        }
        fresh();vars.put("hw_big",1);counter().start(true);
        check(live.applyAsLong("hwq_ring_crimson")==1,"ordinary big lock does not suppress counters beyond approved exclusions");
        fresh();current.get().command("shard",boss);c=counter();c.start(false);c.start(true);
        check(live.applyAsLong("hwq_ring_crimson")==0,"both counters blocked by shield");
        fresh();write(current.get(),"stunEnd",Bukkit.getCurrentTick()+100);c=counter();c.start(false);c.start(true);
        check(live.applyAsLong("hwq_ring_crimson")==0,"internal stun blocks counters");
        fresh();c=counter();c.start(true);c.blink();
        check(live.applyAsLong("hwq_ring_crimson")==0,"blink cancels active blade warning");
        c.start(true);check(live.applyAsLong("hwq_ring_crimson")==0,"blink owns same tick over manual blade");
        advance.accept(30);check(a.hits.isEmpty()&&live.applyAsLong("hwq_beam")==0,"cancelled blade cannot hit later");

        fresh();c=counter();for(int i=0;i<8;i++)c.melee(a.p);advance.accept(1);
        check(live.applyAsLong("hwq_ring_crimson")==0,"automatic counters require hw_auto");
        fresh();vars.put("hw_auto",1);c=counter();for(int i=0;i<7;i++)c.melee(i%2==0?a.p:b.p);
        advance.accept(1);check(live.applyAsLong("hwq_ring_crimson")==0,"seven hits do not trigger ring");
        c.melee(b.p);advance.accept(1);check(live.applyAsLong("hwq_ring_crimson")==1,"eight melee hits across players trigger ring");
        fresh();vars.put("hw_auto",1);c=counter();for(int i=0;i<7;i++)c.melee(a.p);advance.accept(61);c.melee(b.p);advance.accept(1);
        check(live.applyAsLong("hwq_ring_crimson")==0,"ring discards hits older than its 60 tick window");
        fresh();vars.put("hw_auto",1);a.at=boss.getLocation().add(4,0,0);counter().tick(Bukkit.getCurrentTick());advance.accept(39);
        check(live.applyAsLong("hwq_ring_crimson")==0,"blade waits for forty ticks of presence");
        advance.accept(1);check(live.applyAsLong("hwq_ring_crimson")==1,"blade triggers after forty ticks of presence");
        fresh();vars.put("hw_auto",1);a.at=boss.getLocation();a.mode=GameMode.SPECTATOR;b.at=boss.getLocation();b.mode=GameMode.CREATIVE;advance.accept(50);
        check(live.applyAsLong("hwq_ring_crimson")==0,"spectator and creative do not trigger proximity");
        rewards();
        fresh();a.at=boss.getLocation();b.at=boss.getLocation().add(20,0,0);
        // 中心+18の月から地上までの飛行時間と、三連射の間隔を待つ。
        current.get().command("sand",boss);advance.accept(110);
        check(!a.hits.isEmpty()&&a.hits.stream().allMatch(d->close(d,9.36*1.8)),"sand orb base damage is 9.36");
        fresh();a.at=boss.getLocation().add(1,0,0);current.get().command("return",boss);
        Object orb=field(current.get(),"returning");a.at=((Entity)field(orb,"display")).getLocation();b.at=a.at.clone().add(10,0,0);
        invoke(current.get(),"finishReturn",new Class<?>[]{boolean.class},false);
        check(a.hits.equals(List.of(24d*1.8)),"failed return explosion base damage is 24");
        fresh();counter().add(a.p,10);double health=a.health;current.get().command("shard",boss);
        invoke(current.get(),"finishShards",new Class<?>[]{boolean.class},false);
        check(close(a.health,health-125*1.3),"curse multiplies true damage from shield failure");
        intendedDamage();
        System.out.println("PASS: queen counters "+checks+" checks (curse/ring/blade/blocks/automatic/rewards/damage)");
    }
    /** PaperがEasy難易度で縮小してから通知する値を、同期damage呼出し内だけ元に戻す。 */
    private static void intendedDamage() throws Exception {
        fresh();QueenGimmicks gimmicks=current.get();
        check(close(gimmicks.intendedDamage(a.p,9.36),9.36),"unregistered MM damage keeps observed value");
        double[] repeated={Double.NaN};
        a.damageTransform=amount->{double intended=gimmicks.intendedDamage(a.p,8);repeated[0]=gimmicks.intendedDamage(a.p,8);return intended;};
        invoke(gimmicks,"damage",new Class<?>[]{Player.class,double.class},a.p,14d);
        check(a.hits.equals(List.of(14d*1.8)),"synchronous ring damage restores intended fourteen from observed eight");
        check(close(repeated[0],8)&&close(gimmicks.intendedDamage(a.p,8),8),"intended damage is consumed only once within synchronous call");
        b.damageTransform=amount->gimmicks.intendedDamage(b.p,7);
        invoke(gimmicks,"damage",new Class<?>[]{Player.class,double.class},b.p,12d);
        check(b.hits.equals(List.of(12d*1.8)),"synchronous blade damage restores intended twelve from observed seven");
        double[] unrelated={Double.NaN};
        a.damageTransform=amount->{unrelated[0]=gimmicks.intendedDamage(b.p,7);return gimmicks.intendedDamage(a.p,8);};
        invoke(gimmicks,"damage",new Class<?>[]{Player.class,double.class},a.p,14d);
        check(close(unrelated[0],7)&&close(a.hits.getLast(),14*1.8),"another player cannot consume pending intended damage");
        a.damageTransform=null;
        invoke(gimmicks,"damage",new Class<?>[]{Player.class,double.class},a.p,14d);
        check(close(gimmicks.intendedDamage(a.p,8),8),"unconsumed intended damage is discarded when synchronous call ends");
        a.damageTransform=amount->{throw new IllegalStateException("fake damage failure");};
        try {
            invoke(gimmicks,"damage",new Class<?>[]{Player.class,double.class},a.p,14d);
            throw new AssertionError("fake damage exception must propagate");
        } catch(InvocationTargetException expected) {
            check(expected.getCause() instanceof IllegalStateException,"damage exception propagates to caller");
        }
        check(close(gimmicks.intendedDamage(a.p,8),8),"exception finally discards pending intended damage");
        a.damageTransform=amount->{gimmicks.cleanup();return gimmicks.intendedDamage(a.p,8);};
        invoke(gimmicks,"damage",new Class<?>[]{Player.class,double.class},a.p,14d);
        check(close(a.hits.getLast(),8),"fight cleanup removes pending intended damage before event consumption");
        fresh();QueenGimmicks cursed=current.get();counter().add(a.p,10);
        a.damageTransform=amount->cursed.incoming(a.p,cursed.intendedDamage(a.p,8));
        invoke(cursed,"damage",new Class<?>[]{Player.class,double.class},a.p,14d);
        check(a.hits.size()==1&&close(a.hits.getFirst(),18.2*1.8),"normalization precedes exactly one curse multiplier");
        a.damageTransform=null;
    }
    private static void rewards() throws Exception {
        fresh();a.at=boss.getLocation();b.at=boss.getLocation();counter().add(a.p,17);
        current.get().command("shard",boss);Object shard=((List<?>)field(current.get(),"shards")).get(0);
        a.at=((Location)field(shard,"floor")).clone().subtract(0,.6,0);advance.accept(1);a.at=boss.getLocation();advance.accept(1);
        check(counter().stacks(a.p)==0,"delivering a shard clears curse");
        fresh();a.at=boss.getLocation();b.at=boss.getLocation();current.get().command("star",boss);
        @SuppressWarnings("unchecked") List<ItemDisplay> stars=(List<ItemDisplay>)field(current.get(),"stars");
        advance.accept(200);counter().add(a.p,17);a.at=stars.get(0).getLocation().subtract(0,.6,0);advance.accept(1);
        check(counter().stacks(a.p)==7,"correct star removes ten curse stacks");
        fresh();a.at=boss.getLocation().add(1,0,0);counter().add(a.p,17);current.get().command("return",boss);
        Object orb=field(current.get(),"returning");Entity display=(Entity)field(orb,"display"),hitbox=(Entity)field(orb,"hitbox");
        a.at=display.getLocation().subtract(0,1.6,0);
        current.get().onAttack(new io.papermc.paper.event.player.PrePlayerAttackEntityEvent(a.p,hitbox,false));
        check(counter().stacks(a.p)==0,"reflecting light orb immediately clears curse");
    }
    private static void fresh() {reset.run();a.online=b.online=true;a.dead=b.dead=false;a.mode=b.mode=GameMode.SURVIVAL;a.at=boss.getLocation().add(20,0,0);b.at=boss.getLocation().add(-20,0,0);a.hits.clear();b.hits.clear();a.velocity=b.velocity=null;a.damageTransform=b.damageTransform=null;a.potions.clear();b.potions.clear();}
    private static Entity owned(String key)throws Exception {return (Entity)((Map<?,?>)field(field(counter(),"fx"),"owned")).get(key);}
    private static boolean close(double a,double b){return Math.abs(a-b)<.000001;}
    private static Object field(Object owner,String name)throws Exception {Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    private static void write(Object owner,String name,Object value)throws Exception {Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);f.set(owner,value);}
    private static Object invoke(Object owner,String name,Class<?>[] types,Object... args)throws Exception {Method m=owner.getClass().getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(owner,args);}
    private static void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
}
