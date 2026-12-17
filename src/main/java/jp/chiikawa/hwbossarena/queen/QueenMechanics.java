package jp.chiikawa.hwbossarena.queen;

import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import io.lumine.mythic.bukkit.MythicBukkit;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import jp.chiikawa.hwbossarena.HwBossArena;
import jp.chiikawa.hwbossarena.TrueDamage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

/** 女王下書きのjar側契約。HP単位、待機とシグナルはすべてメインスレッド。 */
public final class QueenMechanics implements Listener, CommandExecutor {
    public static final Set<String> MAGIC = Set.of("STAFF", "WAND", "GREATSTAFF", "TOME", "CATALYST", "OFF_CATALYST");
    private final HwBossArena plugin;
    private final QueenGimmicks gimmicks;
    private final QueenDisplays fx = new QueenDisplays();
    private final Function<Player, String> itemType;
    private final BiConsumer<Mob, String> signal;
    private UUID mirror;
    private float yaw;
    /** 11-09 鏡の耐久。0 になると break-seconds の間消え、戻ると満タンで張り直す */
    private double mirrorHp;
    private int mirrorBrokenUntil;
    private Cast cast;
    private jp.chiikawa.hwbossarena.Tuning mirrorTuning;
    private final java.util.Map<UUID,jp.chiikawa.hwbossarena.Tuning> marks=new java.util.HashMap<>();
    private boolean cleaning;
    private jp.chiikawa.hwbossarena.Tuning eclipseTuning;

    public QueenMechanics(HwBossArena plugin) {
        this(plugin, optionalItemType(), (mob, name) -> MythicBukkit.inst().getMobManager()
                .getActiveMob(mob.getUniqueId()).filter(active -> !active.isDead())
                .ifPresent(active -> active.signalMob(active.getEntity(), name)));
    }

    private QueenMechanics(HwBossArena plugin, Function<Player, String> itemType, BiConsumer<Mob, String> signal) {
        this.plugin = plugin;
        this.gimmicks = new QueenGimmicks(plugin);
        this.itemType = itemType;
        this.signal = signal;
    }

