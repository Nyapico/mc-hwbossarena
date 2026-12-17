package jp.chiikawa.hwbossarena.king;

import java.util.List;
import java.util.Objects;
import jp.chiikawa.hwbossarena.HwBossArena;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.scheduler.BukkitTask;

/** MythicMobs command names/arguments are kept verbatim. */
public final class KingCommands implements CommandExecutor, Listener {
    private final KingContext context;
    private final java.util.Map<String,jp.chiikawa.hwbossarena.Tuning> snapshots=new java.util.HashMap<>();
    private final ChainSkill chain;
    private final MidnightSkill midnight;
    private final TurretSkill turrets;
    private final SwapSkill swap;
    private final MarkSkill mark;
    private final ChainHitSkill chainHit;
    private final SplitSkill split;
    private final MeteorSkill meteor;
    private final LaserSkill laser;
    private final ReviveSkill revive;
    private final BlastSkill blast;
    private final GhostfireSkill ghostfire;
    private final ShareSkill share;
    private final FissureSkill fissure;
    private final DrainSkill drain;
    private final GrabSkill grab;
    private final ShieldSkill shield;
    private final UpliftSkill uplift;
    private final SoulsSkill souls;
    private final LifeFieldSkill lifefield;
    private final FieldFloor floor;
    private final GhostSkill ghosts;
    private final HelpingSkill helping;
    private final ShelterSkill shelter;
    private BukkitTask reviveTimer;
    private BukkitTask ghostTimer;

    public KingCommands(HwBossArena plugin) {
        context = new KingContext(plugin);
        chain = new ChainSkill(context);
        mark = new MarkSkill(context, chain);
        chain.setMark(mark);
        midnight = new MidnightSkill(context);
        turrets = new TurretSkill(context);
        swap = new SwapSkill(context);
        chainHit = new ChainHitSkill(context);
        split = new SplitSkill(context);
        meteor = new MeteorSkill(context);
        laser = new LaserSkill(context);
        revive = new ReviveSkill(context);
        blast = new BlastSkill(context);
        ghostfire = new GhostfireSkill(context);
        share = new ShareSkill(context);
        fissure = new FissureSkill(context);
        drain = new DrainSkill(context);
        grab = new GrabSkill(context);
        shield = new ShieldSkill(context);
        uplift = new UpliftSkill(context);
        souls = new SoulsSkill(context);
        lifefield = new LifeFieldSkill(context);
        floor = new FieldFloor(context);
        ghosts = new GhostSkill(context);
        helping = new HelpingSkill(context, ghosts);
        shelter = new ShelterSkill(context, ghosts);
        context.fight.registerStateField("chain", chain::status);
        context.fight.registerStateField("mark", mark::status);
        context.fight.registerStateField("revive", revive::status);
        context.fight.registerStateField("revivec", revive::centerStatus);
        context.fight.registerStateField("share", () -> context.state("share"));
        context.fight.registerStateField("ghost", () -> context.state("ghost"));
        context.fight.registerStateField("souls", () -> context.state("souls"));
    }

    public void register() {
        for (String name : List.of("hwkingchain", "hwkingchainhit", "hwkingsafe", "hwkingmidnight",
                "hwkingturrets", "hwkturretaim", "hwkingswap", "hwkingmark",
                "hwkingsplit", "hwkingsplitdmg", "hwkingmeteor", "hwkingmeteor1", "hwkinglaser", "hwkingblast",
                "hwkingghostfire", "hwkingshare", "hwkingfissure", "hwkingdrain", "hwkinggrab", "hwkingshield",
                "hwkinguplift", "hwkingsouls", "hwkinglifefield", "hwfield", "hwkselfrevive", "hwkingshelter"))
            Objects.requireNonNull(context.plugin.getCommand(name), name).setExecutor(this);
        Bukkit.getPluginManager().registerEvents(this, context.plugin);
        floor.load();
        shelter.clear();
        helping.clearTags();
        reviveTimer = Bukkit.getScheduler().runTaskTimer(context.plugin, this::second, 20, 20);
    }

    /** Register after FightTracker's HWSTATE2 timer: original order is revive, log, fragments, helping. */
    public void startGhostTimer() {
        ghostTimer = Bukkit.getScheduler().runTaskTimer(context.plugin, this::halfSecond, 10, 10);
    }

    /** 11-09 /hwbossarena revive */
    public boolean forceRevive() { return Boolean.TRUE.equals(context.during(() -> context.world() != null && revive.force())); }

    private void second() {
        context.during(() -> { if (context.world() != null) revive.second(); return null; });
    }

