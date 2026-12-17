package jp.chiikawa.hwbossarena.king;

import io.lumine.mythic.bukkit.MythicBukkit;
import jp.chiikawa.hwbossarena.*;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import java.util.*;

/** Consume HP stages at dispatch; acknowledgements only cancel the unlock watchdog. */
public final class KingTriggers implements Listener, CommandExecutor {
    private final HwBossArena plugin;
    private final Map<UUID,Set<Integer>> shelters=new HashMap<>();
    private final Map<UUID,org.bukkit.scheduler.BukkitTask> pending=new HashMap<>();
    private final java.util.function.BiConsumer<Entity,String> signals;
    public KingTriggers(HwBossArena plugin) {this(plugin, KingTriggers::signal);}
    KingTriggers(HwBossArena plugin, java.util.function.BiConsumer<Entity,String> signals) {this.plugin=plugin;this.signals=signals;}
    public void register() {Bukkit.getPluginManager().registerEvents(this,plugin);Objects.requireNonNull(plugin.getCommand("hwbosstuning")).setExecutor(this);}
    public static void signal(Entity mob,String name) {
        MythicBukkit.inst().getMobManager().getActiveMob(mob.getUniqueId()).filter(a->!a.isDead()).ifPresent(a->a.signalMob(a.getEntity(),name));
    }
    public void shelterStarted(UUID id) {
        var task=pending.remove(id);if(task!=null)task.cancel();
    }
    public void endShelter(UUID id) {
        if(id==null)return;
        shelterStarted(id);
        Entity mob=Bukkit.getEntity(id);
        if(mob!=null && mob.isValid() && !mob.isDead()) signals.accept(mob,"HW_TUNING_SHELTER_END");
    }
    void checkShelters(LivingEntity mob,double ratio,boolean ready) {
        UUID id=mob.getUniqueId();
        if(!ready || pending.containsKey(id))return;
        List<Double> thresholds=plugin.tuning().dl("king.shelter.thresholds");
        Set<Integer> used=shelters.computeIfAbsent(id,k->new HashSet<>());
        for(int stage=0;stage<thresholds.size();stage++) if(ratio<thresholds.get(stage) && used.add(stage)) {
            // Install before dispatch: MM can acknowledge immediately or in a later tick.
            pending.put(id,Bukkit.getScheduler().runTaskLater(plugin,()->endShelter(id),40L));
            signals.accept(mob,"HW_TUNING_SHELTER");
            break;
        }
    }
    static boolean countsForHp(Player player,Location center,double radius) {
        // MM 5.13.0 PlayersInRadiusCondition: creative excluded, ignoreSpectator defaults true.
        return player.getGameMode()!=GameMode.CREATIVE && player.getGameMode()!=GameMode.SPECTATOR
                && player.getWorld().equals(center.getWorld()) && player.getLocation().distanceSquared(center)<=radius*radius;
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void damaged(EntityDamageEvent event) {
        if(!(event.getEntity() instanceof LivingEntity mob) || !mob.getUniqueId().equals(plugin.fight().kingId()))return;
        Bukkit.getScheduler().runTask(plugin,()->check(mob));
    }
    public void check(LivingEntity mob) {
        if(!mob.isValid() || mob.isDead() || !plugin.fight().active() || !mob.getUniqueId().equals(plugin.fight().kingId()))return;
        var active=MythicBukkit.inst().getMobManager().getActiveMob(mob.getUniqueId()).orElse(null);if(active==null)return;
        var def=plugin.controller().boss();if(def==null)return;
        var t=plugin.tuning();String id=def.id();double ratio=mob.getHealth()/mob.getAttribute(Attribute.MAX_HEALTH).getValue();
        int phase=active.getVariables().getInt("hw_ph");
        List<Double> phases=t.dl(id+".phases");
        if(phase>=1 && phase<=2 && ratio<phases.get(phase-1)) signal(mob,"HW_TUNING_P"+(phase+1));
        if(id.equals("king"))checkShelters(mob,ratio,active.getVariables().getInt("hw_shelter")!=1 && active.getVariables().getInt("hw_hide")==0);
    }
    @EventHandler public void died(EntityDeathEvent event) {UUID id=event.getEntity().getUniqueId();shelters.remove(id);shelterStarted(id);}
    public void clear() {
        Set<UUID> ids=new HashSet<>(pending.keySet());
        ids.addAll(shelters.keySet());
        if(plugin.fight().kingId()!=null)ids.add(plugin.fight().kingId());
        ids.forEach(this::endShelter);
        shelters.clear();
    }

    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args) {
        if(sender instanceof Player)return true;
        if(args.length<3)return false;
        try {
            var def=plugin.boss(args[1]);if(def==null)return false;
            Entity e=plugin.bossEntity(def,UUID.fromString(args[2]));if(!(e instanceof LivingEntity mob) || mob.isDead())return true;
            switch(args[0]) {
                case "shelterwait" -> {
                    var active=MythicBukkit.inst().getMobManager().getActiveMob(mob.getUniqueId()).orElse(null);
                    if(active!=null) {
                        active.getVariables().putInt("hw_shelter_timeout",(int)Math.min(Integer.MAX_VALUE,ShelterSkill.durationTicks(plugin.tuning())+40));
                    }
                }
                case "hp" -> {
                    var t=plugin.tuning();double radius=t.d(def.id()+".hp.count-radius");
                    List<Player> counted=mob.getWorld().getPlayers().stream().filter(p->countsForHp(p,mob.getLocation(),radius)).map(p->(Player)p).toList();
                    long n=counted.size();
                    List<Double> hp=t.dl(def.id()+".hp.by-players");double value=hp.get((int)Math.max(0,Math.min(hp.size(),n)-1));
                    // 11-12 熟練補正（設定のあるボスだけ。いまは女王）
                    value=Math.round(value*jp.chiikawa.hwbossarena.Veteran.apply(plugin,def.id(),def.shortName(),mob.getUniqueId(),counted));
                    mob.getAttribute(Attribute.MAX_HEALTH).setBaseValue(value);mob.setHealth(value);
                }
                case "autopick" -> AutoPick.pick(plugin,mob);
                case "wait" -> {if(args.length!=4)return false;AutoPick.waitFor(plugin,mob,args[3]);}
                case "markstart", "mark" -> {
                    if(args.length!=4 || !(mob instanceof Mob queen))return false;
                    Player p=Bukkit.getPlayer(UUID.fromString(args[3]));if(p!=null)plugin.queen().mark(queen,p,args[0].equals("markstart"));
                }
                default -> {return false;}
            }
            return true;
        } catch(IllegalArgumentException e) {return false;}
    }
}