    public void register() {
        for (String name : List.of("hwqueenmirror", "hwqueencast", "hwqueengimmick"))
            Objects.requireNonNull(plugin.getCommand(name), name).setExecutor(this);
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getPluginManager().registerEvents(gimmicks, plugin);
        Bukkit.getPluginManager().registerEvents(gimmicks.erosion, plugin);
        Bukkit.getPluginManager().registerEvents(gimmicks.moon, plugin);
        Bukkit.getPluginManager().registerEvents(gimmicks.moonFire.stuck, plugin);
        Bukkit.getPluginManager().registerEvents(gimmicks.blackHoles, plugin);
        Bukkit.getPluginManager().registerEvents(gimmicks.moonfall, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            gimmicks.tick();
            fx.tick(Bukkit.getCurrentTick());
            if(cast!=null) {
                Mob mob=queen(cast.id);
                if(mob!=null && current(mob)) {
                    int age=Bukkit.getCurrentTick()-cast.started;
                    fx.ring("cast/4","purple",mob.getLocation(),4);fx.ring("cast/8","purple",mob.getLocation(),8);
                    fx.put("cast/sigil","hwq_sigil_purple",QueenDisplays.ground(mob.getLocation()).add(0,.15,0),8,1,8,age*.035);
                    if(age%10==0) {
                        QueenParticles.rotatingRing(mob.getLocation(),3,.2,org.bukkit.Particle.SOUL_FIRE_FLAME,4,age*.035,1);
                    }
                }
                else cancelCast();
            }
        }, 1, 1);
    }

    /** MythicLib NBTItem.getType() は MMOITEMS_ITEM_TYPE。任意依存はクラスローダー越しに読む。 */
    public static Function<Player, String> optionalItemType() {
        var mmo = Bukkit.getPluginManager().getPlugin("MMOItems");
        if (mmo == null || !mmo.isEnabled()) return player -> null;
        try {
            Class<?> nbt = mmo.getClass().getClassLoader().loadClass("io.lumine.mythic.lib.api.item.NBTItem");
            Method get = nbt.getMethod("get", ItemStack.class), type = nbt.getMethod("getType");
            return player -> {
                ItemStack hand = player.getInventory().getItemInMainHand();
                if (hand == null || hand.getType().isAir()) return null;
                try { return (String) type.invoke(get.invoke(null, hand)); }
                catch (ReflectiveOperationException | LinkageError e) { return null; }
            };
        } catch (ReflectiveOperationException | LinkageError e) { return player -> null; }
    }

    private Mob queen(UUID id) {
        Entity entity = plugin.bossEntity(plugin.boss("queen"), id);
        return entity instanceof Mob mob && mob.isValid() && !mob.isDead() && mob.getHealth() > 0 ? mob : null;
    }

    private boolean current(Entity entity) {
        return plugin.fight().active() && plugin.controller().boss() != null
                && plugin.controller().boss().id().equals("queen")
                && entity.getUniqueId().equals(plugin.fight().kingId()) && queen(entity.getUniqueId()) != null;
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player) return true;
        if (command.getName().equals("hwqueenmirror") && args.length == 1 && args[0].equalsIgnoreCase("off")) {
            mirror = null; fx.remove("mirror");
            return true;
        }
        if (args.length < 2) return false;
        UUID id;
        try { id = UUID.fromString(args[1]); } catch (IllegalArgumentException e) { return false; }
        Mob mob = queen(id);
        if (mob == null || !current(mob) || cleaning) return true;
        if (command.getName().equals("hwqueengimmick") && args[0].startsWith("fx")) {
            try {gimmicks.visual(args[0],mob,java.util.Arrays.copyOfRange(args,2,args.length));}
            catch(IllegalArgumentException e) {return false;}
            return true;
        }
        if (command.getName().equals("hwqueengimmick") && args.length == 3
                && (args[0].equals("curse") || args[0].equals("curseclear"))) {
            try {
                Player player = Bukkit.getPlayer(UUID.fromString(args[2]));
                if (player != null) { gimmicks.start(mob); gimmicks.curse(player, args[0].equals("curseclear")); }
            } catch (IllegalArgumentException e) { return false; }
            return true;
        }
        if (args.length != 2) return false;
        if (command.getName().equals("hwqueengimmick")) {
            gimmicks.command(args[0].toLowerCase(java.util.Locale.ROOT), mob);
            return true;
        }
        if (command.getName().equals("hwqueenmirror") && args[0].equalsIgnoreCase("on")) {
            if (!id.equals(mirror)) { mirror = id; mirrorTuning=plugin.tuning(); yaw = mob.getLocation().getYaw(); mirrorHp = mirrorMax(); mirrorBrokenUntil = 0; }
            return true;
        }
        if (command.getName().equals("hwqueencast") && args[0].equalsIgnoreCase("start")) {
            if (cast != null || gimmicks.big()) return true; // 重複開始で期限や累積をリセットしない。
            Cast run = new Cast(id, mob.getAttribute(Attribute.MAX_HEALTH).getValue() * plugin.tuning().d("queen.cast.break-ratio"), Bukkit.getCurrentTick(), plugin.tuning());
            cast = run;
            run.task = Bukkit.getScheduler().runTaskLater(plugin, () -> finish(run, "HWQ_ECLIPSE"), run.tuning.i("queen.cast.ticks"));
            return true;
        }
        return false;
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void onMoonfallProtection(EntityDamageEvent event) {
        if(gimmicks.moonfallActive() && current(event.getEntity()))event.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST)
    public void onMoonfallFinalProtection(EntityDamageEvent event) {onMoonfallProtection(event);}

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamageScale(EntityDamageByEntityEvent event) {
        if (!current(event.getEntity())) return;
        Player player = attacker(event);
        if (gimmicks.shielded() || gimmicks.moonfallActive()) { event.setCancelled(true); return; }
        // 11-06: 女王が受けるダメージ全体の倍率（damage-taken-scale・reload 対象）
        double taken = plugin.tuning().d("queen.damage-taken-scale");
        if (player == null) { event.setDamage(event.getDamage() * taken); return; }
        {
            double factor = gimmicks.multiplier(MAGIC.contains(type(player))) * taken;
            if (directMelee(event)) factor *= gimmicks.pressure.meleeMultiplier();
            // 11-07 偏りの耐性。魔法＝魔法系の武器で唱えた MM の技（同じ tick の MythicDamageEvent で印を付ける）
            boolean magic = magicHit(event);
            // 11-07 月が壊れている間は被ダメージ broken-damage-taken 倍・偏りの耐性なし（その間の打撃は耐性の窓にも数えない）
            boolean broken = gimmicks.moonDown();
            if (broken) factor *= gimmicks.n("moon.broken-damage-taken", 2.0);
            double before = event.getDamage() * factor, resist = broken ? 0 : gimmicks.resist.resistance(magic);
            event.setDamage(before * (1 - resist));
            pendingResist = new PendingResist(event, magic, before, before * resist, !broken);
            Bukkit.getConsoleSender().sendMessage("HWCAST|MoonScale@" + event.getEntity().getUniqueId()
                    + "|factor=" + factor + "|damage=" + event.getDamage() + "|kind=" + (magic ? "magic" : "physical")
                    + "|resist=" + resist);
        }
    }

    private static boolean directMelee(EntityDamageByEntityEvent event) {
        return event.getDamager() instanceof Player
                && (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                    || event.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK);
    }

    private record PendingResist(EntityDamageByEntityEvent event, boolean magic, double before, double reduced, boolean window) {}
    private PendingResist pendingResist;
    private UUID magicTarget;
    private int magicTick = -1;

    private boolean magicHit(EntityDamageByEntityEvent event) {
        boolean hit = magicTarget != null && magicTick == Bukkit.getCurrentTick()
                && magicTarget.equals(event.getEntity().getUniqueId());
        magicTarget = null;
        return hit;
    }

    /** プレイヤーが魔法系の武器で唱えた MM の技が女王に当たる直前に印を付ける。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMagicMark(io.lumine.mythic.bukkit.events.MythicDamageEvent event) {
        if (event.getCaster() == null || event.getCaster().getEntity() == null || event.getTarget() == null) return;
        if (!(event.getCaster().getEntity().getBukkitEntity() instanceof Player player)) return;
        Entity target = event.getTarget().getBukkitEntity();
        if (target == null || !current(target) || !MAGIC.contains(type(player))) return;
        magicTarget = target.getUniqueId(); magicTick = Bukkit.getCurrentTick();
    }

    /** 取り消されずに通った打撃だけを耐性の計算と記録に入れる。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onResistCommit(EntityDamageByEntityEvent event) {
        PendingResist pending = pendingResist;
        if (pending == null || pending.event() != event) return;
        pendingResist = null;
        gimmicks.resist.record(pending.magic(), pending.before(), pending.reduced(), pending.window());
    }

    /** 本人による近接のみ。鏡や結界で取り消された打撃・投射物・技は数えない。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMelee(EntityDamageByEntityEvent event) {
        if (current(event.getEntity()) && event.getDamager() instanceof Player player
                && (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                    || event.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK)) {
            gimmicks.start((Mob)event.getEntity());
            gimmicks.melee(player);
            gimmicks.pressure.melee(Math.min(event.getFinalDamage(), event.getEntity() instanceof Mob m ? m.getHealth() : 0));
        }
    }

    /** Java指定値の難易度補正だけを早期に戻し、後段の防具・他プラグインの軽減を保持する。 */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerBaseDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && fromQueen(event)) {
            Double amount = gimmicks.intendedDamage(player);
            if (amount != null) event.setDamage(amount);
        }
    }

    /** MMはHIGHで実ダメージを実行するため、先にスキルの元威力を書き換える。 */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onEclipseDamage(io.lumine.mythic.bukkit.events.MythicDamageEvent event) {
        if (!current(event.getCaster().getEntity().getBukkitEntity())) return;
        if (eclipseTuning == null) { event.setDamage(event.getDamage() * gimmicks.damageScale()); return; }
        if (event.getTarget().getBukkitEntity() instanceof Player player)
            event.setDamage(gimmicks.erosion.originalMax(player)
                    * eclipseTuning.d("bosses.queen.gimmicks.eclipse.max-health-ratio"));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && fromQueen(event)) {
            event.setDamage(gimmicks.incoming(player, event.getDamage()));
            veteranTrue(player);
        }
    }

    /** 11-12 熟練補正の定数の確定ダメージ。女王の攻撃が当たるたびに、同じ tick に 1 回だけ、次の tick で足す。 */
    private final java.util.Map<UUID, Integer> veteranTick = new java.util.HashMap<>();
    private void veteranTrue(Player player) {
        double flat = gimmicks.veteranFlat();
        if (!(flat > 0)) return;
        int now = Bukkit.getCurrentTick();
        Integer last = veteranTick.put(player.getUniqueId(), now);
        if (last != null && last == now) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || player.isDead()) return;
            String previous = plugin.fight().source();
            plugin.fight().setSource("veteran");
            try { plugin.fight().trueDamage().quiet(player, flat); }
            finally { plugin.fight().setSource(previous); }
        });
    }

    /** 本人・投射物・間接DamageSourceで同じ女王帰属を使う。 */
    private boolean fromQueen(EntityDamageEvent event) {
        if (!plugin.fight().active() || plugin.controller().boss() == null
                || !plugin.controller().boss().id().equals("queen")) return false;
        Entity source = event.getDamageSource() == null ? null : event.getDamageSource().getCausingEntity();
        boolean fromQueen = source != null && current(source);
        if (event instanceof EntityDamageByEntityEvent by) {
            source = by.getDamager();
            if (source instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) source = shooter;
            fromQueen |= source != null && current(source);
        }
        return fromQueen;
    }

    private String type(Player player) {
        String type = itemType.apply(player);
        return type == null ? "" : type;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMirrorDamage(EntityDamageByEntityEvent event) {
        if (mirror == null || !mirror.equals(event.getEntity().getUniqueId()) || !current(event.getEntity())) return;
        Player player = attacker(event);
        if (player == null || !player.getWorld().equals(event.getEntity().getWorld())) return;
        Location at = event.getEntity().getLocation(), from = player.getLocation();
        if (mirrorBroken()) return;
        if (!inFront(yaw, from.getX() - at.getX(), from.getZ() - at.getZ(), mirrorTuning.d("queen.mirror.half-angle"))) return;
        double reflected = event.getDamage() * mirrorTuning.d("queen.mirror.reflect");
        event.setCancelled(true);
        plugin.fight().trueDamage().trueDamage(player, gimmicks.incoming(player, reflected), "mirror");
        // 11-09 反射した攻撃の分だけ鏡が削れる（補正後の与ダメージ）
        mirrorHp -= event.getDamage();
        if (mirrorHp <= 0) breakMirror(event.getEntity());
    }

    private double mirrorMax() { return Math.max(1, mirrorTuning == null ? 300 : mirrorTuning.d("queen.mirror.hp")); }
    private boolean mirrorBroken() { return mirrorBrokenUntil != 0 && Bukkit.getCurrentTick() < mirrorBrokenUntil; }
    private void breakMirror(Entity queen) {
        int seconds = (int) Math.round(mirrorTuning.d("queen.mirror.break-seconds"));
        mirrorHp = 0; mirrorBrokenUntil = Bukkit.getCurrentTick() + Math.max(1, seconds * 20);
        fx.remove("mirror");
        jp.chiikawa.hwbossarena.ConsoleLog.emit("HWCAST|MirrorBreak@" + queen.getUniqueId() + "|seconds=" + seconds);
        for (Player p : queen.getWorld().getPlayers()) {
            plugin.text(p, "&b&l鏡が割れた！ &7（" + seconds + " 秒後に張り直される）");
            p.playSound(queen.getLocation(), "block.glass.break", org.bukkit.SoundCategory.HOSTILE, 2, .8f);
        }
    }

    /** ±60度を含む。真上・同じ水平座標も正面として扱う。 */
    private static boolean inFront(float facing, double dx, double dz) {return inFront(facing,dx,dz,60);}
    private static boolean inFront(float facing, double dx, double dz, double angle) {
        if (dx == 0 && dz == 0) return true;
        double desired = Math.toDegrees(Math.atan2(-dx, dz));
        return Math.abs(delta(desired - facing)) <= angle + 1e-9;
    }

    private static double delta(double degrees) { return ((degrees % 360) + 540) % 360 - 180; }

    /** AIの途中のyawを再読込せず、前tickの確定yawから1.5度だけ進める。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTickEnd(ServerTickEndEvent event) {
        gimmicks.tickCounters();
        if (mirror == null || gimmicks.moonfallActive()) return;
        Mob mob = queen(mirror);
        if (mob == null || !current(mob)) { mirror = null; fx.remove("mirror"); return; }
        if (mirrorBrokenUntil != 0) {
            if (mirrorBroken()) { fx.remove("mirror"); return; }
            mirrorBrokenUntil = 0; mirrorHp = mirrorMax(); yaw = mob.getLocation().getYaw();
            jp.chiikawa.hwbossarena.ConsoleLog.emit("HWCAST|MirrorRestore@" + mob.getUniqueId());
            for (Player p : mob.getWorld().getPlayers()) plugin.text(p, "&b鏡が張り直された");
        }
        mirrorHp = Math.min(mirrorMax(), mirrorHp + mirrorTuning.d("queen.mirror.regen-per-second") / 20.0);
        Player target = mob.getTarget() instanceof Player p && eligible(p, mob) ? p : null;
        if (target == null) {
            double best = Double.POSITIVE_INFINITY;
            for (Player candidate : plugin.fight().seenPlayers()) if (eligible(candidate, mob)) {
                double distance = candidate.getLocation().distanceSquared(mob.getLocation());
                if (distance < best) { best = distance; target = candidate; }
            }
        }
        Location at = mob.getLocation();
        // 11-09 杖の打撃で女王が一瞬で振り向いても、鏡の向きは毎tickの上限どおりにしか回さない
        Float staffYaw = gimmicks.staffYaw();
        // 11-09 よろけ中は鏡を回さない
        if (target != null && !gimmicks.stunned()) {
            Location to = target.getLocation();
            double dx = to.getX() - at.getX(), dz = to.getZ() - at.getZ();
            if (dx != 0 || dz != 0) {
                double difference = delta(Math.toDegrees(Math.atan2(-dx, dz)) - yaw);
                yaw = (float) delta(yaw + Math.max(-mirrorTuning.d("queen.mirror.turn-deg-per-tick"), Math.min(mirrorTuning.d("queen.mirror.turn-deg-per-tick"), difference)));
            }
        }
        if (staffYaw == null) mob.setRotation(yaw, at.getPitch());
        Location face=mob.getLocation();face.setYaw(yaw);face.setPitch(0);
        fx.put("mirror","hwq_mirror",face.clone().add(face.getDirection().multiply(1.8)).add(0,2,0),1,1,1,Math.toRadians(yaw));
    }

    private static boolean eligible(Player player, Mob mob) {
        return player.isOnline() && !player.isDead() && player.getHealth() > 0 && TrueDamage.playable(player)
                && player.getWorld().equals(mob.getWorld()) && !player.getScoreboardTags().contains("hwpot_hide");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCastDamage(EntityDamageEvent event) {
        Cast run = cast;
        if (run == null || run.resolved || !run.id.equals(event.getEntity().getUniqueId()) || !current(event.getEntity())) return;
        if (Bukkit.getCurrentTick() - run.started >= run.tuning.i("queen.cast.ticks")) return; // 期限tickは時間切れを優先。
        Mob mob = queen(run.id);
        double damage = Math.max(0, event.getFinalDamage());
        if (damage >= mob.getHealth()) { cancelCast(); return; } // 致死打で中断シグナルを出さない。
        run.damage += damage;
        if (run.damage >= run.threshold) {
            run.resolved = true;
            run.task.cancel();
            // MONITOR内でMMスキルを実行せず、適用・死亡処理後に再確認する。
            run.task = Bukkit.getScheduler().runTask(plugin, () -> finish(run, "HWQ_BROKEN"));
        }
    }

    private void finish(Cast run, String name) {
        if (cast != run || (name.equals("HWQ_ECLIPSE") && run.resolved)) return;
        cast = null; fx.clear("cast/"); // シグナルによる同期的なコマンド再入より先に消す。
        Mob mob = queen(run.id);
        if (mob != null && current(mob)) {
            if(name.equals("HWQ_ECLIPSE")) {
                QueenParticles.shockwave(mob.getLocation(),org.bukkit.Particle.DRAGON_BREATH,96,.95,.2);
                QueenParticles.shockwave(mob.getLocation(),org.bukkit.Particle.DRAGON_BREATH,96,.95,1.3);
                QueenParticles.flash(mob.getLocation().add(0,2,0));
                QueenParticles.dust(mob.getLocation().add(0,2,0),QueenParticles.PURPLE,24,14);
                for(Player player:mob.getWorld().getPlayers())
                    if(TrueDamage.playable(player) && player.getLocation().distanceSquared(mob.getLocation())<=192*192)
                        QueenParticles.flash(player.getLocation().add(0,1,0));
            }
            // MM Eclipse_Hit is synchronous: preserve ignorearmor and the existing queen multipliers.
            eclipseTuning = name.equals("HWQ_ECLIPSE") ? run.tuning : null;
            try { signal.accept(mob, name); }
            finally { eclipseTuning = null; }
        }
    }

    void interruptForMoonfall() {marks.clear();cancelCast();fx.cleanup();}

    private void cancelCast() {
        fx.clear("cast/");
        if (cast != null) { cast.task.cancel(); cast = null; }
    }

    @EventHandler public void onDeath(EntityDeathEvent event) { removed(event.getEntity()); }
    @EventHandler public void onRemove(EntityRemoveFromWorldEvent event) { removed(event.getEntity()); }
    private void removed(Entity entity) {
        if (entity.getUniqueId().equals(plugin.fight().kingId())) {gimmicks.cleanup();fx.cleanup();sweepDisplays();}
        if (entity.getUniqueId().equals(mirror)) mirror = null;
        if (cast != null && cast.id.equals(entity.getUniqueId())) cancelCast();
    }

    public boolean casting() { return cast != null; }
    public boolean cleaning() { return cleaning; }

    /** release/wipe/disableから呼ぶ。MM側cleanupがendを再入しても一度だけ。 */
    public void cleanup(boolean notify) {
        marks.clear(); gimmicks.cleanup(); fx.cleanup();
        if (!plugin.isEnabled()) gimmicks.moonFire.shutdown();
        sweepDisplays();
        mirror = null;
        cancelCast();
        if (!notify || cleaning || plugin.controller().boss() == null || !plugin.controller().boss().id().equals("queen")) return;
        Mob mob = queen(plugin.fight().kingId());
        if (mob == null) return;
        cleaning = true;
        try { signal.accept(mob, "HWQ_CLEANUP"); }
        finally { cleaning = false; }
    }

    private void sweepDisplays() {
        // 実体の技表示だけを全ワールドから除去。release / wipe / onDisable 共通。
        var worlds = Bukkit.getWorlds();
        if (worlds != null) for (var world : worlds)
            for (var display : world.getEntitiesByClass(org.bukkit.entity.Entity.class))
                if (display.getScoreboardTags().contains("hwq_fx") && !display.getScoreboardTags().contains("hwq_lance_stuck")) display.remove();
    }

    public void mark(Mob mob, Player target, boolean start) {
        if(!current(mob) || gimmicks.moonfallActive())return;
        if(start) {marks.put(target.getUniqueId(),plugin.tuning());return;}
        var snapshot=marks.remove(target.getUniqueId());if(snapshot==null)snapshot=plugin.tuning();
        var t=snapshot;
        plugin.withTuning(t,()-> {
            double radius=t.d("queen.mark.radius");
            var players=mob.getWorld().getPlayers().stream().filter(p->p.isOnline() && !p.isDead() && p.getHealth()>0 && TrueDamage.playable(p)
                && p.getLocation().distanceSquared(target.getLocation())<=radius*radius).toList();
            double amount=Math.round((t.d("queen.mark.base")+t.d("queen.mark.per-player")*Math.max(0,players.size()-1))*100)/100.0;
            for(Player p:players)gimmicks.damageWithBonus(p,amount,"mark.true-bonus",3);
            return null;
        });
    }
    private static Player attacker(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Projectile projectile) return projectile.getShooter() instanceof Player p ? p : null;
        return damager instanceof Player p ? p : null;
    }

    private static final class Cast {
        final jp.chiikawa.hwbossarena.Tuning tuning;
        final UUID id;
        final double threshold;
        final int started;
        double damage;
        boolean resolved;
        BukkitTask task;
        Cast(UUID id, double threshold, int started, jp.chiikawa.hwbossarena.Tuning tuning) { this.tuning=tuning; this.id = id; this.threshold = threshold; this.started = started; }
    }
}