    private void halfSecond() {
        context.during(() -> {
            if (context.world() != null) ghosts.tick();
            helping.tick();
            return null;
        });
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equals("hwfield")) {
            if (sender instanceof Player && !sender.hasPermission("op")) return true;
            return floor.command(args);
        }
        if (sender instanceof Player) return true;
        String name=command.getName();
        String family=switch(name) {case "hwkingsafe", "hwkingmidnight" -> "midnight";case "hwkingshield" -> "shield";case "hwkingsplit", "hwkingsplitdmg" -> "split";default -> null;};
        boolean start=name.equals("hwkingsafe") || (args.length>0 && (args[0].equals("start") || args[0].equals("warn")));
        if(family!=null && start && (!family.equals("shield") || args[0].equals("warn") || !snapshots.containsKey(family))) snapshots.put(family,context.plugin.tuning());
        var snapshot=family==null?context.plugin.tuning():snapshots.getOrDefault(family,context.plugin.tuning());
        boolean result=context.plugin.withTuning(snapshot,()->context.during(() -> execute(sender, command, args)));
        if(name.equals("hwkingmidnight") || (family!=null && args.length>0 && args[0].equals("end")))snapshots.remove(family);
        return result;
    }

    private boolean execute(CommandSender sender, Command command, String[] args) {
        try {
            return switch (command.getName()) {
                case "hwkingchain" -> { if (args.length != 0) yield false; chain.cast(); yield true; }
                case "hwkingmark" -> { if (args.length != 0) yield false; mark.cast(); yield true; }
                case "hwkingsafe" -> { if (args.length != 0) yield false; if (context.world() != null) midnight.safe(); yield true; }
                case "hwkingmidnight" -> { if (args.length != 0) yield false; if (context.world() != null) midnight.strike(); yield true; }
                case "hwkingswap" -> { if (args.length < 1) yield false; swap.cast(String.join(" ", args)); yield true; }
                case "hwkingturrets" -> { if (args.length != 2) yield false; turrets.cast(number(args[0]), number(args[1])); yield true; }
                case "hwkturretaim" -> { if (args.length < 1 || args.length > 2) yield false; turrets.aim(args[0], args.length == 2 ? number(args[1]) : 33); yield true; }
                case "hwkingchainhit" -> { if (args.length < 2) yield false; chainHit.cast(args[0], number(args[1]), args.length > 2 ? String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)) : "king"); yield true; }
                case "hwkingsplit" -> { if (args.length < 2) yield false; split.cast(args[0], String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length))); yield true; }
                case "hwkingsplitdmg" -> { if (args.length < 1) yield false; split.damage(number(args[0]), args.length > 1 ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)) : ""); yield true; }
                case "hwkingmeteor" -> { if (args.length != 0) yield false; meteor.cast(); yield true; }
                case "hwkingmeteor1" -> { if (args.length != 2) yield false; meteor.single(number(args[0]), number(args[1])); yield true; }
                case "hwkinglaser" -> { if (args.length != 2) yield false; laser.cast(number(args[0]), number(args[1])); yield true; }
                case "hwkingblast" -> { if (args.length < 1) yield false; blast.cast(String.join(" ", args)); yield true; }
                case "hwkingghostfire" -> { if (args.length != 0) yield false; ghostfire.cast(); yield true; }
                case "hwkingshare" -> { if (args.length != 0) yield false; share.cast(); yield true; }
                case "hwkingfissure" -> { if (args.length < 1) yield false; fissure.cast(String.join(" ", args)); yield true; }
                case "hwkingdrain" -> { if (args.length < 1) yield false; drain.cast(String.join(" ", args)); yield true; }
                case "hwkinggrab" -> { if (args.length < 1) yield false; grab.cast(String.join(" ", args)); yield true; }
                case "hwkingshield" -> { if (args.length < 2) yield false; shield.cast(args[0], String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length))); yield true; }
                case "hwkinguplift" -> { if (args.length < 1) yield false; uplift.cast(String.join(" ", args)); yield true; }
                case "hwkingsouls" -> { if (args.length < 1) yield false; souls.cast(String.join(" ", args)); yield true; }
                case "hwkinglifefield" -> { if (args.length < 1) yield false; lifefield.cast(String.join(" ", args)); yield true; }
                case "hwkselfrevive" -> { if (args.length < 1) yield false; ghosts.command(sender, String.join(" ", args)); yield true; }
                case "hwkingshelter" -> { if (args.length < 1) yield false; shelter.cast(String.join(" ", args)); yield true; }
                default -> false;
            };
        } catch (NumberFormatException e) { return false; }
    }

    private static double number(String text) {
        double value = Double.parseDouble(text);
        if (!Double.isFinite(value)) throw new NumberFormatException(text);
        return value;
    }

    /** Called after the original 958–962 damage tally, before shield cancellation at 1540–1549. */
    public void shieldDamage(EntityDamageByEntityEvent event, Player attacker) { shield.damage(event, attacker); }

    public void guardDamage(EntityDamageByEntityEvent event) {
        shelter.damage(event);
        helping.damage(event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSkillDamage(EntityDamageEvent event) {
        uplift.damage(event);
        souls.damage(event);
        if (!(event instanceof EntityDamageByEntityEvent)) shelter.damage(event);
    }

    /** Wipe already owns the exact interleaved removal commands; other exits remove our entities here. */
    public void cleanup(boolean wipe) {
        snapshots.clear();
        if(context.plugin.triggers()!=null)context.plugin.triggers().clear();
        context.cancel();
        chain.cleanup(wipe);
        mark.cleanup();
        midnight.cleanup(wipe);
        turrets.cleanup(wipe);
        chainHit.cleanup();
        split.cleanup(wipe);
        laser.cleanup();
        revive.cleanup();
        shield.cleanup();
        uplift.cleanup();
        souls.cleanup(wipe);
        floor.cleanup(wipe);
        ghosts.cleanup();
        helping.clearTags();
        shelter.clear();
        context.fight.setSource(null);
        context.fight.setLocked(false);
        context.fight.temporary().keySet().removeIf(key -> key.startsWith("-hwk::chain")
                || key.startsWith("-hwk::mark") || key.startsWith("-hwkst::chain")
                || key.startsWith("-hwkst::mark") || key.startsWith("-hwkm::") || key.startsWith("-hwkc::")
                || key.startsWith("-hwkst::share") || key.startsWith("-hwkst::ghost") || key.startsWith("-hwkst::soul"));
    }

    public void shutdown() {
        if (reviveTimer != null) reviveTimer.cancel();
        if (ghostTimer != null) ghostTimer.cancel();
        cleanup(false);
        floor.shutdown();
    }
}
