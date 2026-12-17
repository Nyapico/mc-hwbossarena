package jp.chiikawa.hwbossarena.queen;

import io.lumine.mythic.bukkit.MythicBukkit;
import io.lumine.mythic.core.mobs.ActiveMob;
import java.util.*;
import jp.chiikawa.hwbossarena.HwBossArena;
import jp.chiikawa.hwbossarena.TrueDamage;
import jp.chiikawa.hwbossarena.Tuning;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.Listener;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.util.Vector;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** 女王専用の7ギミック。単一tickループを戦闘UUIDに所有させる。 */
public final class QueenGimmicks implements Listener {
    private final HwBossArena plugin;
    private final QueenDisplays fx = new QueenDisplays();
    private final QueenCounters counters;
    final QueenPressure pressure;
    final QueenResist resist;
    final QueenErosion erosion;
    final QueenMoonHealth moon;
    final QueenMoonFire moonFire;
    final QueenMoonAttacks moonAttacks;
    final QueenBlackHoles blackHoles;
    final QueenMoonfall moonfall;
    final QueenRoundTwo roundTwo;
    final QueenJudgement judgement;
    private boolean moonfallAI;
    private int pullReady, queenCastAt, queenMarkAt;
    private final Map<UUID, Double> intendedDamage = new HashMap<>();
    private final Map<UUID, Boolean> acceptedDamage = new HashMap<>();
    private final Map<UUID, Player> pullTargets = new HashMap<>();
    private int pullEnd;
    private record BlinkWave(Location center,int impact) {}
    private final List<BlinkWave> blinkWaves=new ArrayList<>();
    private static final String[] MODEL_COLORS = {"red", "blue", "green", "yellow"};
    private final Map<String, jp.chiikawa.hwbossarena.Tuning> snapshots=new HashMap<>();
    private final java.util.function.ToIntFunction<String> readVariable;
    private final java.util.function.ObjIntConsumer<String> writeVariable;
    private UUID id;
    private Mob mob;
    private boolean full = true, previousInvulnerable, previousAI, sandOwned;
    private int moonDeadline, healAt, moonMagicAt, sandAt, sandEnd, freezeEnd, shardEnd, vulnerableEnd, stunEnd;
    private int delivered;
    private int phase = 1, clockAt, returnAt, starAt, colorAt;
    private int clockStart, clockEnd, clockHits, starStart, starEnd, starProgress, colorEnd;
    private double clockAngle, clockDirection, colorRotation;
    private boolean colorPreviousAI;
    private final List<ItemDisplay> stars = new ArrayList<>();
    private final Map<UUID, Integer> starInside = new HashMap<>(), colors = new LinkedHashMap<>();
    private final Map<UUID, Integer> clockHitAt = new HashMap<>();
    private ReturnOrb returning;
    private static final class ReturnOrb {
        final Player target;
        final ItemDisplay display;
        final Interaction hitbox;
        final int deadline;
        Vector direction;
        boolean reflected;
        Player reflector;
        ReturnOrb(Player target, ItemDisplay display, Interaction hitbox, int deadline, Vector direction) {
            this.target = target; this.display = display; this.hitbox = hitbox;
            this.deadline = deadline; this.direction = direction;
        }
    }
    private final List<MoonRain> moonRains = new ArrayList<>();
    private record MoonRain(Location floor, int impact, int end, String key, Tuning tuning, double top) {}
    private final List<DarkOrb> darkOrbs = new ArrayList<>();
    private final Map<UUID,Player> moonDarkened = new HashMap<>();
    private static final class DarkOrb {
        final Player target;
        final ItemDisplay display;
        final String key;
        final int born, launch, expires;
        final Tuning tuning;
        Vector direction;
        DarkOrb(Player target, ItemDisplay display, String key, int born, int expires, Tuning tuning, Vector direction) {
            this.target=target; this.display=display; this.key=key; this.born=born;this.launch=born+10;
            this.expires=expires+10; this.tuning=tuning; this.direction=direction;
        }
    }
    private static final Color PURPLE = Color.fromRGB(180, 128, 255);
    private static final String[] COLOR_NAME = {"§c赤", "§9青", "§a緑", "§e黄"};
    private final Set<Integer> phases = new HashSet<>();
    private final Deque<Integer> pending = new ArrayDeque<>();
    private final List<Location> rings = new ArrayList<>();
    private final Map<UUID, Location> frozen = new HashMap<>();
    private final List<Shard> shards = new ArrayList<>();
    private final List<Orb> orbs = new ArrayList<>();
    // 付与前の鈍化を保存し、残り時間を差し引いて復元。別の強い効果は消さない。
    private final Map<UUID, SavedSlow> slow = new HashMap<>();
    private record SavedSlow(Player player, PotionEffect previous, int savedAt, int amplifier) {}
    private static final class Shard {
        final ItemDisplay display;
        Location floor;
        Player carrier;
        Shard(ItemDisplay display, Location floor) { this.display = display; this.floor = floor; }
    }
    private static final class Orb {
        final Player target;
        final ItemDisplay display;
        int fireAt, expires;
        Orb(Player target, ItemDisplay display, int fireAt, int expires) {
            this.target = target; this.display = display; this.fireAt = fireAt; this.expires = expires;
        }
    }

