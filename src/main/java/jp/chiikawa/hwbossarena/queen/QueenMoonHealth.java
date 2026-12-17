package jp.chiikawa.hwbossarena.queen;

import io.lumine.mythic.bukkit.MythicBukkit;
import java.util.*;
import java.util.UUID;
import jp.chiikawa.hwbossarena.HwBossArena;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.boss.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.*;

/** 月の実体は戦闘UUIDに属する。MONITORで実ダメージを記録し、砕ける処理は次tickに行う。 */
final class QueenMoonHealth implements Listener {
    static final NamespacedKey OWNER = new NamespacedKey("halloweenloot", "damage_owner");
    private final HwBossArena plugin;
    private final QueenGimmicks skills;
    private final boolean simulated;
    private LivingEntity hitbox;
    private Mob queen;
    private BossBar bar, queenBar;
    private final Set<UUID> refresh = new HashSet<>();
    private boolean refreshAll;
    private double bossMax, max, health;
    private int respawnAt, warningAt;
    /** 11-07 この戦闘で砕かれた回数。次の月の体力が hp-ratio-per-break ずつ増える。 */
    private int breaks;
    private boolean warned;

    QueenMoonHealth(HwBossArena plugin, QueenGimmicks skills, boolean simulated) {
        this.plugin=plugin; this.skills=skills; this.simulated=simulated;
    }
    void start(Mob boss) {
        cleanup(); queen=boss; bossMax=boss.getAttribute(Attribute.MAX_HEALTH).getValue();
        if (!simulated) {
            queenBar=Bukkit.createBossBar(skills.queenBarTitle(), BarColor.PURPLE, BarStyle.SEGMENTED_12);
            bar=Bukkit.createBossBar("☾ 月", BarColor.PURPLE, BarStyle.SOLID);
        }
        spawn();
    }
    boolean up() { return health > 0 && respawnAt == 0; }
    double max() { return max; }
    double health() { return health; }
    private void log(String name,String details) {
        Bukkit.getConsoleSender().sendMessage("HWCAST|"+name+"@"+queen.getUniqueId()+"|"+details+"|tick="+Bukkit.getCurrentTick());
    }
    private void spawn() {
        double ratio=plugin.tuning().d("bosses.queen.gimmicks.moon.hp-ratio")+breaks*plugin.tuning().d("bosses.queen.gimmicks.moon.hp-ratio-per-break");
        max=bossMax*Math.min(1,ratio); health=max; respawnAt=0; warned=false;
        if (!simulated) {
            try {
                // size=8の幅/高さ4.16。mobの足元を下げ、当たり判定の中心を月の中心へ。
                hitbox=(LivingEntity)MythicBukkit.inst().getAPIHelper().spawnMythicMob("HW_QueenMoon",skills.moonOrigin().subtract(0,2.08,0));
            } catch (Exception e) { throw new IllegalStateException("HW_QueenMoon spawn",e); }
            if (hitbox instanceof Slime slime) slime.setSize(8);
            hitbox.setGravity(false); hitbox.setSilent(true); hitbox.setCollidable(true);
            hitbox.customName(null); hitbox.setCustomNameVisible(false); hitbox.setAI(false); hitbox.setRemoveWhenFarAway(false); hitbox.setPersistent(true);
            hitbox.getAttribute(Attribute.MAX_HEALTH).setBaseValue(max); hitbox.setHealth(max);
            hitbox.getAttribute(Attribute.KNOCKBACK_RESISTANCE).setBaseValue(1);
            hitbox.getAttribute(Attribute.ARMOR).setBaseValue(0);
            hitbox.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,PotionEffect.INFINITE_DURATION,0,false,false));
            hitbox.addScoreboardTag("hwq_fx"); hitbox.addScoreboardTag("hwq_moon_hitbox");
            hitbox.getPersistentDataContainer().set(OWNER,PersistentDataType.STRING,queen.getUniqueId().toString());
        }
        if (bar != null) { bar.setProgress(1); refreshAll=true; }
        log("MoonHP","spawn|max="+max+"|health="+health+"|entity="+(hitbox==null?"simulated":hitbox.getUniqueId()));
    }
    void breakNow() { if (up() && !skills.moonfallActive()) health=0; }
    void restoreForMoonfall() {if(hitbox!=null){hitbox.remove();hitbox=null;}spawn();skills.fireVariable("hw_moon_up",1);}
    void tick(int tick,List<Player> players) {
        if (queen == null) return;
        if (hitbox != null && hitbox.isValid() && up()) {
            // MMOItems/MMの遅延初期化が型のHealthへ戻す場合も、戦闘の月HPを正に保つ。
            var maximum=hitbox.getAttribute(Attribute.MAX_HEALTH);
            if (Math.abs(maximum.getBaseValue()-max)>1e-6) {maximum.setBaseValue(max);hitbox.setHealth(health);}
            // Collidable=falseは矢まで通過させるため有効のまま、位置を固定して押し出しを防ぐ。
            hitbox.setVelocity(new org.bukkit.util.Vector());
            var fixed=skills.moonOrigin().subtract(0,2.08,0);
            if (hitbox.getLocation().distanceSquared(fixed)>.0001) hitbox.teleport(fixed);
        }
        if (health <= 0 && respawnAt == 0) {
            int delay=(int)Math.round(plugin.tuning().d("bosses.queen.gimmicks.moon.respawn-seconds")*20);
            respawnAt=tick+delay; warningAt=respawnAt-100; breaks++;
            if (hitbox != null) {hitbox.remove();hitbox=null;}
            skills.moonBroken();
            QueenParticles.sphere(skills.moonOrigin(),Particle.END_ROD,48,.65);
            QueenParticles.dust(skills.moonOrigin(),QueenParticles.PURPLE,6,2);
            queen.getWorld().playSound(skills.moonOrigin(),Sound.BLOCK_GLASS_BREAK,3,.5f);
            for(Player player:players) player.sendMessage("§d月が砕けた！");
            log("MoonBreak","respawnTicks="+delay);
        }
        if (respawnAt != 0) {
            if (tick >= warningAt) {
                if (!warned) {warned=true;for(Player player:players) player.sendMessage("§5月が再び満ちる…");log("MoonRespawnWarning","remainingTicks="+(respawnAt-tick));}
                if (tick % 5 == 0) QueenParticles.gather(skills.moonOrigin(),Particle.SOUL_FIRE_FLAME,40,5,.28);
            }
            if (tick >= respawnAt) { spawn(); skills.moonRestored(); for(Player player:players) player.sendMessage("§5☾ 月が復活した！"); }
        }
        updateBars();
    }
    private final Map<org.bukkit.boss.BossBar, Object[]> sentBars = new IdentityHashMap<>();
    private void setBar(org.bukkit.boss.BossBar b, String title, double progress) {
        Object[] last = sentBars.computeIfAbsent(b, k -> new Object[]{null, -1.0});
        if (!title.equals(last[0])) { b.setTitle(title); last[0] = title; }
        if (Math.abs((double) last[1] - progress) > 0.002) { b.setProgress(progress); last[1] = progress; }
    }
    /** 女王を先に登録する。月の復活・再接続でも同じ経路を通す。 */
    void updateBars() {
        if (queenBar == null) return;
        // 11-08 変わったときだけ送る（毎 tick 書き換えると 1 人あたり毎秒 40 個のボスバー更新が飛んでいた）
        setBar(queenBar, skills.queenBarTitle(), Math.clamp(queen.getHealth()/queen.getAttribute(Attribute.MAX_HEALTH).getValue(),0,1));
        setBar(bar, "☾ 月" + skills.dawnLabel(), Math.clamp(health/max,0,1));
        // 観戦者も対象。月だけが見える状態を作らない。
        List<Player> viewers=queen.getWorld().getPlayers().stream().filter(Player::isOnline)
                .filter(p->p.getLocation().distanceSquared(queen.getLocation())<=192*192).toList();
        Set<Player> old=new HashSet<>(queenBar.getPlayers()); old.addAll(bar.getPlayers());
        for (Player p:old) if (!viewers.contains(p)) removeBars(p,"out-of-range");
        for (Player p:viewers) {
            boolean showMoon=up() && p.getLocation().distanceSquared(skills.moonOrigin())<=192*192;
            if (refreshAll || refresh.remove(p.getUniqueId()) || !queenBar.getPlayers().contains(p)
                    || (showMoon && !bar.getPlayers().contains(p))) {
                showBars(p,showMoon,refreshAll?"moon-spawn":"viewer-refresh");
            } else if (!showMoon && bar.getPlayers().contains(p)) {
                bar.removePlayer(p); audit(p,"moon-hidden","queen");
            }
        }
        refreshAll=false;
    }
    void refreshBars() { refreshAll=true; }
    void showBars(Player p, boolean showMoon, String reason) {
        queenBar.removePlayer(p); bar.removePlayer(p);
        queenBar.addPlayer(p);
        if (showMoon) bar.addPlayer(p);
        audit(p,reason,showMoon?"queen>moon":"queen");
    }
    private void removeBars(Player p,String reason) {
        if (queenBar == null) return;
        queenBar.removePlayer(p); bar.removePlayer(p);
        audit(p,reason,"none");
    }
    private void audit(Player p,String reason,String order) {
        log("BossBars","player="+p.getName()+"|reason="+reason+"|added="+order
                +"|queenPlayers="+queenBar.getPlayers().stream().map(Player::getName).toList()
                +"|moonPlayers="+bar.getPlayers().stream().map(Player::getName).toList());
    }
    private void refreshPlayer(Player p) {
        if (queenBar == null) return;
        removeBars(p,"player-transition"); refresh.add(p.getUniqueId());
    }
    @EventHandler(priority=EventPriority.MONITOR) public void join(PlayerJoinEvent e) { refreshPlayer(e.getPlayer()); }
    @EventHandler(priority=EventPriority.MONITOR) public void respawn(PlayerRespawnEvent e) { refreshPlayer(e.getPlayer()); }
    @EventHandler(priority=EventPriority.MONITOR) public void world(PlayerChangedWorldEvent e) { refreshPlayer(e.getPlayer()); }
    @EventHandler(priority=EventPriority.MONITOR) public void quit(PlayerQuitEvent e) {
        removeBars(e.getPlayer(),"quit"); refresh.remove(e.getPlayer().getUniqueId());
    }
    private boolean owns(Entity entity) { return hitbox != null && hitbox.getUniqueId().equals(entity.getUniqueId()); }
    static Player attacker(EntityDamageEvent event) {
        if (event.getDamageSource().getCausingEntity() instanceof Player p) return p;
        if (event instanceof EntityDamageByEntityEvent by) {
            if (by.getDamager() instanceof Player p) return p;
            if (by.getDamager() instanceof Projectile shot && shot.getShooter() instanceof Player p) return p;
        }
        return null;
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void protect(EntityDamageEvent event) {
        if (owns(event.getEntity()) && (skills.moonfallActive() || !up() || attacker(event)==null)) event.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void damage(EntityDamageEvent event) {
        if (!owns(event.getEntity()) || !up() || skills.moonfallActive()) return;
        Player player=attacker(event); if(player==null) return;
        credit(player,event.getFinalDamage());
    }
    /** HP単位で過剰ダメージを切り捨て、FightTracker既存保存単位（ハート）へ変換する。 */
    double credit(Player player,double damage) {
        if (skills.moonfallActive() || !up() || !Double.isFinite(damage) || damage<=0) return 0;
        double applied=Math.min(health,damage); health-=applied;
        plugin.fight().damage().merge(player.getUniqueId(),applied/2,Double::sum);
        log("MoonDamage", "player="+player.getName()+"|damage="+applied+"|health="+health+"|max="+max+"|factor=1.0");
        return applied;
    }
    @EventHandler(ignoreCancelled=true) public void split(SlimeSplitEvent event) { if(owns(event.getEntity())) event.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void heal(EntityRegainHealthEvent event) { if(owns(event.getEntity())) event.setCancelled(true); }
    @EventHandler public void death(EntityDeathEvent event) {if(owns(event.getEntity())) {event.getDrops().clear();event.setDroppedExp(0);}}
    void cleanup() {
        if(hitbox!=null) {hitbox.remove();hitbox=null;}
        if(queenBar!=null) {
            Set<Player> viewers=new HashSet<>(queenBar.getPlayers()); viewers.addAll(bar.getPlayers());
            queenBar.removeAll(); bar.removeAll();
            for(Player p:viewers) audit(p,"cleanup","none");
            queenBar.setVisible(false); queenBar=null; sentBars.clear();
        }
        if(bar!=null) {bar.removeAll();bar.setVisible(false);bar=null;}
        refresh.clear(); refreshAll=false;
        queen=null; health=max=bossMax=0; respawnAt=warningAt=0; warned=false; breaks=0;
    }
}
