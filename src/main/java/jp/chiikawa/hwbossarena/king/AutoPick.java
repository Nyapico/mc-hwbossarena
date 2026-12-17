package jp.chiikawa.hwbossarena.king;
import jp.chiikawa.hwbossarena.*;
import io.lumine.mythic.bukkit.MythicBukkit;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
public final class AutoPick {
    private AutoPick() {}
    public static String choose(Map<String,Object> weights,double random) {
        double total=weights.values().stream().mapToDouble(v->((Number)v).doubleValue()).sum();
        double pick=random*total;
        for(var e:weights.entrySet()) {pick-=((Number)e.getValue()).doubleValue();if(pick<0)return e.getKey();}
        return null;
    }
    public static void pick(HwBossArena plugin,LivingEntity mob) {
        String skill=choose(plugin.tuning().map("king.autopick.weights"),ThreadLocalRandom.current().nextDouble());
        if(skill!=null)MythicBukkit.inst().getAPIHelper().castSkill(mob,"HW_KingAuto_"+skill);
    }
    public static void waitFor(HwBossArena plugin,LivingEntity mob,String skill) {
        var t=plugin.tuning();if(t.get("king.autopick.wait-ticks."+skill)==null)return;
        var fight=plugin.fight().kingId();
        // MM has already accepted the skill and set its cooldown flag. Duration is captured here.
        Bukkit.getScheduler().runTaskLater(plugin,()-> {
            if(mob.isValid() && !mob.isDead() && Objects.equals(fight,plugin.fight().kingId()))
                MythicBukkit.inst().getMobManager().getActiveMob(mob.getUniqueId()).ifPresent(a->a.getVariables().putInt("hw_cd_"+(skill.startsWith("Chain")?"Chain":skill),0));
        },t.i("king.autopick.wait-ticks."+skill));
    }
}
