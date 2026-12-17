package jp.chiikawa.hwbossarena.queen;

import java.util.*;
import jp.chiikawa.hwbossarena.HwBossArena;
import jp.chiikawa.hwbossarena.TrueDamage;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

/** 女王の反撃。戦闘ごとの呪い・打撃窓・接近時間・予兆を一か所で所有する。 */
final class QueenCounters {
    private final HwBossArena plugin;
    private final Map<String,jp.chiikawa.hwbossarena.Tuning> snapshots=new HashMap<>();
    private final QueenGimmicks gimmicks;
    private final QueenDisplays fx = new QueenDisplays();
    private final Map<UUID, Curse> curses = new HashMap<>();
    private final Map<UUID, Integer> nearby = new HashMap<>();
    private final Deque<Integer> hits = new ArrayDeque<>();
    private int staffReady, staffAt, staffFacingTick = Integer.MIN_VALUE;
    private int meleeReady, staffImpactTick = Integer.MIN_VALUE;
    private boolean staffRequested;
    private float staffYaw;
    private int ringReady, bladeReady, blinkTick = Integer.MIN_VALUE;
    private int ringAt, bladeAt, sweepEnd, sweepStart;
    private Location ringCenter, bladeCenter;
    private static final class Curse {
        final Player player;
        long stacks;
        int decayAt;
        Curse(Player player) { this.player = player; }
    }
    QueenCounters(HwBossArena plugin, QueenGimmicks gimmicks) { this.plugin = plugin; this.gimmicks = gimmicks; }
    private int now() { return Bukkit.getCurrentTick(); }
    private double n(String key, double fallback) { String prefix=key.contains(".")?key.substring(0,key.indexOf('.')):key;
        var t=snapshots.getOrDefault(prefix,plugin.tuning());
        Object value=t.get("bosses.queen.gimmicks."+key);return value instanceof Number number?number.doubleValue():fallback; }
    private int ticks(String key, double seconds) { return Math.max(1, (int)Math.round(n(key, seconds) * 20)); }
    private void log(String name, String details) {
        Mob mob = gimmicks.queen();
        if (mob != null) Bukkit.getConsoleSender().sendMessage("HWCAST|" + name + "@" + mob.getUniqueId() + "|" + details);
    }
    private boolean eligible(Player p) {
        Mob mob = gimmicks.queen();
        return mob != null && p.isOnline() && !p.isDead() && p.getHealth() > 0 && TrueDamage.playable(p)
                && p.getWorld().equals(mob.getWorld()) && !p.getScoreboardTags().contains("hwpot_hide");
    }
    long stacks(Player p) { Curse c = curses.get(p.getUniqueId()); return c == null ? 0 : c.stacks; }
    void add(Player p, int delta) {
        if (gimmicks.queen() == null || (delta > 0 && !eligible(p))) return;
        Curse c = curses.computeIfAbsent(p.getUniqueId(), key -> new Curse(p));
        c.stacks = Math.min((long)n("curse.max-stacks", 20), Math.max(0, c.stacks + delta));
        if (delta > 0) c.decayAt = now() + ticks("curse.decay-delay-seconds", 3);
        if (c.stacks == 0) curses.remove(p.getUniqueId());
        logCurse(p);
    }
    void clear(Player p) { if (curses.remove(p.getUniqueId()) != null) logCurse(p); }
    private void logCurse(Player p) {
        log("Curse", "player=" + p.getName() + "|stacks=" + stacks(p) + "|factor=" + (1 + n("curse.damage-per-stack", .03) * stacks(p)));
    }
    double scale(Player p, double amount) {
        long count = stacks(p);
        double factor = 1 + n("curse.damage-per-stack", .03) * count;
        if (count > 0) log("CurseDamage", "player=" + p.getName() + "|stacks=" + count + "|factor=" + factor
                + "|base=" + amount + "|damage=" + amount * factor);
        return amount * factor;
    }
    void melee(Player p) {
        if (!eligible(p)) return;
        add(p, (int)n("curse.stacks-per-hit", 1));
        int t = now();
        prune(t); hits.addLast(t);
        // 発動はtick末尾。MMがこのtickに転移した場合はそちらを先に確定する。
    }
    private void prune(int t) {
        int window = ticks("counter-ring.window-seconds", 3);
        while (!hits.isEmpty() && t - hits.peekFirst() >= window) hits.removeFirst();
    }
    private boolean ready() {
        return gimmicks.counterReady() && (plugin.queen() == null || !plugin.queen().casting()) && blinkTick != now();
    }
    void start(boolean blade) { start(blade, "debug"); }
    private void start(boolean blade, String trigger) {
        int t = now();
        if (!ready() || ringAt != 0 || bladeAt != 0 || sweepEnd != 0 || t < (blade ? bladeReady : ringReady)) return;
        cancelStaff(); // 月輪・月刃を杖より優先。
        Location at = gimmicks.queen().getLocation().clone();
        String key = blade ? "counter-blade" : "counter-ring";
        snapshots.put(key,plugin.tuning());
        int warning = ticks(key + ".warning-seconds", blade ? 1 : .8);
        double radius = n(key + ".radius", 5);
        if (blade) { bladeAt = t + warning; bladeReady = t + ticks(key + ".cooldown-seconds", 6); bladeCenter = at; }
        else { ringAt = t + warning; ringReady = t + ticks(key + ".cooldown-seconds", 8); ringCenter = at; }
        log(blade ? "CounterBlade" : "CounterRing", "trigger=" + trigger + "|warningTicks=" + warning
                + "|meleeHits=" + hits.size() + "|nearTicks=" + nearby.values().stream().mapToInt(first -> t - first).max().orElse(0));
        fx.ring(key, "crimson", at, radius);
        if (!blade) hits.clear();
        nearby.clear();
    }
    void blink() { blinkTick = now(); cancel(); nearby.clear(); }
    private void cancel() {
        cancelStaff(); staffRequested = false;
        snapshots.clear();
        if (ringAt != 0) log("CounterRingResult", "cancelled");
        if (bladeAt != 0 || sweepEnd != 0) log("CounterBladeResult", "cancelled");
        ringAt = bladeAt = sweepEnd = sweepStart = 0; ringCenter = bladeCenter = null; fx.cleanup();
    }
    void tick(int t) {
        fx.tick(t);
        for (Curse c : new ArrayList<>(curses.values())) {
            if (!eligible(c.player)) { clear(c.player); continue; }
            if (t >= c.decayAt) {
                long decrement = 1L + (t - c.decayAt) / ticks("curse.decay-interval-seconds", 2);
                c.stacks = Math.max(0, c.stacks - decrement);
                c.decayAt += (int)decrement * ticks("curse.decay-interval-seconds", 2);
                if (c.stacks == 0) curses.remove(c.player.getUniqueId());
                logCurse(c.player);
            }
            if (c.stacks > 0 && t % 20 == 0) c.player.sendActionBar(Component.text("月の呪いが深まっている…"));
        }
        prune(t);
        if (!ready()) { cancel(); nearby.clear(); return; }
        // 月刃は女王を中心に舞う。歩行中も予兆・被弾・beamの原点をそろえる。
        if (bladeAt != 0 || sweepEnd != 0) bladeCenter = gimmicks.queen().getLocation().clone();
        if (bladeAt != 0) fx.ring("counter-blade", "crimson", bladeCenter, n("counter-blade.radius", 5));
        if(ringAt!=0) {
            int remaining=ringAt-t;
            double swell=remaining<4?1+.35*(1-Math.max(0,remaining)/4d):1;
            fx.ring("counter-ring","crimson",ringCenter,n("counter-ring.radius",5)*swell);
        }
        if (ringAt != 0 && t >= ringAt) {
            impact(false, ringCenter); snapshots.remove("counter-ring"); ringAt = 0; ringCenter = null; fx.remove("counter-ring");
        }
        if (bladeAt != 0 && t >= bladeAt) {
            impact(true, bladeCenter); bladeAt = 0; fx.remove("counter-blade");
            sweepStart = t; sweepEnd = t + ticks("counter-blade.sweep-seconds", .5);
        }
        if (sweepEnd != 0) {
            if (t >= sweepEnd) { sweepEnd = 0; snapshots.remove("counter-blade"); bladeCenter = null; fx.clear("counter-sweep"); }
            else {
                double angle=2*Math.PI*(t-sweepStart)/Math.max(1,sweepEnd-sweepStart-1);
                fx.put("counter-sweep", "hwq_beam", bladeCenter.clone().add(0,1,0),n("counter-blade.radius",5),1,1,angle);
                Location at=bladeCenter.clone().add(Math.cos(angle)*3,1,Math.sin(angle)*3);
                fx.put("counter-sweep/crescent","hwq_crescent",at,5,5,5,angle);
                QueenParticles.swirl(at,bladeCenter.clone().add(0,1,0),org.bukkit.Particle.CRIT,1,.35);
            }
        }
        if (gimmicks.counterVariable("hw_auto") != 1) { nearby.clear(); tickStaff(t, false); return; }
        if (hits.size() >= (int)n("counter-ring.hits", 8)) start(false, "melee");
        Set<UUID> present = new HashSet<>();
        for (Player p : gimmicks.queen().getWorld().getPlayers()) if (eligible(p)
                && p.getLocation().distanceSquared(gimmicks.queen().getLocation()) <= Math.pow(n("counter-blade.radius", 5), 2)) {
            UUID uid = p.getUniqueId(); present.add(uid); nearby.putIfAbsent(uid, t);
            if (t - nearby.get(uid) >= ticks("counter-blade.presence-seconds", 2)) { start(true, "proximity"); break; }
        }
        nearby.keySet().retainAll(present);
        tickStaff(t, true);
    }
    // デバッグもtick末尾まで待ち、同tickの転移・月刃を先に確定する。
    void staff() { staffRequested = true; }
    Float staffYaw() { return staffAt != 0 || staffFacingTick == now() ? staffYaw : null; }
    private void cancelStaff() {
        if (staffAt != 0) log("StaffStrikeResult", "cancelled");
        staffAt = 0; staffFacingTick = Integer.MIN_VALUE; snapshots.remove("staff-strike");
    }
    private void tickStaff(int t, boolean automatic) {
        boolean requested = staffRequested; staffRequested = false;
        if (!ready() || ringAt != 0 || bladeAt != 0 || sweepEnd != 0) { cancelStaff(); return; }
        Mob queen = gimmicks.queen();
        if (staffAt != 0) {
            staffFacingTick = t;
            queen.setRotation(staffYaw, 0);
            Location at = queen.getLocation().clone(); at.setYaw(staffYaw); at.setPitch(0);
            if (t < staffAt) { staffArc(at, false); return; }
            gimmicks.sound("staff", true);
            staffImpactTick = t;
            queen.swingMainHand(); staffArc(at, true);
            double radius = n("staff-strike.range", 4), angle = Math.min(360, n("staff-strike.angle", 90));
            Vector facing = at.getDirection().setY(0).normalize();
            int hits = 0;
            for (Player p : queen.getWorld().getPlayers()) if (eligible(p)) {
                Vector delta = p.getLocation().toVector().subtract(at.toVector());
                if (delta.lengthSquared() > radius * radius) continue;
                Vector outward = delta.clone().setY(0);
                if (outward.lengthSquared() < 1e-10) outward = facing.clone();
                else outward.normalize();
                if (outward.dot(facing) + 1e-9 < Math.cos(Math.toRadians(angle / 2))) continue;
                gimmicks.erosionDamage(p, n("staff-strike.damage", 10), "staff");
                p.setVelocity(outward.multiply(n("staff-strike.knockback", 1.2)).setY(n("staff-strike.knockback-y", .35)));
                hits++;
            }
            log("StaffStrikeResult", "hits=" + hits + "|damage=" + n("staff-strike.damage", 10));
            staffAt = 0; snapshots.remove("staff-strike");
            return;
        }
        if ((!automatic && !requested) || t < staffReady) return;
        double radius = n("staff-strike.range", 4);
        Player target = queen.getWorld().getPlayers().stream().filter(this::eligible)
                .filter(p -> p.getLocation().distanceSquared(queen.getLocation()) <= radius * radius)
                .min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(queen.getLocation()))).orElse(null);
        if (target == null) return;
        snapshots.put("staff-strike", plugin.tuning());
        Location at = queen.getLocation().clone();
        Vector direction = target.getLocation().toVector().subtract(at.toVector()).setY(0);
        if (direction.lengthSquared() > 1e-10) at.setDirection(direction);
        staffYaw = at.getYaw(); queen.setRotation(staffYaw, 0);
        int warning = Math.max(1, (int)Math.round(n("staff-strike.warning-ticks", 6)));
        staffAt = t + warning;
        staffReady = t + Math.max(1, (int)Math.round(n("staff-strike.interval-ticks", 30)));
        staffArc(at, false);
        gimmicks.sound("staff", false);
        queen.getWorld().playSound(at, "entity.player.attack.sweep", 1, .65f);
        log("StaffStrike", "target=" + target.getName() + "|warningTicks=" + warning);
    }
    void tickMelee(int t) {
        if (!gimmicks.counterReady() || (plugin.queen() != null && plugin.queen().casting()) || t < meleeReady) return;
        if (staffImpactTick == t) { meleeReady = t + 1; return; }
        Mob queen = gimmicks.queen();
        if (!(queen.getTarget() instanceof Player target) || !eligible(target)) return;
        double range = n("melee.range", 2.5);
        if (target.getLocation().distanceSquared(queen.getLocation()) > range * range) return;
        meleeReady = t + Math.max(1, (int)n("melee.interval-ticks", 20));
        queen.swingMainHand();
        queen.getWorld().playSound(queen.getLocation(), "entity.player.attack.strong", 1, 1);
        // 11-07 月が壊れている間の通常攻撃: 攻撃力 moon-down.damage（damage-scale を掛けない最終値）＋確定＋呪い。
        // 与えたダメージの splash-ratio を、女王の半径 splash-radius 以内の他のプレイヤーへノックバックなし（確定）で
        boolean down = gimmicks.moonDown();
        double before = target.getHealth();
        if (down) gimmicks.damageWithBonus(target, n("melee.moon-down.damage", 13) / gimmicks.damageScale(), "melee.moon-down.true-bonus", 2);
        else gimmicks.damageWithBonus(target, n("melee.damage", 14), "melee.true-bonus", 2);
        if (down) {
            add(target, (int) n("melee.moon-down.curse", 1));
            double dealt = Math.max(0, before - (target.isDead() ? 0 : target.getHealth()));
            double splash = dealt * n("melee.moon-down.splash-ratio", .3), r = n("melee.moon-down.splash-radius", 4);
            if (splash > 0) for (Player p : gimmicks.areaPlayers())
                if (!p.equals(target) && p.getLocation().distanceSquared(queen.getLocation()) <= r * r)
                    plugin.fight().trueDamage().quiet(p, splash);
            if (splash > 0) QueenParticles.shockwave(queen.getLocation().add(0, .2, 0), QueenParticles.PURPLE, 24, r, .1);
            log("MeleeMoonDown", "player=" + target.getName() + "|dealt=" + dealt + "|splash=" + splash);
        }
        gimmicks.fireVariable("hw_nohit", 0);
        log("MeleeHit", "player=" + target.getName() + "|damage=" + n("melee.damage", 14) * gimmicks.damageScale()
                + "|trueBonus=" + n("melee.true-bonus", 2) + "|tick=" + t);
    }
    private void staffArc(Location center, boolean impact) {
        double half = Math.toRadians(Math.min(360, n("staff-strike.angle", 90)) / 2);
        double yaw = Math.toRadians(staffYaw), radius = n("staff-strike.range", 4) * (impact ? .8 : .65);
        for (int i = 0; i <= 16; i++) {
            double a = yaw - half + 2 * half * i / 16;
            double x = -Math.sin(a), z = Math.cos(a);
            Location at = center.clone().add(x * radius, 1, z * radius);
            QueenParticles.emit(at, org.bukkit.Particle.DUST, 0, x, 0, z, impact ? .4 : .15,
                    new org.bukkit.Particle.DustOptions(QueenParticles.CRIMSON, 1));
            QueenParticles.directed(at, org.bukkit.Particle.CRIT, new Vector(x, 0, z), impact ? .4 : .15);
            if (impact && i % 4 == 0) QueenParticles.emit(at, org.bukkit.Particle.SWEEP_ATTACK, 1, 0, 0, 0, 0, null);
        }
    }
    private void impact(boolean blade, Location at) {
        String key = blade ? "counter-blade" : "counter-ring";
        double radius = n(key + ".radius", 5), amount = n(key + ".damage", blade ? 12 : 14);
        if(blade) {
            QueenParticles.burst(at.clone().add(0,1,0),org.bukkit.Particle.SWEEP_ATTACK,3,1);
            QueenParticles.dust(at.clone().add(0,1,0),QueenParticles.CRIMSON,12,1.5);
        } else {
            QueenParticles.shockwave(at,org.bukkit.Particle.FLAME,72,.55,.22);
            QueenParticles.ring(at,radius,.4,org.bukkit.Particle.DUST,QueenParticles.CRIMSON,24,0);
        }
        int count = 0;
        for (Player p : gimmicks.queen().getWorld().getPlayers()) if (eligible(p)
                && p.getLocation().distanceSquared(at) <= radius * radius) {
            gimmicks.counterDamage(p, amount); count++;
            if (!blade) {
                Vector outward = p.getLocation().toVector().subtract(at.toVector()).setY(0);
                if (outward.lengthSquared() < .000001) outward = new Vector(1,0,0);
                p.setVelocity(outward.normalize().multiply(n(key + ".knockback", 1.5)).setY(n(key + ".knockback-y", .5)));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks(key + ".slow-seconds", 2), 1, false, false));
            }
        }
        log(blade ? "CounterBladeResult" : "CounterRingResult", "hits=" + count + "|damage=" + amount);
    }
    void interrupt() {cancel();hits.clear();nearby.clear();}
    void shiftTimers(int elapsed) {if(staffReady!=0)staffReady+=elapsed;if(ringReady!=0)ringReady+=elapsed;if(bladeReady!=0)bladeReady+=elapsed;for(Curse c:curses.values())c.decayAt+=elapsed;}
    void cleanup() { cancel(); curses.clear(); hits.clear(); nearby.clear(); staffReady = ringReady = bladeReady = meleeReady = 0; staffImpactTick = Integer.MIN_VALUE; blinkTick = Integer.MIN_VALUE; }
}
