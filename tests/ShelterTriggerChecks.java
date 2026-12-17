package jp.chiikawa.hwbossarena.king;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import jp.chiikawa.hwbossarena.*;
import org.bukkit.*;
import org.bukkit.entity.*;

/** Real trigger dispatch, acknowledgement timeout and cast cleanup on the deterministic scheduler. */
public final class ShelterTriggerChecks {
    private static int checks;
    private static void check(boolean ok,String why) {checks++;if(!ok)throw new AssertionError(why);}
    private static Field field(Class<?> type,String name)throws Exception {Field f=type.getDeclaredField(name);f.setAccessible(true);return f;}
    private static void advance(long ticks)throws Exception {
        Method m=CompatibilityChecks.class.getDeclaredMethod("advance",long.class);m.setAccessible(true);m.invoke(null,ticks);
    }
    private static void cast(KingCommands king,Object shelter,Method cast,String id)throws Exception {
        Object context=field(KingCommands.class,"context").get(king);
        Method during=context.getClass().getDeclaredMethod("during",java.util.function.Supplier.class);during.setAccessible(true);
        during.invoke(context,(java.util.function.Supplier<Object>)()-> {try {cast.invoke(shelter,id);}catch(Exception e){throw new RuntimeException(e);}return null;});
    }
    public static void run(HwBossArena plugin,World world,LivingEntity mob,KingCommands king) throws Exception {
        @SuppressWarnings("unchecked") AtomicReference<Tuning> ref=(AtomicReference<Tuning>)field(HwBossArena.class,"tuning").get(plugin);
        Tuning saved=ref.get(); Object previous=field(HwBossArena.class,"triggers").get(plugin);
        String defaults=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/config.yml"));
        List<String> signals=new ArrayList<>();
        KingTriggers triggers=new KingTriggers(plugin,(e,s)->signals.add(s));
        field(HwBossArena.class,"triggers").set(plugin,triggers);
        try {
            ref.set(Tuning.parse("king:\n  shelter:\n    thresholds: [0.7]\n",defaults));
            triggers.checkShelters(mob,.6,false);
            check(signals.isEmpty(),"hidden/active shelter does not consume a stage");
            triggers.checkShelters(mob,.6,true);
            triggers.checkShelters(mob,.6,true);
            check(signals.equals(List.of("HW_TUNING_SHELTER")),"dispatch consumes before delayed acknowledgement");
            advance(39);check(signals.size()==1,"watchdog waits forty ticks");
            advance(1);check(signals.getLast().equals("HW_TUNING_SHELTER_END"),"missing cast command sends END");
            ref.set(Tuning.parse("king:\n  shelter:\n    thresholds: [0.8]\n",defaults));
            triggers.checkShelters(mob,.6,true);
            check(signals.size()==2,"changed threshold does not repeat ordinal stage");
            triggers.clear();signals.clear();
            triggers.checkShelters(mob,.6,true);advance(10);triggers.shelterStarted(mob.getUniqueId());advance(40);
            check(signals.equals(List.of("HW_TUNING_SHELTER")),"late acknowledgement cancels timeout");
            triggers.clear();signals.clear();
            triggers.checkShelters(mob,.6,true);triggers.clear();int cleared=signals.size();advance(50);
            check(signals.getLast().equals("HW_TUNING_SHELTER_END") && signals.size()==cleared,"cleanup releases pending and cancels watchdog");
            signals.clear();
            Object shelter=field(KingCommands.class,"shelter").get(king);
            Method cast=shelter.getClass().getDeclaredMethod("cast",String.class);cast.setAccessible(true);
            cast(king,shelter,cast,UUID.randomUUID().toString());
            check(signals.contains("HW_TUNING_SHELTER_END"),"missing cast entity unlocks tracked king");
            ref.set(Tuning.parse("king:\n  shelter:\n    charge-seconds: 1.26\n    burn:\n      hits: 1\n      interval-ticks: 1\n",defaults));
            check(ShelterSkill.chargeFrames(ref.get())==3 && ShelterSkill.durationTicks(ref.get())==31,"fractional charge uses same half-second rounding as root");
            cast(king,shelter,cast,mob.getUniqueId().toString());
            advance(30);check(!mob.hasAI() && plugin.fight().temporary().containsKey("-hwk::shelter"),"fractional charge stays rooted through burn");
            advance(1);check(mob.hasAI() && !plugin.fight().temporary().containsKey("-hwk::shelter") && signals.getLast().equals("HW_TUNING_SHELTER_END"),"rounded charge and root end together");
            signals.clear();cast(king,shelter,cast,mob.getUniqueId().toString());king.cleanup(false);
            check(signals.contains("HW_TUNING_SHELTER_END"),"cleanup sends END for active cast");
            signals.clear();cast(king,shelter,cast,mob.getUniqueId().toString());king.shutdown();int ended=signals.size();advance(50);
            check(signals.contains("HW_TUNING_SHELTER_END") && signals.size()==ended,"shutdown sends END before cancelling reserved work");
            for(GameMode mode:GameMode.values()) {
                Player player=(Player)Proxy.newProxyInstance(ShelterTriggerChecks.class.getClassLoader(),new Class[]{Player.class},(p,m,a)->switch(m.getName()) {
                    case "getGameMode" -> mode; case "getWorld" -> world;case "getLocation" -> mob.getLocation().clone().add(120,0,0);default -> null;
                });
                check(KingTriggers.countsForHp(player,mob.getLocation(),120)==(mode==GameMode.SURVIVAL || mode==GameMode.ADVENTURE),"MM HP count mode "+mode);
                check(!KingTriggers.countsForHp(player,mob.getLocation(),119.9),"outside radius excluded "+mode);
            }
        } finally {
            triggers.clear();ref.set(saved);field(HwBossArena.class,"triggers").set(plugin,previous);
        }
        System.out.println("PASS: shelter/ordinal/async watchdog/cleanup/shutdown/MM HP modes "+checks+" checks");
    }
}