    public QueenGimmicks(HwBossArena plugin) { this(plugin, null, null); }
    QueenGimmicks(HwBossArena plugin, java.util.function.ToIntFunction<String> readVariable,
                  java.util.function.ObjIntConsumer<String> writeVariable) {
        this.readVariable = readVariable; this.writeVariable = writeVariable;
        this.plugin = plugin;
        this.counters = new QueenCounters(plugin, this);
        this.pressure = new QueenPressure(plugin, this);
        this.resist = new QueenResist(this);
        this.erosion = new QueenErosion(this);
        this.moon = new QueenMoonHealth(plugin, this, readVariable != null);
        this.moonFire = new QueenMoonFire(plugin, this);
        this.blackHoles = new QueenBlackHoles(plugin, this);
        this.moonAttacks = new QueenMoonAttacks(plugin, this);
        this.moonfall = new QueenMoonfall(plugin, this);
        this.roundTwo = new QueenRoundTwo(plugin, this);
        this.judgement = new QueenJudgement(this);
    }
    double n(String key, double fallback) {
        String prefix=key.contains(".")?key.substring(0,key.indexOf('.')):key;
        var snapshot=snapshots.getOrDefault(prefix,plugin.tuning());
        if(key.endsWith("period-seconds") || key.endsWith("offset-seconds"))snapshot=plugin.tuning();
        Object value = snapshot.get("bosses.queen.gimmicks."+key);
        return value instanceof Number number && Double.isFinite(number.doubleValue()) && number.doubleValue() >= 0
                ? number.doubleValue() : fallback;
    }
    private void during(String skill, Runnable action) {plugin.withTuning(snapshots.getOrDefault(skill,plugin.tuning()),()-> {action.run();return null;});}
    int ticks(String key, double seconds) { return Math.max(1, (int) Math.round(n(key, seconds) * 20)); }
    private int count(String key, int fallback) { return Math.max(1, (int) n(key, fallback)); }
    int now() { return Bukkit.getCurrentTick(); }
    /** 11-09 女王がよろけ中か（jar のよろけ・MM 側の hw_stun のどちらか） */
    boolean stunned() { return mob != null && (stunEnd != 0 || variable("hw_stun") != 0); }
    void log(String name, String details) {
        Bukkit.getConsoleSender().sendMessage("HWCAST|" + name + "@" + id + (details.isEmpty() ? "" : "|" + details));
    }
    private ActiveMob active() { if (readVariable != null) return null; return MythicBukkit.inst().getMobManager().getActiveMob(id).orElse(null); }
    private int variable(String name) { if (readVariable != null) return readVariable.applyAsInt(name); ActiveMob a = active(); return a == null ? 0 : a.getVariables().getInt(name); }
    private void variable(String name, int value) { if (writeVariable != null) { writeVariable.accept(name, value); return; } ActiveMob a = active(); if (a != null) a.getVariables().putInt(name, value); }
    private boolean idle() {
        return !shielded() && clockEnd == 0 && starEnd == 0 && colorEnd == 0 && returning == null && sandEnd == 0 && freezeEnd == 0 && orbs.isEmpty() && stunEnd == 0
                && variable("hw_big") == 0 && variable("hw_casting") == 0 && variable("hw_stun") == 0;
    }
    public boolean shielded() { return shardEnd != 0; }
    public boolean moonfallActive() {return moonfall.active();}
    public boolean big() { return moonfall.active() || shielded() || starEnd != 0 || colorEnd != 0 || sandEnd != 0 || freezeEnd != 0 || !orbs.isEmpty(); }
    boolean eligible(Player p) {
        return p.isOnline() && !p.isDead() && p.getHealth() > 0 && TrueDamage.playable(p)
                && p.getWorld().equals(mob.getWorld()) && !p.getScoreboardTags().contains("hwpot_hide");
    }
    private final Map<String, Integer> soundTicks = new HashMap<>();
    void sound(String skill, boolean impact) {
        if (mob == null) return;
        String key = skill + "/" + impact;
        int tick = now();
        if (Objects.equals(soundTicks.put(key, tick), tick)) return;
        QueenSounds.play(mob.getWorld().getPlayers().stream()
                .filter(p -> p.isOnline() && p.getLocation().distanceSquared(center()) <= Math.pow(n("range", 192), 2)).toList(), skill, impact);
    }
    List<Player> players() {
        return mob.getWorld().getPlayers().stream().filter(this::eligible)
                .filter(p -> p.getLocation().distanceSquared(center()) <= Math.pow(n("range", 192), 2)).toList();
    }
    Location center() {
        List<Double> c = plugin.boss("queen").center();
        return new Location(mob.getWorld(), c.get(0), c.get(1), c.get(2));
    }
    public void start(Mob queen) {
        if (queen.getUniqueId().equals(id)) return;
        cleanup();
        mob = queen; id = queen.getUniqueId(); full = true;
        queen.customName(null); queen.setCustomNameVisible(false);
        moon.start(queen);
        variable("hw_moon_up", 1);
        moonDeadline = now() + ticks("moon.period-seconds", 30);
        healAt = now() + ticks("moon.heal-interval-seconds", 1);
        moonMagicAt = now() + moonInterval();
        renderMoon();
        moonAttacks.start(now());
        roundTwo.start(now());
        judgement.start(now());
        queenCastAt=now()+1200;queenMarkAt=now()+400;
        sandAt = now() + ticks("sand.period-seconds", 35);
        log("Moon", "full|physical=" + n("moon.full.physical", .5) + "|magic=" + n("moon.full.magic", 1));
        log("MoonResult", "ok|full");
    }
    public void command(String action, Mob queen) {
        start(queen);
        if(moonfall.active() && !action.equals("phase2") && !action.equals("phase3") && !action.equals("dawn"))return;
        if (roundTwo.command(action, now())) return;
        switch (action) {
            case "start" -> { }
            case "sound-eclipse-warning" -> sound("eclipse", false);
            case "sound-eclipse-impact" -> sound("eclipse", true);
            case "judgement" -> judgement.begin(now());
            case "moonfall" -> moonfall.start(now());
            case "armor" -> pressure.armor("debug");
            case "pullwait" -> pullReady=now()+280;
            case "moon" -> switchMoon();
            case "moonbreak" -> moon.breakNow();
            case "orb" -> moonFire.orb();
            case "lance" -> moonFire.lance();
            case "meteor", "eye", "ripple", "blackhole" -> moonAttacks.cast(action,now());
            case "rain" -> startRain();
            case "dark" -> startDark();
            case "ring" -> counters.start(false);
            case "blade" -> counters.start(true);
            case "staff" -> counters.staff();
            case "blinkstart" -> counters.blink();
            case "sand" -> { if (!judgement.active() && idle()) startSand(); }
            case "shard" -> { if (idle()) startShards(); }
            case "clock" -> { if (idle()) startClock(); }
            case "return" -> { if (idle()) startReturn(); }
            case "star" -> { if (!judgement.active() && idle()) startStars(); }
            case "color" -> { if (!judgement.active() && idle()) startColors(); }
            case "phase2", "phase3" -> {
                int phaseNow=moonfall.active()?moonfall.startedTick():now();
                int phase = action.equals("phase2") ? 2 : 3;
                for (int next = 2; next <= phase; next++) if (phases.add(next)) pending.add(next);
                if (this.phase < 2) {
                    clockAt = phaseNow + ticks("clock.period-seconds", 50);
                    returnAt = phaseNow + ticks("return.period-seconds", 30);
                }
                if (phase == 3 && this.phase < 3) {
                    starAt = phaseNow + ticks("stars.period-seconds", 70);
                    colorAt = starAt + ticks("colors.offset-seconds", 35);
                }
                this.phase = Math.max(this.phase, phase);
                roundTwo.phase(this.phase, phaseNow);
            }
            default -> { }
        }
    }
    Mob queen() { return mob; }
    double counterNumber(String key, double fallback) { return n(key, fallback); }
    int counterVariable(String key) { return variable(key); }
    boolean counterReady() { return mob != null && !moonfall.active() && !shielded() && stunEnd == 0
            && variable("hw_casting") == 0 && variable("hw_stun") == 0; }
    void counterDamage(Player p, double amount) { damage(p, amount); }
    Float staffYaw() { return counters.staffYaw(); }
    public void melee(Player p) { if(!moonfall.active())counters.melee(p); }
    // 11-12 熟練補正のダメージ倍率もここで 1 回だけ掛ける
    public double incoming(Player p, double amount) { return counters.scale(p, amount) * roundTwo.dawnMultiplier() * veteranDamage(); }
    double veteranDamage() { return jp.chiikawa.hwbossarena.Veteran.damage(id); }
    double veteranFlat() { return jp.chiikawa.hwbossarena.Veteran.flat(id); }
    int veteranSummons() { return jp.chiikawa.hwbossarena.Veteran.summons(id); }
    boolean fullMoon() { return full; }
    int roundPhase() { return phase; }
    boolean judgementActive() { return judgement.active(); }
    void judgementDamage(Player p,double amount) { plugin.fight().trueDamage().trueDamage(p,amount*veteranDamage(),"月の審判"); }
    boolean roundReady() { return id != null && mob != null && !moonfall.active(); }
    String dawnLabel() { return roundTwo.dawnLabel(); }
    String queenBarTitle() {
        return "§5§l宵闇の女王 " + (!moon.up() ? "☾砕けた月" : full ? "☾満月" : "●新月");
    }
    /** Bukkitイベント前の難易度補正を、女王が明示したHP値へ戻す。一つの同期イベントだけで消費。 */
    public Double intendedDamage(Player p) { return intendedDamage.remove(p.getUniqueId()); }
    public double intendedDamage(Player p, double observed) {
        Double amount = intendedDamage(p);
        return amount == null ? observed : amount;
    }
    public void curse(Player p, boolean clear) { if (clear) counters.clear(p); else if(!moonfall.active()) counters.add(p, 10); }
    /** 11-07 戦闘中で月が壊れている（復活待ち）。 */
    boolean moonDown() { return mob != null && !moon.up(); }
    public double multiplier(boolean magic) {
        if (mob != null && !moon.up()) return 1.0;
        return QueenGimmickRules.multiplier(full, magic, n("moon.full.magic", 1), n("moon.full.physical", .5),
                n("moon.new.magic", 1.5), n("moon.new.physical", 1),
                vulnerableEnd != 0 && now() < vulnerableEnd, n("shards.vulnerable-multiplier", 1.3));
    }
    private void clearMoonDarkness() {
        for(Player p:moonDarkened.values())p.removePotionEffect(PotionEffectType.DARKNESS);
        moonDarkened.clear();
    }
    private void updateMoonDarkness() {
        if(full || !moon.up() || moonfall.active() || !mob.getWorld().getName().equals("arena")
                || !Boolean.TRUE.equals(plugin.tuning().get("bosses.queen.gimmicks.moon.new-moon-darkness"))) {
            clearMoonDarkness();return;
        }
        List<Player> targets=players();
        Set<UUID> present=new HashSet<>();
        for(Player p:targets)present.add(p.getUniqueId());
        moonDarkened.entrySet().removeIf(e->{
            if(present.contains(e.getKey()))return false;
            e.getValue().removePotionEffect(PotionEffectType.DARKNESS);return true;
        });
        for(Player p:targets) {
            PotionEffect effect=p.getPotionEffect(PotionEffectType.DARKNESS);
            if(effect==null || effect.getDuration()<=60)
                p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS,100,0,false,false,true));
            moonDarkened.put(p.getUniqueId(),p);
        }
    }
    private void switchMoon() {
        if (!moon.up()) return;
        full = !full;
        updateMoonDarkness();
        moonDeadline = now() + ticks("moon.period-seconds", 30);
        healAt = now() + ticks("moon.heal-interval-seconds", 1);
        if (full) {
            mob.removePotionEffect(PotionEffectType.INVISIBILITY);
            mob.removePotionEffect(PotionEffectType.GLOWING);
        } else {
            mob.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, ticks("moon.period-seconds", 30) + 2, 0, false, false));
            mob.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, ticks("moon.period-seconds", 30) + 2, 0, false, false));
        }
        moonMagicAt = now() + moonInterval();
        renderMoon();
        for (Player p : players()) {
            p.sendMessage(Component.text(full ? "§5宵闇の女王 ☾満月" : "§5宵闇の女王 ●新月"));
            p.playSound(mob.getLocation(), "block.amethyst_block.chime", 1, full ? 1.2f : .6f);
        }
        log("Moon", (full ? "full" : "new") + "|physical=" + multiplier(false) + "|magic=" + multiplier(true));
        log("MoonResult", "ok|" + (full ? "full" : "new"));
    }
    public void tick() {
        if(!moonfall.active())moonFire.stuck.tick(now());
        if (id == null) return;
        if (!plugin.fight().active() || !id.equals(plugin.fight().kingId()) || !mob.isValid() || mob.isDead()) { cleanup(); return; }
        int t = now();
        if(moonfall.threshold(mob.getHealth()))moonfall.start(t);
        judgement.tick(t, variable("hw_auto") == 1);
        roundTwo.tick(t, variable("hw_auto") == 1);
        if (t % 5 == 0) {
            ActiveMob a = active();
            if (a != null) a.getVariables().putString("hw_moon", (!moon.up() ? "☾砕けた月" : full ? "☾満月" : "●新月"));
        }
        if(moonfall.active()) {
            moonfall.tick(t);
            moon.tick(t,players());
            return;
        }
        pressure.tick(t);
        resist.tick(t);
        if(variable("hw_auto")==1 && !simulatedFire()) {
            if(t>=queenCastAt) {queenCastAt=t+1200;MythicBukkit.inst().getAPIHelper().castSkill(mob,"HW_QueenCastStart");}
            if(t>=queenMarkAt) {
                queenMarkAt=t+400;
                if(phase>=2)MythicBukkit.inst().getAPIHelper().castSkill(mob,"HW_QueenMark");
            }
        }
        if(pullReady!=0 && t>=pullReady) {pullReady=0;variable("hw_cd_Pull",0);}
        fx.tick(t);
        moon.tick(t, players());
        if (moon.up() && t >= moonDeadline) switchMoon();
        updateMoonDarkness();
        if (moon.up()) renderMoon();
        QueenParticles.dust(mob.getLocation().add(0,.25,0),QueenParticles.PURPLE,2,.6);
        if(t%5==0)QueenParticles.rise(mob.getLocation().add(0,.15,0),Particle.SOUL_FIRE_FLAME,2,.1);
        tickVisuals(t);
        // 月の魔法は結界・詠唱・よろけ・通常技の抽選ロックから独立する。
        if (moon.up() && t >= moonMagicAt) {
            if (full) startRain(); else startDark();
            moonMagicAt = t + moonInterval();
        }
        tickMoonMagic(t);
        moonFire.tick(t);
        moonAttacks.tick(t,variable("hw_auto")==1);
        blackHoles.tick(t);
        if (t >= healAt) {
            healAt = t + ticks("moon.heal-interval-seconds", 1);
            if (moon.up() && full) {
                double before = mob.getHealth();
                heal(n("moon.full.heal-max-health", .001));
                log("MoonHeal", "amount=" + (mob.getHealth() - before));
            }
        }
        if (vulnerableEnd != 0 && t >= vulnerableEnd) { vulnerableEnd = 0; log("ShardVulnerableResult", "end"); }
        if (stunEnd != 0 && t >= stunEnd) {
            stunEnd = 0; variable("hw_stun", 0); mob.setAI(shielded() || starEnd != 0 || colorEnd != 0 ? false : previousAI); log("GimmickStunResult", "end");
        }
        if (shielded()) during("shards", ()->tickShards(t));
        else {
            if (!pending.isEmpty() && idle()) { pending.remove(); startShards(); }
            if (!shielded() && variable("hw_auto") == 1 && !players().isEmpty() && idle()) {
                // 固定周期の期限を保持し、重複時だけ空くまで遅延。星/色の35秒差を保つ。
                if (!judgement.active() && phase >= 3 && t >= Math.min(starAt, colorAt)) {
                    if (starAt <= colorAt) { startStars(); starAt = next(starAt, "stars.period-seconds", 70, t); }
                    else { startColors(); colorAt = next(colorAt, "colors.period-seconds", 70, t); }
                } else if (!judgement.active() && moon.up() && t >= sandAt) { startSand(); sandAt = next(sandAt, "sand.period-seconds", 35, t); }
                else if (moon.up() && phase >= 2 && t >= clockAt) { startClock(); clockAt = next(clockAt, "clock.period-seconds", 50, t); }
                else if (phase >= 2 && t >= returnAt) { startReturn(); returnAt = next(returnAt, "return.period-seconds", 30, t); }
            }
            if (!shielded()) { during("sand",()->tickSand(t)); during("clock",()->tickClock(t)); during("return",()->tickReturn(t)); during("stars",()->tickStars(t)); during("colors",()->tickColors(t)); }
        }
        if (stunEnd != 0) mob.setAI(false); // 他の技の完了が月破壊のよろけを解除しない。
        if (readVariable != null) counters.tick(t); // 単体試験の偽tick。実機はtick末尾で転移を優先。
        if (t % 5 == 0) {
            String title = "§5§l宵闇の女王 " + (full ? "☾満月" : "●新月");
            // MM変数は連携用に維持。表示はjarの女王・月バーで管理。
            ActiveMob a = active(); if (a != null) a.getVariables().putString("hw_moon", (!moon.up() ? "☾砕けた月" : full ? "☾満月" : "●新月"));
            if (shielded()) title += " §d欠片を運べ！";
            if (shielded()) for (Player p : players()) p.sendActionBar(Component.text(title));
        }
    }
    public void tickCounters() { if (id != null && mob != null) { counters.tick(now()); counters.tickMelee(now()); erosion.tick(now()); } }
    private int next(int at, String key, double fallback, int t) {
        return QueenGimmickRules.nextPeriod(at, ticks(key, fallback), t);
    }
    void heal(double fraction) {
        double max = mob.getAttribute(Attribute.MAX_HEALTH).getValue();
        mob.setHealth(Math.min(max, mob.getHealth() + max * fraction));
    }
    public Location moonOrigin() { Location falling=moonfall.origin();return falling!=null?falling:center().add(0, n("moon.height",18), 0); }
    boolean simulatedFire() { return readVariable != null; }
    UUID fireOwner() { return id; }
    Location arenaFloor() { return QueenDisplays.ground(center()); }
    List<Player> firePlayers() { return players(); }
    /** 11-07 範囲攻撃用（月落とし）。隠れ薬（hwpot_hide）でも当たる。狙う対象を選ぶ技は players() を使う。 */
    List<Player> areaPlayers() {
        return mob.getWorld().getPlayers().stream()
                .filter(p -> p.isOnline() && !p.isDead() && p.getHealth() > 0 && TrueDamage.playable(p))
                .filter(p -> p.getLocation().distanceSquared(center()) <= Math.pow(n("range", 192), 2)).toList();
    }
    boolean fireEligible(Player p) { return eligible(p); }
    void fireVariable(String name,int value) { variable(name,value); }
    void fireLog(String name,String fields) { log(name,fields); }
    private String lastMoonModel;
    private void renderMoon() {
        double diameter=n("moon.diameter",8);
        // 11-08 軽量化: 月の回転は 5 tick ごとに送り、間は補間。光の粒は 2 tick ごと
        int t=now();
        String model=roundTwo.dawnActive() ? "hwq_moon_sphere_red" : full ? "hwq_moon_sphere_full" : "hwq_moon_sphere_new";
        if(t%5!=0 && fx.get("moon")!=null && model.equals(lastMoonModel)) {
            if(t%2!=0)return;
            double a0=(t % ticks("moon.rotation-seconds",60)) * Math.PI * 2 / ticks("moon.rotation-seconds",60);
            Location h=moonOrigin().add(Math.cos(a0*5)*diameter*.52,Math.sin(a0*3)*diameter*.35,Math.sin(a0*5)*diameter*.52);
            QueenParticles.directed(h,full?Particle.END_ROD:Particle.SOUL_FIRE_FLAME,new Vector(-5*Math.sin(a0*5),0,5*Math.cos(a0*5)).normalize(),.22);
            return;
        }
        double angle=(now() % ticks("moon.rotation-seconds",60)) * Math.PI * 2 / ticks("moon.rotation-seconds",60);
        ItemDisplay moon=fx.put("moon", model, moonOrigin(),diameter,diameter,diameter,angle);
        lastMoonModel=model;
        moon.setBillboard(Display.Billboard.FIXED);
        moon.addScoreboardTag("hwq_moon");
        if(moon.getInterpolationDuration()!=5)moon.setInterpolationDuration(5);
        Location halo=moonOrigin().add(Math.cos(angle*5)*diameter*.52,Math.sin(angle*3)*diameter*.35,Math.sin(angle*5)*diameter*.52);
        Vector tangent=new Vector(-5*Math.sin(angle*5),3*Math.cos(angle*3)*.35/.52,5*Math.cos(angle*5));
        tangent.normalize().add(moonOrigin().toVector().subtract(halo.toVector()).normalize().multiply(.25));
        QueenParticles.directed(halo,full?Particle.END_ROD:Particle.SOUL_FIRE_FLAME,tangent,.22);
        if(!full)QueenParticles.dust(halo,QueenParticles.PURPLE,2,.3);
    }
    private int moonInterval() { return ticks(full ? "moon.rain.interval-seconds" : "moon.dark.interval-seconds",full ? 4 : 3); }
    private static double moonNumber(Tuning tuning,String key) { return tuning.d("bosses.queen.gimmicks.moon."+key); }
    private static int moonTicks(Tuning tuning,String key) { return Math.max(1,(int)Math.round(moonNumber(tuning,key)*20)); }
    private static String position(Location at) { return at.getX()+","+at.getY()+","+at.getZ(); }
    private List<Player> moonTargets(Tuning tuning,String skill) {
        List<Player> targets=new ArrayList<>(players()); Collections.shuffle(targets);
        return targets.subList(0,Math.min(tuning.i("bosses.queen.gimmicks.moon."+skill+".max-targets"),targets.size()));
    }
    private void startRain() {
        if (!moon.up()) return;
        Tuning tuning=plugin.tuning();
        List<Player> targets=moonTargets(tuning,"rain");
        if(targets.isEmpty()) return;
        int impact=now()+moonTicks(tuning,"rain.warning-seconds"), end=impact+moonTicks(tuning,"rain.beam-seconds");
        for(Player p:targets) {
            Location floor=QueenDisplays.ground(p.getLocation()); String key="moonrain/"+UUID.randomUUID();
            moonRains.add(new MoonRain(floor,impact,end,key,tuning,moonOrigin().getY()));
            fx.ring(key+"/ring","gold",floor,moonNumber(tuning,"rain.radius"));
        }
        sound("rain", false);
        log("MoonRain","targets="+targets.size()+"|tick="+now()+"|warningTicks="+moonTicks(tuning,"rain.warning-seconds")+"|source="+position(moonOrigin()));
    }
    private void startDark() {
        if (!moon.up()) return;
        Tuning tuning=plugin.tuning();
        sound("dark", false);
        for(Player p:moonTargets(tuning,"dark")) {
            Location origin=moonOrigin();
            String key="moondark/"+UUID.randomUUID();
            ItemDisplay display=fx.put(key,"hwq_void",origin,
                    moonNumber(tuning,"dark.scale"),moonNumber(tuning,"dark.scale"),moonNumber(tuning,"dark.scale"),0);
            Vector direction=p.getLocation().add(0,1,0).toVector().subtract(origin.toVector());
            if(direction.lengthSquared()<1e-10) direction=new Vector(0,-1,0);
            fx.put(key+"/warning","hwq_void",origin.clone().add(direction.clone().normalize().multiply(n("moon.diameter",8)/2)),.6,.6,.6,0);
            darkOrbs.add(new DarkOrb(p,display,key,now(),now()+moonTicks(tuning,"dark.lifetime-seconds"),tuning,direction.normalize()));
            log("MoonDark",p.getName()+"|source="+position(origin)+"|damage="+moonNumber(tuning,"dark.damage")+"|tick="+now());
        }
    }
    private void tickMoonMagic(int t) {
        for(Iterator<MoonRain> it=moonRains.iterator();it.hasNext();) {
            MoonRain rain=it.next();
            if(t>=rain.end) {fx.clear(rain.key);it.remove();continue;}
            if(t<rain.impact) continue;
            if(t==rain.impact) {
                sound("rain", true);
                fx.remove(rain.key+"/ring");QueenParticles.flash(rain.floor);
                QueenParticles.sphere(rain.floor.clone().add(0,.4,0),Particle.WAX_ON,24,.45);
                QueenParticles.dust(rain.floor.clone().add(0,.4,0),QueenParticles.GOLD,12,1.1);
                for(Player p:players()) if(Math.abs(p.getY()-rain.floor.getY())<=3 && QueenGimmickRules.inside(
                        p.getX()-rain.floor.getX(),p.getZ()-rain.floor.getZ(),moonNumber(rain.tuning,"rain.radius"))) {
                    double amount=moonNumber(rain.tuning,"rain.damage"); erosionDamage(p,amount,"rain");
                    log("MoonRainHit",p.getName()+"|damage="+amount+"|tick="+t);
                }
            }
            // 柱は予兆の足元XZで、月と同じ高さから地面まで垂直に伸ばす。
            if((t-rain.impact)%3==0)for(int i=0;i<3;i++) {
                double a=t*.7+i*Math.PI*2/3;
                Location at=rain.floor.clone().add(Math.cos(a)*.45,(rain.top-rain.floor.getY())*(i+.5)/3,Math.sin(a)*.45);
                QueenParticles.dust(at,QueenParticles.GOLD,1,.03);
            }
            fx.beam(rain.key+"/beam",new Location(mob.getWorld(),rain.floor.getX(),rain.top,rain.floor.getZ()),
                    rain.floor.clone().add(0,.12,0),moonNumber(rain.tuning,"rain.beam-thickness"));
        }
        for(Iterator<DarkOrb> it=darkOrbs.iterator();it.hasNext();) {
            DarkOrb orb=it.next();
            if(t>=orb.expires || !eligible(orb.target)) {fx.clear(orb.key+"/");fx.remove(orb.key);it.remove();continue;}
            if(t<orb.launch) {
                Location surface=moonOrigin().add(orb.direction.clone().multiply(n("moon.diameter",8)/2));
                fx.put(orb.key+"/warning","hwq_void",surface,.6,.6,.6,(t-orb.born)*.3);
                continue;
            }
            fx.remove(orb.key+"/warning");
            Location at=orb.display.getLocation(), target=orb.target.getLocation().add(0,1,0);
            Vector desired=target.toVector().subtract(at.toVector());
            double turn=moonNumber(orb.tuning,"dark.turn-ratio");
            if(desired.lengthSquared()>1e-10) {
                Vector direction=orb.direction.clone().multiply(1-turn).add(desired.normalize().multiply(turn));
                if(direction.lengthSquared()>1e-10) orb.direction=direction.normalize();
            }
            Vector step=orb.direction.clone().multiply(moonNumber(orb.tuning,"dark.speed")/20);
            QueenCollisions.Hit hit=QueenCollisions.first(at,at.clone().add(step),players(),moonNumber(orb.tuning,"dark.hit-radius"));
            if(hit!=null) {
                sound("dark", true);
                double amount=moonNumber(orb.tuning,"dark.damage"); erosionDamage(hit.player(),amount,"dark");
                log("MoonDarkHit",hit.player().getName()+"|damage="+amount+"|tick="+t);
                QueenParticles.sphere(hit.at(),Particle.SOUL_FIRE_FLAME,24,.4);QueenParticles.dust(hit.at(),QueenParticles.PURPLE,6,.75);
                fx.remove(orb.key);it.remove();
            } else {
                orb.display.teleport(at.add(step));
                {QueenParticles.dust(at,QueenParticles.PURPLE,1,.08);QueenParticles.trail(at,Particle.SOUL_FIRE_FLAME,orb.direction,1,.25);}
            }
        }
    }
    /** MMの対象UUIDを受け、位置の記録と期限・追従をjarに所有させる。 */
    public void visual(String action, Mob queen, String[] args) {
        start(queen);
        if(moonfall.active())return;
        Player target = args.length > 0 ? Bukkit.getPlayer(UUID.fromString(args[0])) : null;
        if (target != null && !eligible(target)) return;
        switch(action) {
            case "fxlance", "fxorb" -> { } // 魔弾・氷槍は予兆を出さない。旧MMの呼び出しも互換受理。
            case "fxmark" -> { if(target!=null) {
                String key="mark/"+target.getUniqueId();
                fx.timedRing(key,"pink",target.getLocation(),4,now()+7,()->eligible(target)?target.getLocation():null);
                fx.timedModel(key+"/sigil","hwq_sigil_pink",target.getLocation().add(0,2.5,0),1.5,now()+7,
                        ()->eligible(target)?target.getLocation().add(0,2.5,0):null);
                fx.spin(key+"/sigil",5);
            } }
            case "fxfloor" -> { if(target!=null) {fx.clear("mark/"+target.getUniqueId());
                QueenParticles.sphere(target.getLocation().add(0,1,0),Particle.END_ROD,24,.35);
                QueenParticles.dust(target.getLocation().add(0,1,0),QueenParticles.PINK,16,.7);fx.timedCursedFloor("floor/"+UUID.randomUUID(),target.getLocation(),4,now()+200);} }
            case "fxblink" -> {
                counters.blink(); fx.timedRing("blink",mob.getLocation(),4,now()+10,null);
                blinkWaves.add(new BlinkWave(mob.getLocation().clone(),now()+10));
            }
            case "fxacblink" -> { counters.blink(); fx.timedRing("acblink",mob.getLocation(),2,now()+10,null); }
            case "fxpull" -> { if(target!=null) {pullTargets.put(target.getUniqueId(),target);pullEnd=now()+15;} }
            default -> { }
        }
    }
    private void tickVisuals(int t) {
        for(Iterator<BlinkWave> it=blinkWaves.iterator();it.hasNext();) {
            BlinkWave wave=it.next();
            if(t<wave.impact)continue;
            if(!shielded() && variable("hw_casting")==0 && variable("hw_stun")==0)
                QueenParticles.shockwave(wave.center,Particle.DRAGON_BREATH,72,.5,.2);
            it.remove();
        }
        if(t>=pullEnd) {pullTargets.clear();fx.clear("pull/");}
        else for(Player p:new ArrayList<>(pullTargets.values())) {
            String key="pull/"+p.getUniqueId();
            if(!eligible(p)) {pullTargets.remove(p.getUniqueId());fx.remove(key);}
            else fx.beam(key,mob.getLocation().add(0,2.6,0),p.getLocation().add(0,1,0),.5);
        }
    }
    private void startSand() {
        if (!moon.up()) return;
        snapshots.put("sand",plugin.tuning());
        List<Player> targets = new ArrayList<>(players()); Collections.shuffle(targets);
        if (targets.isEmpty()) return;
        sandOwned = true; variable("hw_big", 1); variable("hw_gimmick", 1);
        for (Player p : targets.subList(0, Math.min(count("sand.max-targets", 3), targets.size()))) rings.add(QueenDisplays.ground(p.getLocation()));
        sandEnd = now() + ticks("sand.warning-seconds", 3);
        for(int i=0;i<rings.size();i++) fx.ring("sand/"+i,"white",rings.get(i),n("sand.radius",3));
        sound("sand", false);
        log("Sand", "rings=" + rings.size() + "|warningTicks=" + ticks("sand.warning-seconds", 3));
    }
    private void tickSand(int t) {
        if (sandEnd != 0) {
            for(int i=0;i<rings.size();i++) {
                Location at=rings.get(i);
                int duration=ticks("sand.warning-seconds",3),remaining=Math.max(0,sandEnd-t);
                double progress=Math.clamp(1-remaining/(double)duration,0,1);
                QueenParticles.inwardRing(at,n("sand.radius",3),3+(int)(progress*7),.08+progress*.27,t*.13);
                if(remaining%10==0)at.getWorld().playSound(at,Sound.BLOCK_NOTE_BLOCK_HAT,.65f,1.8f);
            }
            if (t >= sandEnd) {
                sound("sand", true);
                sandEnd = 0;
                for (Player p : players()) if (rings.stream().anyMatch(at -> QueenGimmickRules.inside(
                        p.getX() - at.getX(), p.getZ() - at.getZ(), n("sand.radius", 3)))) {
                    frozen.put(p.getUniqueId(), p.getLocation().clone());
                    addSlow(p, 255, ticks("sand.freeze-seconds", 2));
                    for (int i = 0; i < count("sand.orb-count", 3); i++) {
                        int fire = t + i * ticks("sand.orb-interval-seconds", .6);
                        orbs.add(new Orb(p, null, fire, fire + ticks("sand.orb-lifetime-seconds", 4)));
                    }
                }
                log("SandResult", (frozen.isEmpty() ? "ok" : "fail") + "|frozen=" + frozen.size()
                        + "|freezeTicks=" + ticks("sand.freeze-seconds", 2));
                rings.clear(); fx.clear("sand/");
                if (!frozen.isEmpty()) freezeEnd = t + ticks("sand.freeze-seconds", 2);
            }
        }
        if(freezeEnd!=0 && t<freezeEnd && (freezeEnd-t)%10==0)
            for(Location at:frozen.values())QueenParticles.ring(at,.7,.6+(t%20)*.04,Particle.FALLING_DUST,null,3,t*.3);
        if (freezeEnd != 0 && t >= freezeEnd) {
            for (UUID player : frozen.keySet()) restoreSlow(player);
            frozen.clear(); freezeEnd = 0; log("SandFreezeResult", "end");
        }
        for (Iterator<Orb> it = orbs.iterator(); it.hasNext();) {
            Orb orb = it.next();
            if (!eligible(orb.target) || t >= orb.expires) {
                if (orb.display != null) orb.display.remove(); it.remove(); continue;
            }
            if (t < orb.fireAt) continue;
            if (orb.display == null) {
                ItemDisplay display = display(moonOrigin(), Material.SNOWBALL, n("sand.orb-scale", .2));
                ItemStack stack = new ItemStack(Material.SNOWBALL);
                var meta = stack.getItemMeta(); meta.setItemModel(NamespacedKey.fromString("halloween:hwq_orb")); stack.setItemMeta(meta);
                display.setItemStack(stack); display.setGlowColorOverride(Color.WHITE);
                display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                display.setBrightness(new Display.Brightness(15, 15));
                it.remove();
                // 新規分は次tickから移動する。Iteratorへの追加は後で行う。
                launched.add(new Orb(orb.target, display, t, orb.expires));
                log("SandOrbFire", orb.target.getName() + "|damage=" + n("sand.orb-damage", 9.36)+"|source="+position(moonOrigin())+"|tick="+t);
                continue;
            }
            Location at = orb.display.getLocation(), target = orb.target.getLocation().add(0, 1, 0);
            double step = n("sand.orb-speed", 14) / 20;
            double distance = at.distance(target);
            Vector movement=target.toVector().subtract(at.toVector());
            if(movement.lengthSquared()>1e-10)movement.normalize().multiply(Math.min(step,distance));
            Location to=at.clone().add(movement), blocked=QueenParticles.blocking(at,to);
            QueenCollisions.Hit hit=QueenCollisions.first(at,blocked==null?to:blocked,players(),n("sand.orb-hit-radius",.6));
            if (hit!=null) {
                sound("sand", true);
                erosionDamage(hit.player(), n("sand.orb-damage", 9.36), "sand-orb");
                QueenParticles.whiteImpact(hit.at());
                log("SandOrbHit", hit.player().getName() + "|damage=" + n("sand.orb-damage", 9.36));
                orb.display.remove(); it.remove();
            } else if(blocked!=null) {
                sound("sand", true);
                QueenParticles.whiteImpact(blocked);
                log("SandOrbBlock",orb.target.getName()+"|at="+position(blocked)+"|tick="+t);
                orb.display.remove();it.remove();
            } else {
                orb.display.teleport(to);
                QueenParticles.trail(at,Particle.END_ROD,movement,2,.25);
                QueenParticles.dust(at,Color.WHITE,2,.12);
            }
        }
        orbs.addAll(launched); launched.clear();
        if (sandOwned && sandEnd == 0 && freezeEnd == 0 && orbs.isEmpty()) {
            sandOwned = false; variable("hw_big", 0); variable("hw_gimmick", 0);
        }
    }
    private final List<Orb> launched = new ArrayList<>();
    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location anchor = frozen.get(event.getPlayer().getUniqueId());
        if (anchor == null || !eligible(event.getPlayer()) || now() >= freezeEnd) return;
        Location to = event.getTo();
        if (to != null && (to.getX() != anchor.getX() || to.getY() != anchor.getY() || to.getZ() != anchor.getZ())) {
            Location fixed = anchor.clone(); fixed.setYaw(to.getYaw()); fixed.setPitch(to.getPitch()); event.setTo(fixed);
        }
    }
    private ItemDisplay display(Location at, Material material, double scale) {
        ItemDisplay display = at.getWorld().spawn(at, ItemDisplay.class);
        display.addScoreboardTag("hwq_fx"); display.setPersistent(false);
        display.setItemStack(new ItemStack(material));
        // build.sh の libs にJOMLがないため、Paper側の型を反射で操作する。
        var transform = display.getTransformation();
        try {
            Object vector = transform.getClass().getMethod("getScale").invoke(transform);
            vector.getClass().getMethod("set", float.class).invoke(vector, (float) scale);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException("display scale", e); }
        display.setTransformation(transform);
        display.setGlowing(true); display.setGlowColorOverride(Color.fromRGB(170, 0, 255));
        display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
        display.setBrightness(new Display.Brightness(15,15)); display.setInterpolationDuration(1);
        display.setTeleportDuration(1); return display;
    }
    private void startShards() {
        snapshots.put("shards",plugin.tuning());
        previousInvulnerable = mob.isInvulnerable(); previousAI = mob.hasAI();
        mob.setInvulnerable(true); mob.setAI(false); mob.teleport(center()); mob.setTarget(null);
        variable("hw_big", 1); variable("hw_shield", 1); variable("hw_gimmick", 1);
        shardEnd = now() + ticks("shards.limit-seconds", 45); delivered = 0;
        double offset = Math.random() * Math.PI * 2;
        for (int i = 0; i < count("shards.count", 3); i++) {
            double angle = offset + i * Math.PI * 2 / count("shards.count", 3);
            double min = Math.max(n("shards.min-radius", 20), n("shards.min-spacing", 15) / (2 * Math.sin(Math.PI / Math.max(2, count("shards.count", 3))))), max = Math.max(min, n("shards.max-radius", 50));
            double radius = min + Math.random() * (max - min);
            Location at = center().add(radius * Math.cos(angle), .6, radius * Math.sin(angle));
            ItemDisplay display=fx.put("shard/"+i,"hwq_shard",at,n("shards.scale",1.5),n("shards.scale",1.5),n("shards.scale",1.5),0);
            display.setGlowing(true);display.setGlowColorOverride(Color.fromRGB(0xA050FF));
            display.setBrightness(new Display.Brightness(15,15));
            shards.add(new Shard(display,at));
        }
        renderBarrier();
        log("Shard", "count=" + shards.size() + "|limitTicks=" + ticks("shards.limit-seconds", 45));
    }
    private void tickShards(int t) {
        if (t >= shardEnd) { finishShards(false); return; }
        renderBarrier();
        for (Iterator<Shard> it = shards.iterator(); it.hasNext();) {
            Shard shard = it.next();
            if (shard.carrier != null && !eligible(shard.carrier)) drop(shard);
            if (shard.carrier == null) {
                for (Player p : players()) if (shards.stream().noneMatch(other -> p.equals(other.carrier))
                        && p.getLocation().distanceSquared(shard.floor.clone().subtract(0, .6, 0)) <= Math.pow(n("shards.pickup-radius", 1.2), 2)) {
                    shard.carrier = p; addSlow(p, 1, ticks("shards.limit-seconds", 45)); log("ShardPickup", p.getName()); break;
                }
            }
            if (shard.carrier != null) {
                Player p = shard.carrier;
                if (p.getLocation().distanceSquared(center()) <= Math.pow(n("shards.deliver-radius", 3), 2)) {
                    restoreSlow(p.getUniqueId()); counters.clear(p); erosion.clear(p); shard.display.remove(); it.remove(); delivered++;
                    p.playSound(mob.getLocation(), "block.amethyst_block.chime", 1, 1.5f);
                    QueenParticles.burst(mob.getLocation().add(0,2,0),Particle.END_ROD,30,1);
                    log("ShardDeliver", "delivered=" + delivered); continue;
                }
                shard.display.teleport(p.getLocation().add(0, n("shards.carry-height", 2.4), 0));
            }
            shard.display.setRotation((float) (t * n("shards.rotation-degrees-per-tick", 1)), 0);
            if(t%10==0) for(int i=0;i<3;i++) {
                double angle=t*.12+i*Math.PI*2/3;
                Location at=shard.display.getLocation().add(Math.cos(angle)*.55,0,Math.sin(angle)*.55);
                QueenParticles.emit(at,Particle.DUST,0,-Math.sin(angle),.35,Math.cos(angle),.025,
                        new Particle.DustOptions(Color.fromRGB(0xA050FF),.7f));
            }
        }
        if (delivered >= count("shards.count", 3)) finishShards(true);
    }
    private void renderBarrier() {
        double scale=n("shards.shield-radius",3)*2;
        // 球殻は中心原点。下端を床に合わせ、半径分だけ持ち上げる。
        fx.put("barrier","hwq_barrier",mob.getLocation().add(0,scale / 2,0),scale,scale,scale,0);
    }
    private void drop(Shard shard) {
        Player p = shard.carrier;
        restoreSlow(p.getUniqueId());
        // 別ワールド退出時にも闘技場に落とす。最後の頭上表示から床位置を復元。
        shard.floor = shard.display.getLocation().subtract(0, n("shards.carry-height", 2.4) - .6, 0);
        shard.display.teleport(shard.floor); shard.carrier = null; log("ShardDrop", p.getName());
    }
    private void finishShards(boolean success) {
        clearShards(); shardEnd = 0; variable("hw_shield", 0); variable("hw_big", 0); variable("hw_gimmick", 0);
        mob.setInvulnerable(previousInvulnerable);
        if (success) {
            vulnerableEnd = now() + ticks("shards.vulnerable-seconds", 8);
            stun(ticks("shards.stun-seconds", 5), true);
            mob.getWorld().playSound(mob.getLocation(), "block.glass.break", 1.5f, .6f);
        } else {
            mob.setAI(previousAI);
            for (Player p : players()) plugin.fight().trueDamage().trueDamage(p, incoming(p, erosion.originalMax(p) * n("shards.fail-max-health-ratio", .25)), "月の結界");
            heal(n("shards.fail-heal-max-health", .05));
        }
        log("ShardResult", (success ? "ok" : "fail") + "|delivered=" + delivered
                + "|stunTicks=" + (success ? ticks("shards.stun-seconds", 5) : 0)
                + "|vulnerableTicks=" + (success ? ticks("shards.vulnerable-seconds", 8) : 0));
    }
    /** 対象技の命中で通常ダメージと蝕みを一度ずつ付ける。 */
    void erosionDamage(Player player, double amount, String source) {
        String key = source.startsWith("orb-") ? "moon.orb" : switch (source) {
            case "lance", "meteor", "eye", "rain", "dark" -> "moon." + source;
            case "staff" -> "staff-strike";
            case "moonfall-crystal" -> "moonfall.cube";
            case "sand-orb" -> "sand";
            default -> source;
        };
        double fallback = switch (source) { case "meteor" -> 3; case "eye" -> 4; default -> 2; };
        damageWithBonus(player, amount, key + ".true-bonus", fallback);
        erosion.add(player, (int)n("erosion.sources." + source, 0));
    }
    double damageScale() { return n("damage-scale", 1.5); }
    void damageWithBonus(Player player, double amount, String key, double fallback) {
        boolean hit = damage(player, amount);
        // 11-07 true-bonus（定数）に加え、同じ場所の true-ratio があれば元の最大体力 × 割合も足す
        double bonus = n(key, fallback) + erosion.originalMax(player) * n(key.replace("true-bonus", "true-ratio"), 0);
        if (hit && player.isOnline() && !player.isDead() && player.getHealth() > 0)
            plugin.fight().trueDamage().quiet(player, incoming(player, bonus));
    }
    /** WorldGuardのCreature標的によるPvP判定を避け、通常の防具計算は残す。 */
    public boolean damage(Player player, double amount) {
        amount *= damageScale();
        LivingEntity target = mob.getTarget(); mob.setTarget(null);
        Double previous = intendedDamage.put(player.getUniqueId(), amount);
        Boolean previousAccepted = acceptedDamage.put(player.getUniqueId(), readVariable != null);
        try {
            player.setNoDamageTicks(0); player.damage(amount, mob);
            return Boolean.TRUE.equals(acceptedDamage.get(player.getUniqueId()));
        }
        finally {
            if (previousAccepted == null) acceptedDamage.remove(player.getUniqueId());
            else acceptedDamage.put(player.getUniqueId(), previousAccepted);
            if (previous == null) intendedDamage.remove(player.getUniqueId());
            else intendedDamage.put(player.getUniqueId(), previous);
            if (target != null && target.isValid()) mob.setTarget(target);
        }
    }
    private void ownBig(boolean on) { variable("hw_big", on ? 1 : 0); variable("hw_gimmick", on ? 1 : 0); }
    private void stun(int duration, boolean alreadyRooted) {
        if (!alreadyRooted && stunEnd == 0) previousAI = mob.hasAI();
        stunEnd = Math.max(stunEnd, now() + duration);
        variable("hw_stun", 1); mob.setAI(false); mob.setTarget(null);
        QueenParticles.burst(mob.getLocation().add(0,2,0),Particle.END_ROD,30,1);
    }
    private void startClock() {
        if (!moon.up()) return;
        snapshots.put("clock",plugin.tuning());
        clockStart = now() + ticks("clock.warning-seconds", 2);
        clockEnd = clockStart + ticks("clock.duration-seconds", 12);
        clockAngle = Math.random() * Math.PI * 2; clockDirection = Math.random() < .5 ? -1 : 1;
        clockHitAt.clear(); clockHits = 0; variable("hw_clock", 1);
        sound("clock", false);
        log("Clock", "direction=" + clockDirection + "|warningTicks=" + ticks("clock.warning-seconds", 2)
                + "|durationTicks=" + ticks("clock.duration-seconds", 12));
    }
    private void tickClock(int t) {
        if (clockEnd == 0) return;
        if (t >= clockEnd) {
            clockEnd = 0; variable("hw_clock", 0); clockHitAt.clear(); fx.clear("clock/");
            log("ClockResult", "ok|hits=" + clockHits); return;
        }
        double angle = clockAngle + clockDirection * Math.toRadians(n("clock.degrees-per-second", 30))
                * Math.max(0, t - clockStart) / 20;
        double length = n("clock.length", 20);
        Location c = center().add(0, n("clock.height", 1), 0);
        fx.put("clock/face","hwq_clockface",QueenDisplays.ground(center()).add(0,.08,0),length*2,1,length*2,t*.002);
        if(t%5==0)QueenParticles.rotatingRing(QueenDisplays.ground(center()),length,.2,Particle.WAX_ON,12,t*.002,1);
        int beams = count("clock.beams", 3);
        for (int i = 0; i < beams; i++) {
            double a = angle + i * Math.PI * 2 / beams;
            fx.put("clock/"+i,"hwq_beam",c,t<clockStart?length*.8:length,t<clockStart?.5:1,t<clockStart?.5:1,a+QueenDisplays.ITEM_DISPLAY_FLIP);
            if (t < clockStart) continue;
            for (Player p : players()) {
                double previous=clockAngle+clockDirection*Math.toRadians(n("clock.degrees-per-second",30))
                        *Math.max(0,t-clockStart-1)/20+i*Math.PI*2/beams;
                if (t >= clockHitAt.getOrDefault(p.getUniqueId(), 0)
                        && QueenCollisions.beam(p,c,previous,a,length,n("clock.hit-radius",.8),n("clock.hit-radius",.8))) {
                    clockHitAt.put(p.getUniqueId(), t + ticks("clock.hit-interval-seconds", .5));
                    sound("clock", true);
                    damageWithBonus(p, n("clock.damage", 9.6), "clock.true-bonus", 1); clockHits++;
                }
            }
        }
    }
    private void startReturn() {
        snapshots.put("return",plugin.tuning());
        List<Player> targets = players(); if (targets.isEmpty()) return;
        Player target = targets.get(new Random().nextInt(targets.size()));
        Location at = mob.getLocation().add(0, n("return.launch-height", 2.6), 0);
        double scale=n("return.scale",.8);
        ItemDisplay display = fx.put("return","hwq_orb_violet",at,scale,scale,scale,0);
        Interaction hitbox = at.getWorld().spawn(at.clone().subtract(0, n("return.hitbox-height", 1.2) / 2, 0), Interaction.class);
        hitbox.addScoreboardTag("hwq_fx"); hitbox.setPersistent(false);
        hitbox.setInteractionWidth((float) n("return.hitbox-width", 1.2));
        hitbox.setInteractionHeight((float) n("return.hitbox-height", 1.2)); hitbox.setResponsive(true);
        Vector direction = target.getLocation().add(0, 1, 0).toVector().subtract(at.toVector());
        if (direction.lengthSquared() == 0) direction = new Vector(1, 0, 0);
        variable("hw_return", 1);
        returning = new ReturnOrb(target, display, hitbox, now() + ticks("return.limit-seconds", 8), direction.normalize());
        log("Return", "target=" + target.getName());
    }
    // InteractionはLivingEntityではなく、通常のEntityDamageイベントが出ない。
    // Paperの攻撃前イベントはwillAttack=falseでも届くためignoreCancelledを指定しない。
    @EventHandler
    public void onAttack(PrePlayerAttackEntityEvent event) {
        ReturnOrb orb = returning;
        if (orb == null || orb.reflected || !event.getAttacked().getUniqueId().equals(orb.hitbox.getUniqueId())) return;
        Player p = event.getPlayer();
        if (!eligible(p) || p.getEyeLocation().distanceSquared(orb.display.getLocation()) > Math.pow(n("return.melee-reach", 4), 2)) return;
        event.setCancelled(true); orb.reflected = true; orb.reflector = p; counters.clear(p);
        QueenDisplays.model(orb.display,"hwq_orb_gold");
        p.playSound(p.getLocation(), "entity.player.attack.knockback", 1, 1.4f);
        log("ReturnReflect", p.getName());
    }
    private void tickReturn(int t) {
        ReturnOrb orb = returning; if (orb == null) return;
        Location at = orb.display.getLocation();
        if (!orb.reflected && (!eligible(orb.target) || t >= orb.deadline)) { finishReturn(false); return; }
        Location target = orb.reflected ? mob.getLocation().add(0, n("return.queen-hit-height", 2), 0)
                : orb.target.getLocation().add(0, n("return.player-hit-height", 1), 0);
        double step = n(orb.reflected ? "return.reflected-speed" : "return.speed", orb.reflected ? 10 : 5) / 20;
        Vector desired = target.toVector().subtract(at.toVector());
        if(desired.lengthSquared()>1e-10)desired.normalize();
        else desired=orb.direction.clone();
        if (orb.reflected) orb.direction = desired;
        else {
            double follow = Math.min(1, n("return.homing-per-tick", .08));
            orb.direction.multiply(1 - follow).add(desired.multiply(follow));
            if (orb.direction.lengthSquared() < .000001) orb.direction = target.toVector().subtract(at.toVector());
            orb.direction.normalize();
        }
        Location to=at.clone().add(orb.direction.clone().multiply(step));
        Location impact;
        if(orb.reflected) impact=QueenCollisions.intersection(at,to,mob,n("return.hit-radius",.6));
        else {
            QueenCollisions.Hit hit=QueenCollisions.first(at,to,players(),n("return.hit-radius",.6));
            impact=hit==null?null:hit.at();
        }
        if(impact!=null) {orb.display.teleport(impact);finishReturn(orb.reflected);return;}
        at=to;orb.display.teleport(at);
        orb.hitbox.teleport(at.clone().subtract(0, n("return.hitbox-height", 1.2) / 2, 0));
        QueenParticles.dust(at,orb.reflected?QueenParticles.GOLD:PURPLE,2,.12);
        QueenParticles.trail(at,Particle.END_ROD,orb.direction,1,.25);
    }
    private void finishReturn(boolean success) {
        ReturnOrb orb = returning; returning = null; variable("hw_return", 0);
        Location at = orb.display.getLocation(); fx.remove("return"); orb.display.remove(); orb.hitbox.remove();
        QueenParticles.sphere(at,orb.reflected?Particle.WAX_ON:Particle.SOUL_FIRE_FLAME,30,.45);
        QueenParticles.dust(at,orb.reflected?QueenParticles.GOLD:PURPLE,12,.8);
        QueenParticles.flash(at);
        log("ReturnResult", success ? "ok" : "fail");
        if (success) {
            // 通常の倍率・鏡・防具に通さない最大HP割合。貢献は反射した人に記録する。
            double amount = Math.min(mob.getHealth(), mob.getAttribute(Attribute.MAX_HEALTH).getValue() * n("return.boss-max-health-damage", .03));
            if (orb.reflector != null) {
                plugin.fight().damage().merge(orb.reflector.getUniqueId(), amount / 2, Double::sum);
                creditReturnLoot(orb.reflector, amount);
            }
            if (amount >= mob.getHealth()) mob.setHealth(0);
            else { mob.setHealth(mob.getHealth() - amount); stun(ticks("return.stun-seconds", 3), false); }
        } else {
            QueenParticles.burst(at,Particle.EXPLOSION,3,.9);
            for (Player p : players()) if (p.getLocation().distanceSquared(at) <= Math.pow(n("return.explosion-radius", 3), 2))
                damage(p, n("return.damage", 24));
        }
    }
    /** 直接HP減算を、討伐イベントより先に報酬の与ダメへ渡す。 */
    private void creditReturnLoot(Player player, double amount) {
        if (simulatedFire()) return;
        var loot = Bukkit.getPluginManager().getPlugin("HalloweenLoot");
        if (loot == null || !loot.isEnabled()) return;
        try {
            Object recorded = loot.getClass().getMethod("recordDirectDamage", LivingEntity.class, Player.class, double.class)
                    .invoke(loot, mob, player, amount);
            if (!Boolean.TRUE.equals(recorded)) plugin.getLogger().warning("Queen return damage was not accepted by HalloweenLoot");
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().warning("HalloweenLoot 0.3.4 recordDirectDamage is required for queen return credit: " + e.getClass().getSimpleName());
        }
    }
    private void startStars() {
        snapshots.put("stars",plugin.tuning());
        int size = count("stars.count", 5); double rotation = Math.random() * Math.PI * 2;
        double min = Math.max(n("stars.min-radius", 15), n("stars.min-spacing", 12) / (2 * Math.sin(Math.PI / Math.max(2, size)))), max = Math.max(min, n("stars.max-radius", 45));
        // 等角配置を乱数回転し半径を選ぶ。既定の最小半径なら隣接距離は常に4以上。
        for (int i = 0; i < size; i++) {
            double a = rotation + i * Math.PI * 2 / size;
            double radius = min + Math.random() * (max - min);
            Location at = center().add(radius * Math.cos(a), n("stars.display-height", .6), radius * Math.sin(a));
            double scale=n("stars.scale",.8);
            ItemDisplay star = fx.put("star/"+i,"hwq_star",at,scale,scale,scale,0);
            star.setGlowColorOverride(Color.WHITE); stars.add(star);
        }
        Collections.shuffle(stars);
        renderStars(0);
        sound("stars", false);
        for (Player p : players()) p.playSound(stars.get(0).getLocation(), "block.note_block.chime", 1, .6f);
        log("StarShow", "index=0|entity=" + stars.get(0).getUniqueId());
        starProgress = 0; starInside.clear();
        starStart = now() + size * count("stars.show-repeats", 2) * ticks("stars.show-step-seconds", 1);
        starEnd = starStart + ticks("stars.limit-seconds", 15); ownBig(true);
        log("Star", "count=" + stars.size() + "|showTicks=" + (starStart - now()) + "|limitTicks=" + ticks("stars.limit-seconds", 15));
    }
    private void tickStars(int t) {
        if (starEnd == 0) return;
        if (t >= starEnd) { finishStars(false); return; }
        int highlight=-1;
        if (t < starStart) {
            int duration = ticks("stars.show-step-seconds", 1);
            int elapsed = t - (starStart - stars.size() * count("stars.show-repeats", 2) * duration);
            int index = (elapsed / duration) % stars.size();
            if (elapsed % duration == 0) {
                for (Player p : players()) p.playSound(stars.get(index).getLocation(), "block.note_block.chime", 1, (float) (.6 + index * .2));
                log("StarShow", "index=" + index + "|entity=" + stars.get(index).getUniqueId());
            }
            highlight=index;
        } else {
            for (Player p : players()) {
                int touched = -1;
                for (int i = 0; i < stars.size(); i++) if (p.getLocation().distanceSquared(stars.get(i).getLocation()
                        .subtract(0, n("stars.display-height", .6), 0)) <= Math.pow(n("stars.pickup-radius", 1.2), 2)) { touched = i; break; }
                Integer before = starInside.put(p.getUniqueId(), touched);
                if (touched >= 0 && !Objects.equals(before, touched)) {
                    boolean correct = touched == starProgress;
                    starProgress = QueenGimmickRules.starStep(starProgress, touched);
                    if (correct) { counters.add(p, -(int)n("curse.star-reduction", 10)); p.playSound(p.getLocation(), "block.note_block.chime", 1, 1.5f); }
                    else { sound("stars", true); damage(p, n("stars.wrong-damage", 12)); }
                    log("StarStep", (correct ? "ok" : "fail") + "|player=" + p.getName() + "|progress=" + starProgress);
                    if (starProgress == stars.size()) { finishStars(true); return; }
                }
                if (t % 5 == 0) p.sendActionBar(Component.text("§f光った順に踏め！"));
            }
        }
        renderStars(highlight);
    }
    private void renderStars(int highlight) {
        for(int i=0;i<stars.size();i++) {
            ItemDisplay star=stars.get(i); boolean gold=i==highlight;
            QueenDisplays.model(star,gold?"hwq_star_gold":"hwq_star");
            fx.ring("star-ring/"+i,gold?"gold":"white",star.getLocation().subtract(0,n("stars.display-height",.6),0),n("stars.ring-radius",1));
        }
    }
    private void finishStars(boolean success) {
        if (!success) sound("stars", true);
        fx.clear("star");
        for (ItemDisplay star : stars) star.remove(); stars.clear(); starInside.clear(); starEnd = starStart = 0; ownBig(false);
        if (success) { erosion.clearAll(); stun(ticks("stars.stun-seconds", 5), false); }
        else for (Player p : players()) plugin.fight().trueDamage().trueDamage(p, incoming(p, erosion.originalMax(p) * n("stars.fail-max-health-ratio", .30)), "星座つなぎ");
        log("StarResult", (success ? "ok" : "fail") + "|progress=" + starProgress);
    }
    private void startColors() {
        snapshots.put("colors",plugin.tuning());
        List<Player> targets = new ArrayList<>(players()); if (targets.isEmpty()) return;
        Collections.shuffle(targets); List<Integer> order = new ArrayList<>(List.of(0, 1, 2, 3)); Collections.shuffle(order);
        for (int i = 0; i < targets.size(); i++) colors.put(targets.get(i).getUniqueId(), order.get(i % 4));
        colorRotation = Math.random() * Math.PI * 2; colorEnd = now() + ticks("colors.charge-seconds", 8);
        colorPreviousAI = mob.hasAI(); mob.setAI(false); mob.setTarget(null); mob.teleport(center()); ownBig(true);
        sound("colors", false);
        log("Color", "rotation=" + colorRotation + "|chargeTicks=" + ticks("colors.charge-seconds", 8));
        colors.forEach((uuid, color) -> log("ColorAssign", "player=" + uuid + "|color=" + color));
    }
    private void tickColors(int t) {
        if (colorEnd == 0) return;
        if (t >= colorEnd) {
            sound("colors", true);
            int failed = 0;
            for (Player p : players()) {
                Integer color = colors.get(p.getUniqueId()); if (color == null) continue;
                Location at = p.getLocation(), c = center();
                if (!QueenGimmickRules.colorSafe(at.getX() - c.getX(), at.getZ() - c.getZ(), colorRotation, color,
                        n("colors.min-radius", 4), n("colors.max-radius", 20))) {
                    plugin.fight().trueDamage().trueDamage(p, incoming(p, erosion.originalMax(p) * n("colors.fail-max-health-ratio", .35)), "魔法陣の色合わせ"); failed++;
                }
            }
            fx.clear("color/"); colors.clear(); colorEnd = 0; ownBig(false); mob.setAI(colorPreviousAI);
            log("ColorResult", (failed == 0 ? "ok" : "fail") + "|failed=" + failed); return;
        }
        // 溜め中は中心を保持する（他のノックバック・外部移動にも追従させない）。
        if (mob.getLocation().distanceSquared(center()) > .01) mob.teleport(center());
        for (Player p : players()) {
            Integer color = colors.get(p.getUniqueId()); if (color == null) continue;
            fx.ring("color/player/"+p.getUniqueId(),MODEL_COLORS[color],p.getLocation(),n("colors.player-ring-radius",1));
            if(t%5==0) p.sendActionBar(Component.text(COLOR_NAME[color] + " §f自分の色の陣へ！"));
        }
        Set<String> activeKeys=new HashSet<>();
        for(Player p:players()) if(colors.containsKey(p.getUniqueId())) activeKeys.add("color/player/"+p.getUniqueId());
        // 離脱者の輪は即回収。色割当自体は判定期限まで維持する。
        for(UUID uuid:colors.keySet()) if(!activeKeys.contains("color/player/"+uuid)) fx.remove("color/player/"+uuid);
        for (int i=0;i<4;i++) {
            double from=colorRotation+i*Math.PI/2, radius=n("colors.max-radius",20);
            fx.put("color/sector/"+i,"hwq_sector_"+MODEL_COLORS[i],center().add(0,.08,0),radius*2,1,radius*2,from+QueenDisplays.ITEM_DISPLAY_FLIP);
            fx.put("color/boundary/"+i,"hwq_beam",center().add(0,.15,0),radius,1,1,from+QueenDisplays.ITEM_DISPLAY_FLIP);
        }
    }
    private void clearPatterns() {
        for (ItemDisplay star : stars) star.remove(); stars.clear(); starInside.clear();
        if (returning != null) { returning.display.remove(); returning.hitbox.remove(); returning = null; }
        if (mob != null) {
            if (colorEnd != 0) mob.setAI(colorPreviousAI);
            if (starEnd != 0 || colorEnd != 0) ownBig(false);
            variable("hw_clock", 0); variable("hw_return", 0);
        }
        colors.clear(); clockHitAt.clear(); clockStart = clockEnd = starStart = starEnd = colorEnd = 0;
    }

    private void addSlow(Player p, int amplifier, int duration) {
        slow.putIfAbsent(p.getUniqueId(), new SavedSlow(p, p.getPotionEffect(PotionEffectType.SLOWNESS), now(), amplifier));
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, duration, amplifier, false, false));
    }
    private void restoreSlow(UUID uuid) {
        SavedSlow saved = slow.remove(uuid); if (saved == null) return;
        PotionEffect current = saved.player.getPotionEffect(PotionEffectType.SLOWNESS);
        if (current != null && current.getAmplifier() != saved.amplifier) return;
        saved.player.removePotionEffect(PotionEffectType.SLOWNESS);
        if (saved.previous != null) {
            int duration = saved.previous.isInfinite() ? PotionEffect.INFINITE_DURATION : saved.previous.getDuration() - (now() - saved.savedAt);
            if (duration > 0 || saved.previous.isInfinite()) saved.player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,
                    duration, saved.previous.getAmplifier(), saved.previous.isAmbient(), saved.previous.hasParticles(), saved.previous.hasIcon()));
        }
    }
    private void clearShards() {
        for (Shard shard : shards) { if (shard.carrier != null) restoreSlow(shard.carrier.getUniqueId()); shard.display.remove(); }
        shards.clear(); fx.clear("shard/"); fx.remove("barrier");
    }
    @EventHandler(priority = EventPriority.MONITOR)
    public void onOutgoingResult(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || !acceptedDamage.containsKey(player.getUniqueId())) return;
        if (event instanceof EntityDamageByEntityEvent by && mob != null && by.getDamager().getUniqueId().equals(mob.getUniqueId()))
            acceptedDamage.put(player.getUniqueId(), !event.isCancelled());
    }
    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if ((shielded() || moonfall.active()) && event.getEntity().getUniqueId().equals(id)) event.setCancelled(true);
    }
    @EventHandler public void onPlayerDeath(org.bukkit.event.entity.PlayerDeathEvent event) { counters.clear(event.getEntity()); }
    @EventHandler public void onPlayerQuit(org.bukkit.event.player.PlayerQuitEvent event) { counters.clear(event.getPlayer()); }
    /** 実ダメージが50%を跨ぐ瞬間に、詠唱や大技より先に専用ロックを取る。 */
    @EventHandler(priority=org.bukkit.event.EventPriority.MONITOR,ignoreCancelled=true)
    public void onMoonfallThreshold(EntityDamageEvent event) {
        if(mob==null || !event.getEntity().getUniqueId().equals(id) || moonfall.active())return;
        double after=mob.getHealth()-event.getFinalDamage();
        if(event.getFinalDamage()>0 && moonfall.threshold(after))moonfall.start(now());
    }
    void renderMoonfall(Location at,boolean flash,boolean dark,double angle) {
        double diameter=n("moon.diameter",8);
        // 11-08 軽量化: 月落とし中の月は 2 tick ごとに送り、間は補間（回転・移動とも）
        if(now()%2!=0 && fx.get("moon")!=null)return;
        ItemDisplay display=fx.put("moon",roundTwo.dawnActive()?"hwq_moon_sphere_red":dark || !full?"hwq_moon_sphere_new":"hwq_moon_sphere_full",at,diameter,diameter,diameter,0);
        display.addScoreboardTag("hwq_moon");display.setGlowing(flash);display.setGlowColorOverride(PURPLE);
        if(display.getInterpolationDuration()!=2){display.setInterpolationDuration(2);display.setTeleportDuration(2);}
        QueenMoonfall.spin(display,diameter,angle);
    }
    void interruptForMoonfall() {
        judgement.cancel();
        clearMoonDarkness();
        if (shielded()) pending.addFirst(phase); // 中断された結界は帰還後、よろけが終わったら再試行。
        roundTwo.interrupt();
        moonfallAI=shielded() || stunEnd!=0?previousAI:colorEnd!=0?colorPreviousAI:mob.hasAI();
        if(plugin.queen()!=null)plugin.queen().interruptForMoonfall();
        if(shielded())mob.setInvulnerable(previousInvulnerable);
        clearShards();clearPatterns();
        for(UUID uuid:new ArrayList<>(slow.keySet()))restoreSlow(uuid);
        for(Orb orb:orbs)if(orb.display!=null)orb.display.remove();
        for(Orb orb:launched)if(orb.display!=null)orb.display.remove();
        orbs.clear();launched.clear();rings.clear();frozen.clear();
        moonRains.clear();darkOrbs.clear();pullTargets.clear();blinkWaves.clear();
        fx.cleanup();moonFire.clearProjectiles();moonAttacks.clearAttacks();blackHoles.cleanup();counters.interrupt();
        // MMが所有する吸引などの表示も、月の当たり判定と着地済み槍を残して片付ける。
        for(ItemDisplay display:mob.getWorld().getEntitiesByClass(ItemDisplay.class))
            if(display.getScoreboardTags().contains("hwq_fx") && !display.getScoreboardTags().contains("hwq_lance_stuck"))display.remove();
        shardEnd=sandEnd=freezeEnd=stunEnd=0;sandOwned=false;pullEnd=0;
        for(String key:List.of("hw_casting","hw_shield","hw_clock","hw_return"))variable(key,0);
        if(!simulatedFire())MythicBukkit.inst().getMobManager().getActiveMob(id)
            .ifPresent(a->a.signalMob(a.getEntity(),"HWQ_MOONFALL_INTERRUPT"));
    }
    void resumeAfterMoonfall(int elapsed,int stunTicks) {
        moon.refreshBars();
        // 非実行中の待ちも時間を消費させず、開始直前から再開。
        moonDeadline+=elapsed;healAt+=elapsed;moonMagicAt+=elapsed;sandAt+=elapsed;
        if(clockAt!=0)clockAt+=elapsed;if(returnAt!=0)returnAt+=elapsed;
        if(starAt!=0)starAt+=elapsed;if(colorAt!=0)colorAt+=elapsed;
        if(vulnerableEnd!=0)vulnerableEnd+=elapsed;if(pullReady!=0)pullReady+=elapsed;
        queenCastAt+=elapsed;queenMarkAt+=elapsed;
        moonFire.shiftTimers(elapsed);moonAttacks.shiftTimers(elapsed);counters.shiftTimers(elapsed);roundTwo.shiftTimers(elapsed);
        variable("hw_moonfall",0);variable("hw_big",0);variable("hw_gimmick",0);variable("hw_casting",0);
        previousAI=moonfallAI;stun(stunTicks,true);renderMoon();
        if(!full) {
            int remaining=Math.max(1,moonDeadline-now()+2);
            mob.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,remaining,0,false,false));
            mob.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING,remaining,0,false,false));
        }
    }
    void moonBroken() {
        clearMoonDarkness();
        roundTwo.moonBroken();
        variable("hw_moon_up", 0); fx.remove("moon"); moonFire.clearProjectiles();
        moonAttacks.clearAttacks();
        moonRains.clear(); darkOrbs.clear(); fx.clear("moonrain/"); fx.clear("moondark/");
        mob.removePotionEffect(PotionEffectType.INVISIBILITY); mob.removePotionEffect(PotionEffectType.GLOWING);
        if (colorEnd != 0 && stunEnd == 0) previousAI = colorPreviousAI;
        stun(60, shielded() || starEnd != 0 || colorEnd != 0);
    }
    void moonRestored() {
        clearMoonDarkness();
        full = true; variable("hw_moon_up", 1);
        moonDeadline = now() + ticks("moon.period-seconds", 30);
        moonMagicAt = now() + moonInterval();
        healAt = now() + ticks("moon.heal-interval-seconds", 1);
        renderMoon();
    }
    public void cleanup() {
        resist.cleanup();
        clearMoonDarkness();
        erosion.clearAll();
        if(moonfall.active() && mob!=null) {mob.setAI(moonfallAI);variable("hw_moonfall",0);variable("hw_stun",0);}
        judgement.cleanup();
        roundTwo.cleanup();
        moonfall.cleanup();pullReady=queenCastAt=queenMarkAt=0;
        moon.cleanup();
        moonFire.cleanup();
        moonAttacks.cleanup(); blackHoles.cleanup();
        snapshots.clear();
        counters.cleanup(); pressure.cleanup(); intendedDamage.clear(); acceptedDamage.clear();
        fx.cleanup(); pullTargets.clear(); pullEnd=0; blinkWaves.clear();
        moonRains.clear(); darkOrbs.clear(); moonMagicAt=0;
        clearPatterns();
        clearShards();
        for (UUID uuid : new ArrayList<>(slow.keySet())) restoreSlow(uuid);
        for (Orb orb : orbs) if (orb.display != null) orb.display.remove();
        for (Orb orb : launched) if (orb.display != null) orb.display.remove();
        orbs.clear(); launched.clear(); rings.clear(); frozen.clear(); pending.clear(); phases.clear();
        if (mob != null) {
            if (shielded()) mob.setInvulnerable(previousInvulnerable);
            if (shielded() || stunEnd != 0) mob.setAI(previousAI);
            mob.removePotionEffect(PotionEffectType.INVISIBILITY); mob.removePotionEffect(PotionEffectType.GLOWING);
            variable("hw_shield", 0);
            if (big() || sandOwned) variable("hw_big", 0);
            variable("hw_gimmick", 0);
            if (stunEnd != 0) variable("hw_stun", 0);
        }
        shardEnd = sandEnd = freezeEnd = vulnerableEnd = stunEnd = 0;
        id = null; mob = null; full = true; sandOwned = false; phase = 1;
        clockAt = returnAt = starAt = colorAt = 0;
    }
}
