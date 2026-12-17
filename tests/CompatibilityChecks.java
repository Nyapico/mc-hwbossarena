package jp.chiikawa.hwbossarena;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Zombie;
import org.bukkit.entity.MagmaCube;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.command.RemoteConsoleCommandSender;
import jp.chiikawa.hwbossarena.king.KingCommands;
import jp.chiikawa.hwbossarena.queen.QueenMechanics;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;

/** Fake scheduler/console tests. No Paper server or network is started. */
public final class CompatibilityChecks {
    private static final List<String> commands = new ArrayList<>();
    private static final List<String> lines = new ArrayList<>();
    private record ApiCall(Object target, String method, Object[] args) {}
    private static final List<ApiCall> apiCalls = new ArrayList<>();
    private static long calls(Object target, String method) {
        return apiCalls.stream().filter(c -> c.target == target && c.method.equals(method)).count();
    }
    private static final Map<String, org.bukkit.scoreboard.Team> teams = new LinkedHashMap<>();
    private static final Map<String, org.bukkit.scoreboard.Objective> objectives = new HashMap<>();
    private static final Map<org.bukkit.NamespacedKey, org.bukkit.boss.KeyedBossBar> bossBars = new HashMap<>();
    private static final Map<Integer, Task> tasks = new LinkedHashMap<>();
    private static final List<Player> online = new ArrayList<>();
    private static List<Player> worldPlayerOrder;
    private static final Map<UUID, Entity> entities = new LinkedHashMap<>();
    private static final List<Object[]> particles = new ArrayList<>();
    private static final List<String> broadcasts = new ArrayList<>();
    private static long tick;
    private static int nextId;
    private static HwBossArena plugin;
    private static boolean routeNewCommands, failBackupClone, failRestoreClone;
    private static boolean skriptEnabled, primaryThread = true;
    private static final Map<Cell, SavedBlock> floorBlocks = new HashMap<>();
    private static final Map<org.bukkit.structure.Structure, FakeStructure> structures = new java.util.IdentityHashMap<>();
    private static final Set<String> chunkTickets = new java.util.HashSet<>();

    public static void main(String[] args) throws Exception {
        ConsoleCommandSender console = proxy(ConsoleCommandSender.class, (p, m, a) -> {
            if (m.equals("sendMessage") && a[0] instanceof String s) lines.add(s);
            return null;
        });
        PluginManager manager = proxy(PluginManager.class, (p, m, a) ->
                m.equals("isPluginEnabled") ? skriptEnabled && "Skript".equals(a[0]) : null);
        TestRegistries.install();
        World world = proxy(World.class, (p, m, a) -> switch (m) {
            case "getName" -> "arena";
            case "getEntities", "getLivingEntities" -> new ArrayList<>(entities.values());
            case "getPlayers" -> worldPlayerOrder == null ? online : worldPlayerOrder;
            case "getSpawnLocation" -> new Location((World) p, 0.5, 65, -85.5);
            case "getEntitiesByClass" -> entities.values().stream().filter(e -> ((Class<?>) a[0]).isInstance(e)).toList();
            case "getNearbyEntities" -> entities.values().stream().filter(e -> {
                Location at = (Location) a[0], loc = e.getLocation();
                return Math.abs(at.getX() - loc.getX()) <= (double) a[1]
                        && Math.abs(at.getY() - loc.getY()) <= (double) a[2] && Math.abs(at.getZ() - loc.getZ()) <= (double) a[3];
            }).toList();
            case "getBlockAt" -> block(a[0] instanceof Location at ? at : new Location((World)p, ((Number)a[0]).doubleValue(), ((Number)a[1]).doubleValue(), ((Number)a[2]).doubleValue()));
            case "spawn" -> {
                if(org.bukkit.entity.ItemDisplay.class.isAssignableFrom((Class<?>)a[1])) {
                    Entity display=jp.chiikawa.hwbossarena.queen.QueenDisplayChecks.spawn((Location)a[0],(Class<?>)a[1]);
                    entities.put(display.getUniqueId(),display);yield display;
                }
                if (org.bukkit.entity.Display.class.isAssignableFrom((Class<?>)a[1])) {
                    UUID id = UUID.randomUUID(); Location at = ((Location)a[0]).clone();
                    Entity display = proxy(((Class<?>)a[1]).asSubclass(Entity.class), (q,n,b) -> switch(n) {
                        case "getUniqueId" -> id;
                        case "getLocation" -> at.clone();
                        case "getWorld" -> at.getWorld();
                        case "getType" -> EntityType.BLOCK_DISPLAY;
                        case "getTransformation" -> new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.Quaternionf(), new org.joml.Vector3f(1), new org.joml.Quaternionf());
                        default -> null;
                    });
                    entities.put(id, display);
                    for (Object argument : a) if (argument instanceof java.util.function.Consumer<?> consumer) ((java.util.function.Consumer<Entity>)consumer).accept(display);
                    yield display;
                }
                Entity mob = new Soul((World)p,(Location)a[0],(Class<?>)a[1]).mob;
                for (Object argument : a) if (argument instanceof java.util.function.Consumer<?> consumer) ((java.util.function.Consumer<Entity>)consumer).accept(mob);
                yield mob;
            }
            case "addPluginChunkTicket" -> chunkTickets.add(a[0] + "," + a[1]);
            case "removePluginChunkTicket" -> chunkTickets.remove(a[0] + "," + a[1]);
            case "spawnParticle" -> { particles.add(a); yield null; }
            default -> null;
        });
        BukkitScheduler scheduler = proxy(BukkitScheduler.class, (p, m, a) -> {
            if (m.startsWith("runTask")) {
                Task task = new Task(++nextId, (Runnable) a[1], m.contains("Timer") ? ((Number) a[3]).longValue() : 0, tick + (a.length > 2 ? ((Number) a[2]).longValue() : 0));
                tasks.put(task.id, task);
                return task;
            }
            if (m.equals("cancelTask")) tasks.get((Integer) a[0]).cancel();
            return null;
        });
        Server server = proxy(Server.class, (p, m, a) -> switch (m) {
            case "getLogger" -> Logger.getLogger("HwBossArenaTest");
            case "getName", "getVersion", "getBukkitVersion" -> "test";
            case "getConsoleSender" -> console;
            case "createCommandSender" -> proxy(ConsoleCommandSender.class,(q,n,b) -> n.equals("hasPermission") || n.equals("isOp") ? true : null);
            case "getPluginManager" -> manager;
            case "getScheduler" -> scheduler;
            case "getCurrentTick" -> (int) tick;
            case "isPrimaryThread" -> primaryThread;
            case "getMessenger" -> proxy(org.bukkit.plugin.messaging.Messenger.class, (q, n, b) -> null);
            case "getWorld" -> world;
            case "getWorlds" -> List.of(world);
            case "getPlayerExact" -> online.stream().filter(player -> player.getName().equals(a[0])).findFirst().orElse(null);
            case "getScoreboardManager" -> proxy(org.bukkit.scoreboard.ScoreboardManager.class, (q,n,b) -> n.equals("getMainScoreboard") ? scoreboard() : null);
            case "getBossBar" -> bossBars.get(a[0]);
            case "createBossBar" -> { var key = (org.bukkit.NamespacedKey)a[0]; var bar = proxy(org.bukkit.boss.KeyedBossBar.class,(q,n,b) -> n.equals("getKey") ? key : null); bossBars.put(key,bar); yield bar; }
            case "removeBossBar" -> bossBars.remove(a[0]) != null;
            case "createBlockData" -> proxy(org.bukkit.block.data.BlockData.class, (q,n,b) -> n.equals("getAsString") ? a[0].toString() : n.equals("getMaterial") ? org.bukkit.Material.matchMaterial(a[0].toString()) : null);
            case "getOnlinePlayers" -> online;
            case "getEntity" -> entities.get(a[0]);
            case "selectEntities" -> select((String)a[1]);
            case "getStructureManager" -> structureManager();
            case "getUnsafe" -> proxy(org.bukkit.UnsafeValues.class, (q, n, b) -> n.equals("createDamageSourceBuilder")
                    ? proxy(org.bukkit.damage.DamageSource.Builder.class, (r, o, c) -> o.equals("build")
                            ? proxy(org.bukkit.damage.DamageSource.class, (x, y, z) -> y.equals("getDamageType") ? b[0] : null) : r) : null);
            case "getOfflinePlayer" -> proxy(org.bukkit.OfflinePlayer.class, (q, n, b) -> n.equals("getName") ? a[0].toString() : null);
            case "broadcast" -> { broadcasts.add(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize((net.kyori.adventure.text.Component) a[0])); yield 1; }
            case "getPlayer" -> online.stream().filter(player -> player.getUniqueId().equals(a[0]) || player.getName().equals(a[0])).findFirst().orElse(null);
            case "dispatchCommand" -> { String s = (String) a[1]; commands.add(s); if (routeNewCommands) simulateCommand(s, world, console); yield true; }
            default -> null;
        });
        // Bukkit.setServer emits Paper build metadata, which a fake server does not provide.
        set(Bukkit.class, null, "server", server);
        File folder = new File("tests/.runtime");
        Files.createDirectories(folder.toPath());
        File stateFile = new File(folder, "state.yml");
        Files.deleteIfExists(stateFile.toPath());
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field singleton = unsafeClass.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        Object unsafe = singleton.get(null);
        plugin = (HwBossArena) unsafeClass.getMethod("allocateInstance", Class.class).invoke(unsafe, HwBossArena.class);
        set(JavaPlugin.class, plugin, "server", server);
        set(JavaPlugin.class, plugin, "logger", Logger.getLogger("HwBossArenaTest"));
        set(HwBossArena.class, plugin, "vanilla", new VanillaExecutor(plugin));
        set(JavaPlugin.class, plugin, "dataFolder", new File(folder, "server/plugins/HwBossArena"));
        YamlConfiguration config = new YamlConfiguration();
        config.set("arena.world", "arena");
        config.set("arena.radius", 120);
        // The mock arena has a flat floor at Y=64; production center uses the Y=67 pedestal.
        config.set("bosses.king.center", List.of(0.5, 65.0, -85.5));
        config.set("bosses.queen.center", List.of(0.5, 65.0, -85.5));
        config.set("countdown-seconds", 2);
        set(JavaPlugin.class, plugin, "newConfig", config);
        BossDef king = new BossDef("king", "HW_PumpkinKing", "カボチャ大王", "大王", EntityType.WITHER_SKELETON,
                List.of(0.5, 65.0, -85.5), List.of("HW_PumpkinKing", "HW_KingLantern", "HW_KingDecoy", "HW_SafeLight", "HW_ArenaCenter",
                        "HW_KingTurret", "HW_KingTurretBeam", "HW_KingClone", "HW_KingMinionZombie", "HW_KingMinionGhost"));
        BossDef queen = new BossDef("queen", "HW_NightQueen", "宵闇の女王", "女王", EntityType.EVOKER,
                king.center(), List.of());
        config.set("king.shelter.charge-seconds",10); // Legacy timing regressions; current defaults are tested by TuningChecks.
        config.set("bosses.queen.cleanup",List.of());
        set(HwBossArena.class, plugin, "scope",new ThreadLocal<Tuning>());
        set(HwBossArena.class, plugin, "tuning",new java.util.concurrent.atomic.AtomicReference<Tuning>());
        applyConfig();
        StateStore store = new StateStore(folder);
        set(HwBossArena.class, plugin, "store", store);
        ArenaController arena = new ArenaController(plugin);
        set(HwBossArena.class, plugin, "controller", arena);
        FightTracker fight = new FightTracker(plugin);
        set(HwBossArena.class, plugin, "fight", fight);
        arena.load();

        check(lines.equals(List.of("BOSSARENA:idle")), "on load resets idle");
        arena.countdown(king, "Tester");
        check(lines.subList(1, 4).equals(List.of("BOSSARENA:boss king", "BOSSARENA:countdown", "BOSSARENA:countdown-by Tester")), "wire ordering");
        int oldTimer = nextId;
        arena.countdown(queen, "Other");
        check(arena.boss().id().equals("king"), "second boss denied during countdown");
        arena.reset();
        arena.countdown(queen, "Tester");
        tasks.get(oldTimer).runnable.run();
        check(tasks.get(oldTimer).cancelled, "old timer cancelled across reset/new countdown");
        int newTimer = nextId;
        tasks.get(newTimer).runnable.run();
        tasks.get(newTimer).runnable.run();
        check(arena.state() == ArenaState.FIGHT, "new countdown finishes");
        check(commands.stream().filter(s -> s.startsWith("mm m spawn")).toList()
                .equals(List.of("mm m spawn HW_NightQueen 1 arena,0,65,-86")), "only selected boss spawns");
        check(!arena.selectBoss(king), "second boss denied during fight");
        check(new StateStore(folder).yaml().getString("kc.state").equals("fight"), "state is durable");

        fight.start(UUID.randomUUID());
        UUID dead = UUID.randomUUID();
        fight.setDead(dead, true);
        check(new StateStore(folder).yaml().getBoolean("hwk.active"), "active is durable");
        check(new StateStore(folder).yaml().getBoolean("hwk.dead." + dead), "dead is durable");
        fight.release();
        check(lines.get(lines.size() - 1).equals("HWEND|"), "fight end wire line");
        fight.setDead(dead, false);
        ArenaController reloaded = new ArenaController(plugin);
        set(HwBossArena.class, plugin, "controller", reloaded);
        reloaded.load();
        check(reloaded.state() == ArenaState.FIGHT && reloaded.boss().id().equals("queen"), "fight preserved on load");
        reloaded.reset();

        // Skript console commands reject players only; RCON and other senders are accepted.
        Class<?> executorClass = Class.forName("jp.chiikawa.hwbossarena.commands.CountdownCommands");
        var constructor = executorClass.getDeclaredConstructor(HwBossArena.class);
        constructor.setAccessible(true);
        CommandExecutor executor = (CommandExecutor) constructor.newInstance(plugin);
        Command command = new Command("hwbosscountdown") {
            @Override public boolean execute(CommandSender s, String l, String[] a) { return false; }
        };
        Player otherSender = proxy(Player.class, (p, m, a) -> m.equals("hasPermission") ? true : null);
        executor.onCommand(otherSender, command, command.getName(), new String[]{"king", "Tester"});
        check(reloaded.state() == ArenaState.IDLE, "console restriction");
        executor.onCommand(console, command, command.getName(), new String[]{"king", "Tester"});
        check(reloaded.state() == ArenaState.COUNTDOWN, "console accepted");

        reloaded.reset();
        CommandSender rcon = proxy(RemoteConsoleCommandSender.class, (p, m, a) -> true);
        executor.onCommand(rcon, command, command.getName(), new String[]{"king", "Tester"});
        check(reloaded.state() == ArenaState.COUNTDOWN, "RCON accepted");
        check(!broadcasts.isEmpty(), "broadcast uses server Component API");

        // Compare the numeric wire renderer directly to the source jar's pure formatting method.
        for (double d : new double[]{0, -0.0001, 5, 3.9, 5.555, 12.345, 0.005, 99999.999}) {
            String source = ch.njol.util.StringUtils.toString(d, 2);
            check(ConsoleLog.number(d).equals(source), "Skript numeric format " + d);
        }
        Set<String> tags = new java.util.HashSet<>();
        Map<String, Object> playerValues = new HashMap<>();
        playerValues.put("getGameMode", GameMode.SURVIVAL);
        playerValues.put("getHealth", 20.0);
        playerValues.put("getScoreboardTags", tags);
        Player player = proxy(Player.class, (p, m, a) -> {
            if (m.equals("setHealth")) playerValues.put("getHealth", a[0]);
            return playerValues.get(m);
        });
        TrueDamage damage = fight.trueDamage();
        tags.add("hwpot_dr22"); tags.add("hwpot_dr15");
        check(damage.reduce(player, 10) == 7.800000000000001, "22 percent tag wins");
        damage.quiet(player, 10);
        check(Math.abs((double) playerValues.get("getHealth") - 12.2) < 1e-8, "true damage uses HP, bypasses vanilla armor");
        tags.add("hwpot_inv");
        check(damage.reduce(player, 10) == 0, "invulnerability tag wins");
        damage.quiet(player, 100);
        check(Math.abs((double) playerValues.get("getHealth") - 12.2) < 1e-8, "invulnerability prevents true damage");
        UUID aliceId = UUID.randomUUID();
        Player alice = proxy(Player.class, (p, m, a) -> m.equals("getName") ? "Alice" : m.equals("getUniqueId") ? aliceId : null);
        Player alicia = proxy(Player.class, (p, m, a) -> m.equals("getName") ? "Alicia" : null);
        online.addAll(List.of(alice, alicia));
        check(plugin.resolvePlayer("Al") == null, "ambiguous player prefix rejected");
        check(plugin.resolvePlayer("ALICE") == alice, "exact case-insensitive player wins");
        check(plugin.resolvePlayer("Alici") == alicia, "unique prefix accepted");
        check(plugin.resolvePlayer(aliceId.toString()) == alice, "UUID accepted");
        online.clear();
        skriptBridgeChecks();
        playerOrderChecks(world);
        if (args.length == 1 && args[0].equals("queen")) {
            TestRegistries.install();
            queenChecks(world, rcon);
            jp.chiikawa.hwbossarena.queen.QueenGimmickChecks.run(plugin, () -> tick++);
            System.out.println("PASS: queen mechanics and shared fight flow");
            return;
        }
        skillChecks(world, console, rcon);
        secondSkillChecks(world, rcon);
        thirdSkillChecks(world, rcon);
        ghostShelterChecks(world, rcon);
        ghostTimerChecks(world);
        fieldChecks(world, rcon);
        queenChecks(world, rcon);
        jp.chiikawa.hwbossarena.queen.QueenGimmickChecks.run(plugin, () -> tick++);
        TuningChecks.run(plugin);
        System.out.println("PASS: countdown, exclusion, stale timer, persistence, player/RCON restriction, Skript numbers/state bridge, true damage, player parser, boss UUID/type, HWSTATE2 online order/filtering, wipe ordering, king skills/timing/cleanup, split/meteor/laser/revive/blast, ghostfire/share/fissure/drain/grab/shield/uplift/souls/lifefield, field persistence/mismatch/recovery/legacy/timeout/disable, ghost fragments/helping/shelter/recovery/cleanup, queen scaling/mirror/cast/signals/lifecycle/shared-flow");
    }

    @SuppressWarnings("unchecked")
    private static void applyConfig() throws Exception {
        ((java.util.concurrent.atomic.AtomicReference<Tuning>)field(plugin,"tuning")).set(Tuning.parse(plugin.getConfig().saveToString(),Files.readString(java.nio.file.Path.of("src/main/resources/config.yml"))));
    }
    @SuppressWarnings("unchecked")
    private static void skriptBridgeChecks() throws Exception {
        // Use the real Variables and Yggdrasil implementation without enabling a server.
        // Strings are native Yggdrasil values; the serializer only enables Skript storage.
        var strings = new ch.njol.skript.classes.ClassInfo<>(String.class, "string")
                .serializer(new ch.njol.skript.classes.Serializer<String>() {
                    @Override public ch.njol.yggdrasil.Fields serialize(String value) {
                        throw new AssertionError("Yggdrasil handles native strings");
                    }
                    @Override public boolean mustSyncDeserialization() { return false; }
                    @Override protected boolean canBeInstantiated() { return false; }
                });
        Field exact = ch.njol.skript.registrations.Classes.class.getDeclaredField("exactClassInfos");
        exact.setAccessible(true);
        ((Map<Class<?>, Object>) exact.get(null)).put(String.class, strings);
        Field saves = ch.njol.skript.variables.Variables.class.getDeclaredField("saveQueue");
        saves.setAccessible(true);
        var queue = (java.util.Queue<ch.njol.skript.variables.SerializedVariable>) saves.get(null);
        ArenaController arena = plugin.controller();
        skriptEnabled = true;
        for (ArenaState state : ArenaState.values()) {
            queue.clear();
            invoke(arena, "setState", new Class<?>[]{ArenaState.class}, state);
            String value = state.name().toLowerCase(java.util.Locale.ROOT);
            check(value.equals(ch.njol.skript.variables.Variables.getVariable("kc::state", null, false)),
                    "Skript global state " + value);
            var saved = queue.remove();
            check(saved.name.equals("kc::state") && saved.value != null
                    && value.equals(ch.njol.skript.registrations.Classes.deserialize(strings, saved.value.data)),
                    "non-temporary Skript state queued for storage " + value);
        }
        ch.njol.skript.variables.Variables.setVariable("kc::state", "stale", null, false);
        arena.load();
        check("fight".equals(ch.njol.skript.variables.Variables.getVariable("kc::state", null, false)),
                "load republishes restored fight to Skript");
        for (String initial : List.of("idle", "choosing", "countdown", "invalid")) {
            plugin.store().yaml().set("kc.state", initial);
            ch.njol.skript.variables.Variables.setVariable("kc::state", "stale", null, false);
            arena.load();
            check("idle".equals(ch.njol.skript.variables.Variables.getVariable("kc::state", null, false)),
                    "load republishes normalized state " + initial);
        }
        queue.clear();
        primaryThread = false;
        SkriptStateBridge.sync(plugin);
        Task deferred = tasks.get(nextId);
        check(queue.isEmpty(), "off-thread sync waits for main thread");
        primaryThread = true;
        invoke(arena, "setState", new Class<?>[]{ArenaState.class}, ArenaState.FIGHT);
        deferred.runnable.run(); deferred.cancel();
        check("fight".equals(ch.njol.skript.variables.Variables.getVariable("kc::state", null, false)),
                "deferred sync reads latest state");
        skriptEnabled = false;
        queue.clear();
        arena.reset();
        check(queue.isEmpty()
                && "fight".equals(ch.njol.skript.variables.Variables.getVariable("kc::state", null, false)),
                "missing or disabled Skript leaves variables untouched");
    }

    private static void playerOrderChecks(World world) throws Exception {
        tasks.values().forEach(Task::cancel);
        plugin.controller().reset();
        plugin.controller().selectBoss(plugin.boss("king"));
        FightTracker fight = plugin.fight();
        fight.start(UUID.randomUUID());
        Person qa = new Person("QA", world, 0, 0);
        Person qb = new Person("QB", world, 0, 0);
        Person ghost = new Person("Ghost", world, 0, 0);
        ghost.mode = GameMode.SPECTATOR; fight.setDead(ghost.id, true);
        Person spectator = new Person("UnrelatedSpectator", world, 0, 0);
        spectator.mode = GameMode.SPECTATOR;
        World other = proxy(World.class, (p, m, a) -> m.equals("getName") ? "other" : null);
        new Person("OtherWorld", other, 0, 0);
        // QA joined first, but server enumeration is QB;QA and world enumeration is QA;QB.
        worldPlayerOrder = List.of(qa.player, qb.player, ghost.player, spectator.player);
        java.util.Collections.swap(online, 0, 1);
        invoke(fight, "logPlayers", new Class<?>[0]);
        check(lines.get(lines.size() - 1).startsWith(
                "HWSTATE2|players=QB:100:100:1:-1;QA:100:100:1:-1;Ghost:100:100:0:-1|share="),
                "HWSTATE2 uses online order and excludes other worlds/untracked spectators");
        java.util.Collections.swap(online, 0, 1);
        invoke(fight, "logPlayers", new Class<?>[0]);
        check(lines.get(lines.size() - 1).startsWith("HWSTATE2|players=QA:100:100:1:-1;QB:"),
                "HWSTATE2 follows changes to online enumeration without sorting");
        fight.release();
        online.clear(); worldPlayerOrder = null;
    }

    private static Command command(String name) {
        return new Command(name) {
            @Override public boolean execute(CommandSender sender, String label, String[] args) { return false; }
        };
    }
    private static void cast(KingCommands king, CommandSender sender, String name, String... args) {
        check(king.onCommand(sender, command(name), name, args), name + " accepted");
    }
    private static void advance(long ticks) {
        long target = tick + ticks;
        while (true) {
            Task task = tasks.values().stream().filter(t -> !t.cancelled && t.due <= target)
                    .min(java.util.Comparator.comparingLong(t -> t.due)).orElse(null);
            if (task == null) break;
            tick = task.due;
            if (task.period == 0) task.cancelled = true; else task.due += task.period;
            task.runnable.run();
        }
        tick = target;
    }
    private static final class Person {
        final UUID id = UUID.randomUUID();
        final Set<String> tags = new java.util.HashSet<>();
        final List<String> messages = new ArrayList<>();
        final List<Double> hits = new ArrayList<>();
        final List<org.bukkit.potion.PotionEffect> effects = new ArrayList<>();
        final List<String> sounds = new ArrayList<>();
        final List<Object[]> titles = new ArrayList<>();
        final Player player;
        Location loc;
        double health = 100;
        boolean dead, offline;
        boolean grounded = true;
        int invulnerability = 10;
        float flySpeed;
        final List<Integer> damageInvulnerability = new ArrayList<>();
        GameMode mode = GameMode.SURVIVAL;
        org.bukkit.util.Vector velocity;
        Runnable afterDamage;
        Person(String name, World world, double x, double z) {
            loc = new Location(world, x, 65, z);
            var attribute = proxy(org.bukkit.attribute.AttributeInstance.class, (p, m, a) -> m.equals("getValue") ? 100d : null);
            player = proxy(Player.class, (p, m, a) -> switch (m) {
                case "getUniqueId" -> id;
                case "getName" -> name;
                case "getWorld" -> world;
                case "getLocation" -> loc.clone();
                case "getGameMode" -> mode;
                case "setGameMode" -> { mode = (GameMode) a[0]; yield null; }
                case "getHealth" -> health;
                case "setHealth" -> { health = (double) a[0]; yield null; }
                case "getAttribute" -> attribute;
                case "getScoreboardTags" -> tags;
                case "addScoreboardTag" -> tags.add((String) a[0]);
                case "removeScoreboardTag" -> tags.remove(a[0]);
                case "isOnline" -> !offline;
                case "isDead" -> dead;
                case "isOnGround" -> grounded;
                case "setNoDamageTicks" -> { invulnerability = (int) a[0]; yield null; }
                case "setFlySpeed" -> { flySpeed = (float) a[0]; yield null; }
                case "teleport" -> { loc = ((Location) a[0]).clone(); yield true; }
                case "setVelocity" -> { velocity = (org.bukkit.util.Vector) a[0]; yield null; }
                case "sendTitle" -> { titles.add(a); yield null; }
                case "sendMessage", "sendActionBar" -> { messages.add(a[0].toString()); yield null; }
                case "addPotionEffect" -> { effects.add((org.bukkit.potion.PotionEffect) a[0]); yield true; }
                case "playSound" -> { sounds.add((String) a[1]); yield null; }
                case "damage" -> {
                    double amount = (double) a[0]; hits.add(amount);
                    damageInvulnerability.add(invulnerability);
                    if (Double.isInfinite(amount)) { dead = true; mode = GameMode.SPECTATOR; }
                    else plugin.fight().onDamage(new org.bukkit.event.entity.EntityDamageEvent(player(),
                            org.bukkit.event.entity.EntityDamageEvent.DamageCause.CUSTOM, amount));
                    if (afterDamage != null) afterDamage.run();
                    yield null;
                }
                default -> null;
            });
            online.add(player);
        }
        Player player() { return player; }
    }
    private static void skillChecks(World world, CommandSender console, CommandSender rcon) throws Exception {
        TestRegistries.install();
        tasks.values().forEach(Task::cancel);
        plugin.controller().reset();
        check(plugin.controller().selectBoss(plugin.boss("king")), "select king");
        FightTracker fight = plugin.fight();
        check(fight.stateSuffix().equals("|share=-|ghost=-|mark=-|chain=-|souls=-1|revive=-1|revivec=-"), "source defaults");
        fight.setReviveCenter(new Location(world, 1.5, 65, -2.5));
        check(fight.stateSuffix().endsWith("|revive=0|revivec=2,-2"), "revive center fallback");
        fight.registerStateField("share", () -> "a,b");
        check(fight.stateSuffix().contains("|share=a,b|"), "per-field source");
        fight.registerStateField("share", () -> null);
        fight.setReviveCenter(null);
        UUID kingId = UUID.randomUUID();
        Location kingLoc = new Location(world, 0.5, 65, -85.5);
        Player[] target = {null};
        Mob clone = proxy(Mob.class, (p, m, a) -> switch (m) {
            case "getUniqueId" -> kingId;
            case "getType" -> EntityType.WITHER_SKELETON;
            case "getWorld" -> world;
            case "getLocation" -> kingLoc.clone();
            case "setTarget" -> { target[0] = (Player) a[0]; yield null; }
            default -> null;
        });
        entities.put(kingId, clone);
        check(plugin.bossEntity(plugin.boss("king"), kingId) == clone, "non-Mythic clone accepted by UUID/type");
        check(plugin.bossEntity(plugin.boss("queen"), kingId) == null, "wrong type rejected");
        fight.start(kingId);
        plugin.controller().reset();
        plugin.controller().countdown(plugin.boss("king"), "Tester");
        check(plugin.controller().state() == ArenaState.IDLE && fight.active(), "active fight still blocks bell after reset");
        KingCommands king = new KingCommands(plugin);
        set(HwBossArena.class, plugin, "king", king);
        Person a = new Person("A", world, 0.5, -85.5);
        Person b = new Person("B", world, 1.5, -85.5);
        Person d = new Person("C", world, 2.5, -85.5);
        fight.target(kingId);
        check(target[0] == a.player, "clone target selection");
        fight.onBossDamage(new org.bukkit.event.entity.EntityDamageByEntityEvent(a.player, clone,
                org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, 12));
        check(fight.damage().get(a.id) == 6, "controller/clone damage accounting");
        fight.damage().clear();
        UUID low = UUID.fromString("00000000-0000-0000-0000-000000000001"), high = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
        fight.damage().put(high, 2d); fight.damage().put(low, 1d);
        fight.release();
        List<String> pdmg = lines.stream().filter(s -> s.startsWith("HWPDMG|")).toList();
        check(pdmg.equals(List.of("HWPDMG|" + low + "|2", "HWPDMG|" + high + "|4")), "UUID string order including sign bit");
        fight.start(kingId);
        cast(king, a.player, "hwkingchain");
        check(fight.stateSuffix().contains("|chain=-|"), "skill player rejected");
        cast(king, rcon, "hwkingchain");
        check(!fight.stateSuffix().contains("|chain=-|"), "chain state provided");
        int afterChain = nextId;
        cast(king, rcon, "hwkingmark");
        check(nextId == afterChain, "mark blocked during chain");
        // One of the shuffled pairs moved; separate every participant before the next scan.
        a.loc.setX(0.5); b.loc.setX(20.5); d.loc.setX(40.5);
        advance(5);
        check(List.of(a, b, d).stream().filter(p -> p.health == 70).count() == 2, "chain true damage is 30 percent max HP");
        check(List.of(a, b, d).stream().filter(p -> p.velocity != null && p.velocity.getY() == 0.45).count() == 2, "chain yank");
        advance(15);
        check(List.of(a, b, d).stream().filter(p -> p.health == 70).count() == 2, "chain cooldown lasts four scans");
        advance(5);
        check(List.of(a, b, d).stream().filter(p -> p.health == 40).count() == 2, "chain cooldown expires at one second");
        king.cleanup(false);
        check(fight.stateSuffix().contains("|chain=-|"), "chain state cleared");
        int removed = commands.size(); advance(500);
        check(commands.size() == removed, "no old waits after cleanup");
        a.health = b.health = d.health = 100;
        a.loc.setX(0.5); b.loc.setX(1.5); d.loc.setX(2.5);
        int beforeHits = lines.size();
        cast(king, rcon, "hwkingchainhit", a.id.toString(), "10", "clone");
        check(b.hits.equals(List.of(9.5)), "chainhit starts immediately with HP conversion");
        check(lines.subList(beforeHits, lines.size()).stream().anyMatch(s -> s.contains("|chainhit|")), "source reaches HWDMG");
        advance(1); check(d.hits.isEmpty(), "chainhit waits two ticks");
        advance(1); check(Math.abs(d.hits.getFirst() - 9.025) < 1e-9, "chainhit second hop attenuation");
        cast(king, rcon, "hwkingchainhit", a.id.toString(), "10", "CLONE");
        check(b.hits.size() == 1, "per-mob cooldown ignores case");
        king.cleanup(false);
        cast(king, rcon, "hwkingmark");
        check(!fight.stateSuffix().contains("|mark=-|"), "mark state provided");
        advance(119); check(a.health + b.health + d.health == 300, "mark waits all 120 ticks");
        advance(1); check(a.health + b.health + d.health == 240, "mark spares owner and damages neighbors");
        king.cleanup(false);
        int begin = commands.size();
        long swaps = calls(clone, "teleport");
        cast(king, rcon, "hwkingswap", kingId.toString());
        advance(19);
        check(calls(clone, "teleport") - swaps == 10, "ten swaps at ticks zero through eighteen");
        king.cleanup(false);
        Entity cube = proxy(MagmaCube.class, (p, m, args) -> switch (m) {
            case "getUniqueId" -> low;
            case "getType" -> EntityType.MAGMA_CUBE;
            case "getWorld" -> world;
            case "getLocation" -> kingLoc.clone();
            case "getName" -> "浮遊砲台";
            default -> null;
        });
        entities.put(low, cube);
        fight.setLocked(true);
        cast(king, rcon, "hwkturretaim", low.toString());
        check(List.of(a, b, d).stream().noneMatch(p -> p.tags.contains("hw_tgt")), "lock blocks turret aim");
        fight.setLocked(false);
        cast(king, rcon, "hwkturretaim", low.toString());
        check(List.of(a, b, d).stream().filter(p -> p.tags.contains("hw_tgt")).count() == 1, "turret target tag");
        advance(3); check(List.of(a, b, d).stream().anyMatch(p -> p.tags.contains("hw_tgt")), "tag retained for four ticks");
        advance(1); check(List.of(a, b, d).stream().noneMatch(p -> p.tags.contains("hw_tgt")), "tag expires");
        begin = commands.size(); cast(king, console, "hwkingturrets", "0.5", "-85.5");
        check(commands.subList(begin, commands.size()).stream().filter(s -> s.startsWith("mm m spawn HW_KingTurret")).count() == 3, "turret path/ground placement");
        king.cleanup(false);
        midnightChecks(world, king, rcon, a, b, d);
        midnightReleaseChecks(world, king, rcon, kingId, a);
        a.loc.setX(0.5); b.loc.setX(1.5); d.loc.setX(2.5);
        cast(king, rcon, "hwkingchain");
        int endStart = commands.size();
        check(teams.containsKey("hwchain1"), "chain team created via API");
        advance(399);
        check(commands.size() == endStart && teams.containsKey("hwchain1"), "chain teams retained until tick 400");
        advance(1);
        check(commands.size() == endStart && !teams.containsKey("hwchain1"), "chain final wait then team removal");
        king.cleanup(false);
        // A damage event can synchronously end the fight before the next wait is scheduled.
        a.loc.setX(0.5); b.loc.setX(1.5); d.loc.setX(2.5);
        b.afterDamage = fight::release;
        int oldId = nextId;
        cast(king, rcon, "hwkingchainhit", a.id.toString(), "10", "another-clone");
        b.afterDamage = null;
        check(!fight.active() && nextId == oldId, "release inside damage prevents new stale wait");
        fight.start(kingId);
        cast(king, rcon, "hwkturretaim", low.toString());
        Task pending = tasks.get(nextId);
        plugin.onDisable();
        check(pending.cancelled && List.of(a, b, d).stream().noneMatch(p -> p.tags.contains("hw_tgt")), "disable cancels waits and tags");
        int cleanupEnd = commands.size(); pending.runnable.run();
        check(commands.size() == cleanupEnd && fight.active(), "stale callback blocked and disable preserves persistent active");
        online.clear();
        commands.clear(); fight.wipe();
        List<String> expected = new ArrayList<>();

        expected.addAll(List.of("mm m kill HW_PumpkinKing", "mm m kill HW_KingLantern", "mm m kill HW_KingDecoy", "mm m kill HW_SafeLight",
                "mm m kill HW_ArenaCenter", "mm m kill HW_KingTurret", "mm m kill HW_KingTurretBeam",
                "mm m kill HW_KingClone", "hwfield end", "mm m kill HW_KingMinionZombie", "mm m kill HW_KingMinionGhost"));
        check(commands.equals(expected) && teams.isEmpty(), "exact wipe plugin command order and API team cleanup");
    }

    private static final class KingBody {
        final UUID id = UUID.randomUUID();
        final org.bukkit.entity.WitherSkeleton mob;
        Location loc;
        double health = 200;
        boolean dead, invisible, ai = true, gravity = true, invulnerable;
        final List<org.bukkit.potion.PotionEffect> effects = new ArrayList<>();
        KingBody(World world, String name, double x, double z) {
            loc = new Location(world, x, 65, z);
            var max = proxy(org.bukkit.attribute.AttributeInstance.class, (p, m, a) -> m.equals("getValue") ? 200d : null);
            mob = proxy(org.bukkit.entity.WitherSkeleton.class, (p, m, a) -> switch (m) {
                case "getUniqueId" -> id;
                case "getType" -> EntityType.WITHER_SKELETON;
                case "getName" -> name;
                case "getWorld" -> world;
                case "getLocation" -> loc.clone();
                case "getHealth" -> health;
                case "setHealth" -> { health = (double) a[0]; yield null; }
                case "getAttribute" -> max;
                case "isDead" -> dead;
                case "isValid" -> !dead;
                case "hasAI" -> ai;
                case "setAI" -> { ai=(boolean)a[0]; yield null; }
                case "hasGravity" -> gravity;
                case "setGravity" -> { gravity = (boolean)a[0]; yield null; }
                case "isInvulnerable" -> invulnerable;
                case "setInvulnerable" -> { invulnerable = (boolean)a[0]; yield null; }
                case "hasPotionEffect" -> invisible;
                case "addPotionEffect" -> { var effect = (org.bukkit.potion.PotionEffect)a[0]; effects.add(effect); if(effect.getType().equals(org.bukkit.potion.PotionEffectType.INVISIBILITY)) invisible = true; yield true; }
                case "removePotionEffect" -> { if(a[0].equals(org.bukkit.potion.PotionEffectType.INVISIBILITY)) invisible = false; yield null; }
                case "teleport" -> { loc = ((Location) a[0]).clone(); yield true; }
                default -> null;
            });
            entities.put(id, mob);
        }
    }
    private static Object field(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(target);
    }
    private static Object invoke(Object target, String name, Class<?>[] signature, Object... args) throws Exception {
        var method = target.getClass().getDeclaredMethod(name, signature); method.setAccessible(true); return method.invoke(target, args);
    }
    private static void second(KingCommands king) throws Exception { invoke(king, "second", new Class<?>[0]); }
    private static void during(KingCommands king, Runnable action) throws Exception {
        invoke(field(king, "context"), "during", new Class<?>[]{java.util.function.Supplier.class},
                (java.util.function.Supplier<Void>) () -> { action.run(); return null; });
    }

    private static void secondSkillChecks(World world, CommandSender sender) throws Exception {
        tasks.values().forEach(Task::cancel); online.clear(); entities.clear();
        plugin.controller().reset(); plugin.controller().selectBoss(plugin.boss("king"));
        FightTracker fight = plugin.fight();
        KingCommands king = new KingCommands(plugin); set(HwBossArena.class, plugin, "king", king);
        KingBody boss = new KingBody(world, "大王", 0.5, -85.5);
        fight.start(boss.id);
        Person a = new Person("Hit", world, 0.5, -85.5);
        int begin = commands.size();
        cast(king, a.player, "hwkingsplit", "start", boss.id.toString());
        check(commands.size() == begin, "split rejects player");
        cast(king, sender, "hwkingsplit", "start", boss.id.toString());
        check(!boss.gravity && !boss.ai && boss.invulnerable && boss.invisible && boss.loc.getY() == 105
                && boss.effects.getLast().getDuration() == 340 && boss.effects.getLast().getAmplifier() == 0, "split flags, teleport and invisibility via API");
        List<String> splitCalls = apiCalls.stream().filter(c -> c.target == boss.mob).map(ApiCall::method).toList();
        check(splitCalls.lastIndexOf("setInvulnerable") < splitCalls.lastIndexOf("teleport")
                && splitCalls.lastIndexOf("teleport") < splitCalls.lastIndexOf("addPotionEffect"), "split flags before teleport and effect");
        for (String cause : List.of("SUFFOCATION", "CRAMMING", "FALL", "FIRE", "FIRE_TICK", "LAVA", "DROWNING", "CONTACT", "HOT_FLOOR", "VOID", "KILL", "WORLD_BORDER", "STARVATION", "FREEZE", "SUICIDE"))
            cast(king, sender, "hwkingsplitdmg", "100", cause);
        check(boss.health == 200, "all environmental split damage excluded");
        cast(king, sender, "hwkingsplitdmg", "10", "ENTITY_ATTACK");
        check(boss.health == 196 && fight.damage().isEmpty(), "split copies 0.4 in HP without double accounting");
        cast(king, sender, "hwkingsplitdmg", "10000");
        check(boss.health == 1, "split leaves one HP");
        cast(king, sender, "hwkingsplitdmg", "-10000");
        check(boss.health == 200, "split health setter clamps to max like Skript");
        KingBody clone1 = new KingBody(world, "§6分身1", 4, -120);
        KingBody clone2 = new KingBody(world, "§6分身2", 8, -120);
        begin = commands.size();
        cast(king, sender, "hwkingsplit", "end", boss.id.toString());
        check(boss.gravity && boss.ai && !boss.invulnerable && !boss.invisible && boss.loc.distance(new Location(world,8.5,65,-119.5)) < 1e-9
                && commands.subList(begin, commands.size()).equals(List.of("mm m kill HW_KingClone")), "split ends at last clone then removes clones");
        check(!fight.temporary().containsKey("-hwks::main") && !fight.temporary().containsKey("-hwks::loc"), "split state removed");
        entities.remove(clone1.id); entities.remove(clone2.id);
        boss.loc = new Location(world,0.5,65,-85.5); // Start the independent release scenario at its saved floor.
        cast(king, sender, "hwkingsplit", "start", boss.id.toString());
        begin = commands.size(); fight.release();
        check(boss.loc.distance(new Location(world,0.5,65,-85.5)) < 1e-9, "release restores hidden main to saved floor");
        fight.start(boss.id);

        begin = commands.size(); cast(king, sender, "hwkingmeteor");
        check(commands.size() == begin + 1, "first meteor dispatch immediate");
        advance(9); check(commands.size() == begin + 1, "meteor stagger waits ten ticks");
        advance(21); check(commands.subList(begin, commands.size()).stream().filter(s -> s.startsWith("hwkingmeteor1 ")).count() == 4, "four meteor commands at 0/10/20/30");
        king.cleanup(false);
        Person b = new Person("Wave", world, 10.5, -85.5);
        Person d = new Person("Jump", world, 20.5, -85.5); d.grounded = false;
        Person edge = new Person("Edge", world, 33.5, -85.5);
        Person high = new Person("High", world, 30.5, -85.5); high.loc.setY(66.5);
        a.tags.add("hwpot_dr22"); particles.clear();
        cast(king, sender, "hwkingmeteor1", "0.5", "-85.5");
        check(particles.size() == 3 && particles.getFirst()[2].equals(8)
                && particles.getFirst()[6].equals(1d) && particles.getFirst()[8].equals(false), "meteor literal particles retain count/speed/force");
        advance(29); check(a.health == 100 && b.health == 100, "meteor waits full thirty ticks before impact");
        advance(1); check(Math.abs(a.health - 88.3) < 1e-9, "meteor direct true damage honors potion tag");
        check(a.effects.getLast().getType().equals(org.bukkit.potion.PotionEffectType.JUMP_BOOST)
                && a.effects.getLast().getAmplifier() == 2 && a.effects.getLast().getDuration() == 120, "meteor jump boost III for six seconds");
        advance(63); check(b.health == 85 && d.health == 100 && edge.health == 100 && high.health == 100, "wave hits ground only, strict height boundary");
        advance(1); check(edge.health == 85 && Math.abs(a.health - 88.3) < 1e-9, "wave reaches radius thirty-three and never repeats direct hit");
        check(lines.stream().anyMatch(s -> s.startsWith("HWTRUE|Hit|メテオの直撃を受けた！|11.7|"))
                && lines.stream().anyMatch(s -> s.startsWith("HWTRUE|Wave|メテオの衝撃波に足をすくわれた！（跳んでかわせ）|15|")), "meteor exact wire reasons and reduced amount");
        king.cleanup(false); a.tags.clear();

        online.clear();
        a = new Person("BlastCenter", world, 0.5, -85.5);
        b = new Person("BlastHalf", world, 15.5, -85.5);
        d = new Person("BlastEdge", world, 30.5, -85.5);
        begin = commands.size(); int blastParticles = particles.size(); cast(king, sender, "hwkingblast", boss.id.toString());
        advance(119); check(a.hits.isEmpty() && b.hits.isEmpty(), "blast waits 120 ticks");
        advance(1); check(a.hits.equals(List.of(150d)) && b.hits.equals(List.of(75d)) && d.hits.isEmpty(), "blast linear falloff and strict radius thirty");
        check(a.damageInvulnerability.equals(List.of(0)) && b.damageInvulnerability.equals(List.of(0)), "blast resets invulnerability before normal damage");
        check(lines.stream().anyMatch(s -> s.startsWith("HWDMG|BlastHalf|-|-|blast|unknown|75|")), "blast source reaches damage log");
        List<Object[]> blastEffects = particles.subList(blastParticles,particles.size()).stream().filter(a0 -> ((Number)a0[2]).intValue() > 1).toList();
        check(blastEffects.size() == 2 && blastEffects.get(0)[0] == org.bukkit.Particle.EXPLOSION_EMITTER
                && blastEffects.get(1)[0] == org.bukkit.Particle.FLAME
                && particleMatches(blastEffects.get(0), new Location(world,0.5,66,-85.5),12,3,1,3,0)
                && particleMatches(blastEffects.get(1), new Location(world,0.5,66,-85.5),600,8,1,8,0.3), "blast particle API payload");
        a.hits.clear(); cast(king, sender, "hwkingblast", boss.id.toString());
        boss.dead = true; advance(120); check(a.hits.isEmpty(), "dead boss stops blast charge"); boss.dead = false;
        king.cleanup(false);
        laserChecks(world, king, sender, a);
        reviveChecks(world, king, sender, boss);

        // All exit paths must cancel the five skills' waits and transient state.
        fight.start(boss.id); online.clear();
        cast(king, sender, "hwkingmeteor1", "0.5", "-85.5");
        cast(king, sender, "hwkinglaser", "0.5", "-85.5");
        cast(king, sender, "hwkingblast", boss.id.toString());
        cast(king, sender, "hwkingsplit", "start", boss.id.toString());
        fight.temporary().put("-hwkl::cd::test", System.currentTimeMillis());
        fight.wipe();
        int stopped = commands.size(), drawn = particles.size(); advance(400);
        check(commands.size() == stopped && particles.size() == drawn, "wipe cancels meteor/laser/blast waits");
        check(fight.temporary().keySet().stream().noneMatch(k -> k.startsWith("-hwks::") || k.startsWith("-hwkl::") || k.startsWith("-hwkr::")), "wipe clears all new skill state");
        fight.start(boss.id); cast(king, sender, "hwkingmeteor1", "0.5", "-85.5");
        Task stale = tasks.get(nextId); plugin.onDisable(); stopped = commands.size(); drawn = particles.size();
        stale.runnable.run(); advance(200);
        check(stale.cancelled && stopped == commands.size() && drawn == particles.size() && fight.active(), "disable cancels new waits and preserves persistent active");
        fight.release(); online.clear(); entities.clear(); particles.clear();
    }

    private static void laserChecks(World world, KingCommands king, CommandSender sender, Person a) throws Exception {
        online.clear(); online.add(a.player); a.hits.clear(); a.loc = new Location(world, 0.5, 65, -100);
        Object laser = field(king, "laser");
        Class<?> lineClass = Class.forName("jp.chiikawa.hwbossarena.king.LaserSkill$Line");
        var constructor = lineClass.getDeclaredConstructor(Location.class, Location.class); constructor.setAccessible(true);
        Location left = new Location(world, -9.5, 65.9, -100), right = new Location(world, 10.5, 65.9, -100);
        Object line = constructor.newInstance(left, right);
        check((boolean) invoke(line, "hits", new Class<?>[]{Location.class, double.class}, new Location(world, 0.5, 66.8, -100), 0.9), "laser includes body within 0.9");
        check(!(boolean) invoke(line, "hits", new Class<?>[]{Location.class, double.class}, new Location(world, 0.5, 66.8001, -100), 0.9), "laser excludes body beyond 0.9");
        check(!(boolean) invoke(line, "hits", new Class<?>[]{Location.class, double.class}, new Location(world, 11.5, 65.9, -100), 0.9), "laser projection clamps at endpoints");
        Class<?>[] frameSignature = {List.class, List.class, Location.class, int.class, int.class};
        particles.clear();
        during(king, () -> {
            try { invoke(laser, "frame", frameSignature, List.of(left, right), List.of(line), left, 1, 1); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        advance(14); check(a.hits.isEmpty(), "laser first three frames only warn");
        advance(1); check(a.hits.equals(List.of(10d)), "laser first normal hit at tick fifteen");
        check(lines.stream().anyMatch(s -> s.startsWith("HWDMG|BlastCenter|-|-|laser|unknown|10|")), "laser source reaches damage log");
        advance(5); check(a.hits.size() == 1, "laser shared real-time one-second cooldown");
        String key = "-hwkl::cd::" + a.id;
        plugin.fight().temporary().put(key, System.currentTimeMillis() - 1001);
        set(FightTracker.class, plugin.fight(), "active", false);
        advance(5); check(a.hits.size() == 2, "laser cooldown expires; active not checked mid-cycle");
        advance(35); int drawn = particles.size(); advance(30);
        check(particles.size() == drawn, "laser checks inactive on next cycle");
        plugin.fight().start(plugin.fight().kingId()); king.cleanup(false);
        check(!plugin.fight().temporary().containsKey(key), "laser cooldown cleared at cleanup");
        particles.clear(); cast(king, sender, "hwkinglaser", "0.5", "-85.5");
        check(particles.size() > 150 && particles.subList(0, 150).stream().allMatch(p -> p[0] == org.bukkit.Particle.SOUL_FIRE_FLAME), "laser generates fifty three-particle columns");
        for (int i = 1; i < 150; i += 3) {
            Location point = (Location) particles.get(i)[1];
            double radius = Math.hypot(point.getX() - 0.5, point.getZ() + 85.5);
            check(radius >= 2 && radius <= 53 && point.getY() >= 65.6 && point.getY() <= 67.6, "laser point geometry");
        }
        check(particles.stream().anyMatch(p -> p[0] == org.bukkit.Particle.END_ROD)
                && particles.stream().noneMatch(p -> p[0] == org.bukkit.Particle.FLAME), "laser cast starts with white warning lines");
        king.cleanup(false);
    }

    private static void reviveChecks(World world, KingCommands king, CommandSender sender, KingBody boss) throws Exception {
        FightTracker fight = plugin.fight(); online.clear(); fight.start(boss.id);
        Person alive = new Person("Helper", world, 110.5, -85.5);
        Person first = new Person("GhostLow", world, 110.5, -85.5);
        Person highest = new Person("GhostHigh", world, 110.5, -85.5);
        first.mode = highest.mode = GameMode.SPECTATOR;
        first.health = highest.health = 20;
        fight.setDead(first.id, true); fight.setDead(highest.id, true);
        fight.damage().put(first.id, 10d); fight.damage().put(highest.id, 50d);
        second(king);
        Location circle = fight.reviveCenter().clone();
        check(lines.contains("HWREVIVE|" + ConsoleLog.number(circle.getX()) + "|65|" + ConsoleLog.number(circle.getZ())), "revive exact coordinate wire log");
        boss.loc = circle.clone().add(40, 0, 0);
        alive.loc = circle.clone().add(4, 30, 0); first.loc = highest.loc = circle.clone().add(0, 15, 0);
        int begin = commands.size(); long teleports = calls(boss.mob,"teleport"); advance(5);
        check(calls(boss.mob,"teleport") - teleports == 1, "revive first entry calls king once, ignoring height and accepting radius four");
        alive.loc = circle.clone().add(10, 0, 0); advance(20);
        check(fight.stateSuffix().contains("|revive=0|"), "ghosts alone hold progress");
        alive.loc = circle.clone().add(4, 30, 0); advance(5);
        check(fight.stateSuffix().contains("|revive=1|"), "living player resumes progress at double speed");
        alive.loc = first.loc = highest.loc = circle.clone().add(20, 0, 0); advance(5);
        alive.loc = circle.clone().add(4, 30, 0); advance(5);
        check(fight.stateSuffix().contains("|revive=0|"), "empty circle resets actual progress before next entry");
        first.loc = highest.loc = circle.clone().add(0, 15, 0);
        advance(119); check(fight.deadPlayers().contains(highest.id), "revive waits until accelerated stay threshold");
        advance(1); check(!fight.deadPlayers().contains(highest.id) && fight.deadPlayers().contains(first.id), "revive selects largest existing damage total");
        check(highest.mode == GameMode.SURVIVAL && highest.flySpeed == 0.1f && highest.health == 100
                && highest.loc.distance(circle.clone().add(0, 0.1, 0)) < 1e-9, "revive restores mode/fly speed/location/full health");
        var resistance = highest.effects.getLast();
        check(resistance.getType().equals(org.bukkit.potion.PotionEffectType.RESISTANCE) && resistance.getAmplifier() == 4 && resistance.getDuration() == 60, "revive resistance V for three seconds");
        check(fight.stateSuffix().contains("|revive=12|") && fight.reviveCenter() != null, "completed circle retains progress through final wait");
        check(calls(boss.mob,"teleport") - teleports == 1, "king not called again on re-entry");
        advance(5); check(fight.reviveCenter() == null && fight.stateSuffix().endsWith("|revive=-1|revivec=-"), "circle removed after final five ticks");
        second(king); check(fight.reviveCenter() == null, "next circle respects interval");

        // The used marker is separate from ghost self-revive and excludes the highest scorer.
        // 11-09 1人 max-per-player 回（既定 2）まで。1回目で 1、上限に達した人は対象外
        check(Integer.valueOf(1).equals(fight.temporary().get("-hwkr::used::" + highest.id)), "first revive counts one use");
        check(plugin.tuning().i("common.revive.max-per-player") == 2, "revive limit defaults to two per player");
        fight.temporary().put("-hwkr::used::" + highest.id, 2);
        fight.setDead(highest.id, true); highest.mode = GameMode.SPECTATOR;
        alive.loc = new Location(world, 110.5, 65, -85.5);
        fight.temporary().put("-hwkr::last", System.currentTimeMillis() - 300_000);
        second(king); circle = fight.reviveCenter().clone();
        boss.invisible = true; boss.loc = circle.clone().add(40, 0, 0);
        alive.loc = first.loc = highest.loc = circle.clone();
        begin = commands.size(); teleports = calls(boss.mob,"teleport"); advance(120);
        check(!fight.deadPlayers().contains(first.id) && fight.deadPlayers().contains(highest.id), "higher scorer at the revive limit cannot revive again");
        check(calls(boss.mob,"teleport") == teleports, "invisible king is never called");
        advance(5); fight.temporary().put("-hwkr::last", System.currentTimeMillis() - 300_000);
        second(king); check(fight.reviveCenter() == null, "no circle when all dead players already used one");
        boss.invisible = false; king.cleanup(false);

        // Boundary cases for population tiers, dead ratios and the sixty-second floor.
        for (int[] example : new int[][]{{5, 1, 180}, {6, 1, 180}, {10, 2, 135}, {11, 5, 60}, {20, 3, 120}, {21, 1, 90}, {21, 9, 60}, {5, 2, 120}}) {
            online.clear(); fight.start(boss.id);
            for (int i = 0; i < example[0]; i++) {
                Person p = new Person("Interval" + i, world, 110.5, -85.5);
                if (i < example[1]) { p.mode = GameMode.SPECTATOR; fight.setDead(p.id, true); }
            }
            fight.temporary().put("-hwkr::last", System.currentTimeMillis() - (example[2] - 1) * 1000L);
            second(king); check(fight.reviveCenter() == null, "revive interval before boundary " + java.util.Arrays.toString(example));
            fight.temporary().put("-hwkr::last", System.currentTimeMillis() - (example[2] + 1) * 1000L);
            second(king); check(fight.reviveCenter() != null, "revive interval after boundary " + java.util.Arrays.toString(example));
            advance(1199); check(fight.reviveCenter() != null, "unoccupied circle remains until sixty seconds");
            advance(1); check(fight.reviveCenter() == null, "unoccupied circle expires at sixty seconds");
            king.cleanup(false);
        }
        online.clear(); fight.start(boss.id);
        Person down = new Person("ReleaseGhost", world, 110.5, -85.5); down.mode = GameMode.SPECTATOR;
        fight.setDead(down.id, true); second(king);
        fight.temporary().put("-hwkst::revive", 7);
        fight.temporary().put("-hwkst::revivet", System.currentTimeMillis() - 1501);
        check(fight.stateSuffix().contains("|revive=0|"), "stale revive progress falls back to zero with center");
        fight.release(); int stopped = particles.size(); advance(100);
        check(particles.size() == stopped && fight.reviveCenter() == null && !fight.temporary().containsKey("-hwkr::last"), "release clears revive waits/progress/used/interval");
    }

    private static void midnightChecks(World world, KingCommands king, CommandSender sender, Person a, Person b, Person d) throws Exception {
        UUID lightId = UUID.randomUUID(), displayId = UUID.randomUUID();
        Location lamp = new Location(world, 0.5, 65, -85.5);
        Zombie zombie = proxy(Zombie.class, (p, m, args) -> switch (m) {
            case "getUniqueId" -> lightId;
            case "getLocation" -> lamp.clone();
            case "getName" -> "灯り";
            default -> null;
        });
        BlockDisplay display = proxy(BlockDisplay.class, (p, m, args) -> switch (m) {
            case "getUniqueId" -> displayId;
            case "getLocation" -> lamp.clone().add(0, 1.4, 0);
            case "getScoreboardTags" -> Set.of("hwsafe");
            default -> null;
        });
        entities.put(lightId, zombie); entities.put(displayId, display);
        a.loc.setX(0.5); b.loc.setX(20); d.loc.setX(20);
        cast(king, sender, "hwkingsafe");
        entities.put(displayId,display); // Safe clears old displays; inject this newly spawned lamp.
        advance(2);
        b.loc.setX(1); advance(5);
        d.loc.setX(1.5); advance(5);
        check(!display.isGlowing() && apiCalls.stream().anyMatch(c -> c.target == display && c.method.equals("setGlowing") && Boolean.FALSE.equals(c.args[0])), "full light turns off");
        cast(king, sender, "hwkingmidnight");
        check(!a.dead && !b.dead && d.dead, "only first two entrants protected");
        check(d.messages.stream().anyMatch(s -> s.contains("灯りが満員だった")), "full light reason");
        int messages = a.messages.size(); advance(5);
        check(a.messages.size() == messages, "midnight stops pending scan");
        king.cleanup(false); d.dead = false; d.mode = GameMode.SURVIVAL;
        cast(king, sender, "hwkingsafe"); advance(2);
        // Re-entering loses priority; C moves up while A is outside.
        a.loc.setX(20); advance(5); a.loc.setX(0.5); advance(5);
        cast(king, sender, "hwkingmidnight");
        check(a.dead && !b.dead && !d.dead, "leaving/reentering loses entrance order");
        king.cleanup(false); a.dead = false; a.mode = GameMode.SURVIVAL;
    }

    private static void midnightReleaseChecks(World world, KingCommands king, CommandSender sender, UUID kingId, Person player) throws Exception {
        FightTracker fight = plugin.fight();
        Object midnight = field(king, "midnight");
        Class<?> type = Class.forName("jp.chiikawa.hwbossarena.commands.FightCommands");
        var ctor = type.getDeclaredConstructor(HwBossArena.class); ctor.setAccessible(true);
        CommandExecutor end = (CommandExecutor) ctor.newInstance(plugin);
        for (String exit : List.of("release", "hwkingstate", "hwbossstate")) {
            fight.start(kingId);
            cast(king, sender, "hwkingsafe");
            UUID displayId = UUID.randomUUID(), otherId = UUID.randomUUID();
            BlockDisplay display = proxy(BlockDisplay.class, (p, m, args) -> switch (m) {
                case "getUniqueId" -> displayId;
                case "getLocation" -> player.loc.clone().add(0, 1.4, 0);
                case "getScoreboardTags" -> Set.of("hwsafe");
                case "remove" -> { entities.remove(displayId); yield null; }
                default -> null;
            });
            BlockDisplay other = proxy(BlockDisplay.class, (p, m, args) -> switch (m) {
                case "getUniqueId" -> otherId;
                case "getLocation" -> player.loc.clone();
                case "getScoreboardTags" -> Set.of("unrelated");
                case "remove" -> { entities.remove(otherId); yield null; }
                default -> null;
            });
            entities.put(displayId, display); entities.put(otherId, other);
            advance(2); // 灯りの先着順と表示色が保存された、5秒の判定より前。
            check((boolean) field(midnight, "on") && !((Map<?, ?>) field(midnight, "light")).isEmpty()
                    && !((Map<?, ?>) field(midnight, "displayState")).isEmpty(), "midnight state populated before " + exit);
            Task pending = tasks.get(nextId);
            int begin = commands.size();
            if (exit.equals("release")) fight.release();
            else check(end.onCommand(sender, command(exit), exit, exit.equals("hwkingstate")
                    ? new String[]{"end"} : new String[]{"king", "end"}), exit + " accepted");
            check(!fight.active() && commands.subList(begin, commands.size()).contains("mm m kill HW_SafeLight")
                    && !entities.containsKey(displayId), exit + " removes midnight mobs and displays");
            check(!entities.containsKey(displayId) && entities.containsKey(otherId), exit + " collects only hwsafe displays in arena via API");
            for (String name : List.of("light", "seqOf", "displayState"))
                check(((Map<?, ?>) field(midnight, name)).isEmpty(), exit + " clears " + name);
            check(!(boolean) field(midnight, "on") && (long) field(midnight, "seq") == 0 && pending.cancelled,
                    exit + " clears midnight state and cancels scan");
            int stopped = commands.size(), messages = player.messages.size();
            pending.runnable.run(); advance(100);
            check(commands.size() == stopped && player.messages.size() == messages, exit + " cannot resume before old five-second deadline");
            fight.release(); // 再度の終了も安全。
            entities.remove(otherId);
        }
        fight.start(kingId);
        cast(king, sender, "hwkingsafe");
        Task stale = tasks.get(nextId);
        fight.release(); fight.start(kingId); cast(king, sender, "hwkingsafe");
        int messages = player.messages.size(); stale.runnable.run();
        check(player.messages.size() == messages, "old midnight callback cannot scan new fight");
        king.cleanup(false);
    }

    private static void thirdSkillChecks(World world, CommandSender sender) throws Exception {
        tasks.values().forEach(Task::cancel); online.clear(); entities.clear();
        KingCommands king = new KingCommands(plugin); set(HwBossArena.class, plugin, "king", king);
        FightTracker fight = plugin.fight();
        KingBody boss = new KingBody(world, "大王", 0.5, -85.5); fight.start(boss.id);
        Person a = new Person("Carrier", world, 0.5, -85.5);
        int drawn = particles.size(); cast(king, a.player, "hwkingghostfire");
        check(particles.size() == drawn, "ghostfire rejects player sender");
        cast(king, sender, "hwkingghostfire");
        check(fight.stateSuffix().contains("|ghost=Carrier|"), "ghost state supplied before first pass");
        Person b = new Person("Neighbor", world, 1, -85.5);
        a.tags.add("hwpot_dr22"); b.tags.add("hwpot_dr22");
        advance(10);
        check(fight.stateSuffix().contains("|ghost=Neighbor|"), "ghostfire transfers at tick five");
        advance(10);
        check(a.effects.size() == 1, "ghostfire cannot bounce to previous holder before four frames");
        advance(5); check(a.effects.size() == 2, "ghostfire bounce allowed on fourth frame");
        advance(174); check(a.health + b.health == 200, "ghostfire waits full 200 ticks");
        advance(1);
        check(Math.abs(a.health + b.health - 161) < 1e-9 && a.hits.size() + b.hits.size() == 1,
                "ghostfire half-max true damage honors DR; nearby normal hit is ten HP");
        check(lines.stream().anyMatch(s -> s.contains("|鬼火が爆発した！|39|")), "ghostfire original HWTRUE reason");
        king.cleanup(false); check(fight.stateSuffix().contains("|ghost=-|"), "ghost state cleared");

        online.remove(b.player); a.health = 100; a.tags.clear(); a.hits.clear();
        cast(king, sender, "hwkingshare");
        check(fight.stateSuffix().contains("|share=Carrier|"), "share source supplied");
        advance(179); check(a.health == 100, "share waits nine seconds");
        a.tags.add("hwpot_dr15"); advance(1);
        check(Math.abs(a.health - 74.5) < 1e-9, "share solo thirty HP honors DR");
        king.cleanup(false); a.health = 100; a.tags.clear();
        cast(king, sender, "hwkingshare"); a.dead = true;
        advance(5); int messages = a.messages.size(); advance(200);
        check(a.health == 100 && a.messages.stream().anyMatch(s -> s.contains("炎の円が消えた")) && a.messages.size() == messages,
                "dead share carrier ends the invocation without explosion");
        a.dead = false; king.cleanup(false);

        a.loc = new Location(world, 0.5, 65, -75.5); a.hits.clear();
        cast(king, sender, "hwkingfissure", boss.id.toString());
        set(FightTracker.class, fight, "active", false); // source has no active guard in this wait
        advance(29); check(a.hits.isEmpty(), "fissure warning lasts thirty ticks");
        advance(1); check(a.hits.equals(List.of(18d)) && a.velocity.getY() == 1.1, "fissure continues without active and launches line victim");
        king.cleanup(false); fight.start(boss.id);
        a.hits.clear(); a.health = 100; a.loc = boss.loc.clone().add(20, 0, 0); boss.health = 100;
        cast(king, sender, "hwkingdrain", boss.id.toString());
        advance(14); check(a.health == 100, "drain first quiet damage not before frame four");
        advance(1); check(a.health == 98 && Math.abs(boss.health - 100.4) < 1e-9, "drain twenty-block boundary and 0.2 percent heal");
        check(lines.stream().anyMatch(s -> s.startsWith("HWTRUE|Carrier|drain|2|")), "quiet drain uses HWTRUE source without announcement");
        a.tags.add("hwpot_inv"); advance(20);
        check(a.health == 98 && Math.abs(boss.health - 100.8) < 1e-9, "drain heals for immune connected player too");
        boss.dead = true; double hp = boss.health; advance(200); check(boss.health == hp, "drain stops on boss death");
        king.cleanup(false); boss.dead = false;

        online.add(b.player); a.loc = boss.loc.clone().add(1, 0, 0); b.loc = boss.loc.clone().add(-1, 0, 0);
        a.tags.clear(); b.tags.clear(); a.health = b.health = 100; a.hits.clear(); b.hits.clear();
        a.tags.add("hwpot_hide");
        cast(king, sender, "hwkinggrab", boss.id.toString());
        advance(29); check(b.health == 100 && b.hits.isEmpty(), "grab holds for thirty ticks");
        advance(1);
        check(b.health == 75 && b.hits.equals(List.of(8d)) && a.hits.isEmpty() && Math.abs(b.velocity.lengthSquared() - 17.69) < 1e-8,
                "grab excludes hidden player; quarter-current true then eight normal; outward velocity four");
        king.cleanup(false); a.tags.clear(); a.loc = b.loc = boss.loc.clone(); a.health = b.health = 100;
        a.hits.clear(); b.hits.clear();
        int bells = a.sounds.size();
        cast(king, sender, "hwkingshield", "warn", boss.id.toString());
        advance(2); check(a.sounds.size() == bells + 3, "shield warning initial curse beacon bell");
        advance(1); check(a.sounds.size() == bells + 4, "shield warning second bell at three ticks");
        advance(3); check(a.sounds.size() == bells + 5, "shield warning third bell at six ticks");
        cast(king, sender, "hwkingshield", "start", boss.id.toString());
        var attack = new org.bukkit.event.entity.EntityDamageByEntityEvent(a.player, boss.mob,
                org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, 100);
        fight.onBossDamage(attack);
        check(attack.isCancelled() && fight.damage().get(a.id) == 50 && (double) fight.temporary().get("-hwk::shdtotal") == 50,
                "shield tallies hearts after original damage statistics and cancels actual damage");
        advance(60); check(fight.temporary().containsKey("-hwk::shield"), "shield requires explicit end rather than auto expiry");
        cast(king, sender, "hwkingshield", "end", boss.id.toString());
        check(a.hits.equals(List.of(15d)) && b.hits.equals(List.of(15d)) && a.health == 76.5 && b.health == 96.5,
                "shield reflects total 15 percent normal, 3.5 percent true, own 20 percent true");
        check(!fight.temporary().containsKey("-hwk::shdtotal"), "shield clears accumulation");
        king.cleanup(false);

        online.remove(b.player); a.health = 100; a.hits.clear(); a.loc = boss.loc.clone().add(7, 0, 0);
        cast(king, sender, "hwkinguplift", boss.id.toString());
        advance(7); check(!fight.temporary().containsKey("-hwk::nofall::" + a.id), "uplift pull lasts eight ticks");
        advance(1); check(a.velocity.getY() == 2 && fight.temporary().containsKey("-hwk::nofall::" + a.id), "uplift marks next fall");
        var fall = new org.bukkit.event.entity.EntityDamageEvent(a.player, org.bukkit.event.entity.EntityDamageEvent.DamageCause.FALL, 10);
        king.onSkillDamage(fall); check(fall.isCancelled(), "uplift cancels first fall");
        fall = new org.bukkit.event.entity.EntityDamageEvent(a.player, org.bukkit.event.entity.EntityDamageEvent.DamageCause.FALL, 10);
        king.onSkillDamage(fall); check(!fall.isCancelled(), "uplift cancels only one fall");
        advance(20); check(a.hits.isEmpty(), "uplift apex waits twenty-one ticks");
        advance(1); check(a.hits.equals(List.of(18d)) && a.velocity.getY() == 0.2, "uplift apex normal eighteen HP");
        king.cleanup(false);
        cast(king, sender, "hwkinguplift", boss.id.toString()); advance(8 + 21 + 99);
        check(fight.temporary().containsKey("-hwk::nofall::" + a.id), "uplift mark lasts through last hundred-tick wait");
        advance(1); check(!fight.temporary().containsKey("-hwk::nofall::" + a.id), "uplift flag expires at original final wait");
        king.cleanup(false);

        routeNewCommands = true; boss.health = 20; a.loc = boss.loc.clone(); a.hits.clear();
        cast(king, sender, "hwkingsouls", boss.id.toString());
        List<Soul> souls = spawnedSouls();
        check(souls.size() == 7 && souls.stream().filter(s -> s.tags.contains("hwsoulground")).count() == 4
                && fight.stateSuffix().contains("|souls=7|"), "souls spawn four ground and three flying; state comes from skill");
        Soul ground = souls.stream().filter(s -> s.tags.contains("hwsoulground")).findFirst().orElseThrow();
        Soul fly = souls.stream().filter(s -> s.tags.contains("hwsoulfly")).findFirst().orElseThrow();
        double beforeX = ground.loc.getX(), beforeZ = ground.loc.getZ(); advance(2);
        check(Math.abs(Math.hypot(ground.loc.getX() - beforeX, ground.loc.getZ() - beforeZ) - 0.3) < 1e-9, "ground soul step every two ticks");
        var env = new org.bukkit.event.entity.EntityDamageEvent(ground.mob, org.bukkit.event.entity.EntityDamageEvent.DamageCause.FIRE, 2);
        king.onSkillDamage(env); check(env.isCancelled(), "environment cannot damage soul");
        var melee = new org.bukkit.event.entity.EntityDamageByEntityEvent(a.player, fly.mob, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, 2);
        king.onSkillDamage(melee); check(melee.isCancelled(), "flying soul rejects melee");
        org.bukkit.entity.Arrow arrow = proxy(org.bukkit.entity.Arrow.class, (p, m, q) -> m.equals("getShooter") ? a.player : null);
        var ranged = new org.bukkit.event.entity.EntityDamageByEntityEvent(arrow, fly.mob, org.bukkit.event.entity.EntityDamageEvent.DamageCause.PROJECTILE, 2);
        king.onSkillDamage(ranged); check(!ranged.isCancelled(), "flying soul accepts player projectile shooter");
        ground.loc = boss.loc.clone(); advance(2);
        check(ground.dead && boss.health == 170 && lines.stream().anyMatch(s -> s.equals("HWHEAL|souls|150|false")), "soul heals fixed 150 on arrival");
        Person ghost = new Person("Ghost", world, 0.5, -85.5); fight.setDead(ghost.id, true); ghost.mode = GameMode.SPECTATOR;
        fly.loc = boss.loc.clone().add(10, 6, 0); ghost.loc = fly.loc.clone(); advance(2);
        check(fly.dead && ghost.messages.stream().anyMatch(s -> s.contains("魂を祓った")), "spectator with death record exorcises flying soul");
        Soul catchable = souls.stream().filter(s -> !s.dead && s.tags.contains("hwsoulground")).findFirst().orElseThrow();
        catchable.loc = boss.loc.clone().add(10, 0, 0); a.loc = catchable.loc.clone(); advance(2);
        check(catchable.dead && a.hits.equals(List.of(8d)), "ground soul contact deals eight normal and disappears");
        advance(272); check(souls.stream().allMatch(s -> s.dead), "all remaining souls removed after fourteen seconds");
        king.cleanup(false); online.remove(ghost.player); fight.setDead(ghost.id, false);

        a.loc = boss.loc.clone(); a.health = 100; boss.health = 100;
        int lineStart = lines.size(); cast(king, sender, "hwkinglifefield", boss.id.toString());
        List<String> circleLines = lines.subList(lineStart, lines.size()).stream().filter(s -> s.matches("HWFIELD\\|[-0-9.]+\\|[-0-9.]+")).toList();
        check(circleLines.size() == 3, "lifefield creates three safe circles");
        List<Person> extras = new ArrayList<>();
        for (int n = 0; n < 10; n++) extras.add(new Person("Outside" + n, world, 0.5, -85.5));
        ghost.mode = GameMode.SPECTATOR; online.add(ghost.player); fight.setDead(ghost.id, true);
        online.add(b.player); b.health = 100;
        String[] circle = circleLines.getFirst().split("\\|");
        b.loc = new Location(world, Double.parseDouble(circle[1]) + 3.99, 85, Double.parseDouble(circle[2]));
        advance(99); check(a.health == 100 && boss.health == 100, "lifefield waits five seconds");
        advance(1);
        check(a.health == 80 && b.health == 100 && Math.abs(boss.health - 105) < 1e-9, "lifefield horizontal safe circle; outside 20 percent true; large-group 1/3 heal and 2.5 percent cap");
        check(lines.subList(lineStart, lines.size()).stream().filter(s -> s.startsWith("HWHEAL|lifefield|1|")).count() == 5, "lifefield logs only five positive capped heals");
        king.cleanup(false); fight.setDead(ghost.id, false); online.clear(); routeNewCommands = false;
    }

    private static void halfSecond(KingCommands king) throws Exception { invoke(king, "halfSecond", new Class<?>[0]); }
    private static void ghostTimerChecks(World world) throws Exception {
        tasks.values().forEach(Task::cancel); online.clear(); entities.clear();
        KingCommands king = new KingCommands(plugin); set(HwBossArena.class, plugin, "king", king);
        FightTracker fight = plugin.fight();
        KingBody boss = new KingBody(world, "大王", 0.5, -85.5); fight.start(boss.id);
        Person ghost = new Person("TimedGhost", world, 0.5, -85.5);
        Person helper = new Person("TimedHelper", world, 0.5, -85.5);
        ghost.mode = GameMode.SPECTATOR; fight.setDead(ghost.id, true);
        fight.load(); king.startGhostTimer();
        fight.temporary().put("-hwkg::ready::" + ghost.id, true);
        fight.temporary().put("-hwkg::hold::" + ghost.id, 2d);
        advance(9); check(!helper.tags.contains("hwk_helping"), "ghost timer waits first ten ticks");
        advance(1); check(helper.tags.contains("hwk_helping") && ghost.mode == GameMode.SPECTATOR, "helping samples at tick ten");
        advance(9); check(ghost.mode == GameMode.SPECTATOR, "helping timer waits full ten ticks between samples");
        int start = lines.size(); advance(1);
        check(ghost.mode == GameMode.SURVIVAL && lines.subList(start, lines.size()).stream()
                .anyMatch(s -> s.startsWith("HWSTATE2|players=TimedGhost:100:100:0:0;")),
                "HWSTATE2 precedes fragments/helping on same tick as original source");
        king.shutdown(); helper.tags.add("hwk_helping"); advance(10);
        check(helper.tags.contains("hwk_helping"), "shutdown cancels ghost/helping timer itself");
        helper.tags.remove("hwk_helping"); fight.release();
        tasks.values().forEach(Task::cancel); online.clear(); entities.clear();
    }
    private static void ghostTick(KingCommands king) throws Exception {
        Object ghost = field(king, "ghosts");
        during(king, () -> { try { invoke(ghost, "tick", new Class<?>[0]); } catch (Exception e) { throw new RuntimeException(e); } });
    }
    private static void ghostShelterChecks(World world, CommandSender sender) throws Exception {
        tasks.values().forEach(Task::cancel); online.clear(); entities.clear(); floorBlocks.clear();
        KingCommands king = new KingCommands(plugin); set(HwBossArena.class, plugin, "king", king);
        FightTracker fight = plugin.fight();
        KingBody boss = new KingBody(world, "大王", 0.5, -85.5); fight.start(boss.id);
        Person g = new Person("ReadyGhost", world, 0.5, -85.5);
        g.mode = GameMode.SPECTATOR; fight.setDead(g.id, true);
        Person later = new Person("LaterGhost", world, 0.5, -85.5);
        later.mode = GameMode.SPECTATOR; fight.setDead(later.id, true);
        Person helper = new Person("Helper", world, 1.5, -85.5);
        Map<String, Object> state = fight.temporary();
        cast(king, sender, "hwkselfrevive", "off");
        state.put("-hwkg::frag::1", g.loc.clone()); halfSecond(king);
        check(!state.containsKey("-hwkg::frag::1") && !fight.selfRevive(), "off clears fragments at next half second");
        cast(king, helper.player, "hwkselfrevive", "on"); check(!fight.selfRevive(), "selfrevive rejects player");
        cast(king, sender, "hwkselfrevive", "on");
        check(new StateStore(new File("tests/.runtime")).yaml().getBoolean("hwkg.selfrevive"), "selfrevive switch persists");
        check(!king.onCommand(sender, command("hwkselfrevive"), "hwkselfrevive", new String[0]), "selfrevive requires text");
        g.loc.add(0, 12, 0); later.loc = g.loc.clone();
        int start = lines.size(), drawn = particles.size();
        for (int n = 1; n <= 4; n++) { ghostTick(king); check(state.keySet().stream().filter(k -> k.startsWith("-hwkg::frag::")).count() == n, "one fragment per pass " + n); }
        ghostTick(king); check(lines.size() == start + 4, "ghost count plus two fragments limit");
        check(lines.subList(start, lines.size()).stream().allMatch(l -> l.matches("HWGHOST\\|frag\\|[0-9]+\\|[-0-9.]+\\|65.6\\|[-0-9.]+")), "fragment exact console format");
        for (var e : state.entrySet()) if (e.getKey().startsWith("-hwkg::frag::"))
            check(((Location) e.getValue()).clone().subtract(0, 0.6, 0).distance(boss.loc) <= 57, "fragment uniform disk radius and floor");
        Object[] pe = particles.get(drawn);
        check(pe[0] == org.bukkit.Particle.END_ROD && pe[2].equals(3) && pe[3].equals(0.15) && pe[4].equals(0.25)
                && pe[5].equals(0.15) && pe[6].equals(0d) && pe[8].equals(true), "fragment particles force/distribution/speed/count");
        state.keySet().removeIf(k -> k.startsWith("-hwkg::frag::"));
        g.loc = boss.loc.clone(); later.loc = g.loc.clone();
        for (int n : new int[]{10, 2, 1, 11, 3}) state.put("-hwkg::frag::" + n, g.loc.clone().add(0, 0.6, 0));
        ghostTick(king);
        check(state.get("-hwkg::n::" + g.id).equals(5) && !state.containsKey("-hwkg::n::" + later.id), "first world player claims each nearby fragment once");
        check(state.containsKey("-hwkg::ready::" + g.id) && fight.deadPlayers().contains(g.id)
                && !state.containsKey("-hwkg::t0::" + g.id), "five fragments wait for helping without self revive");
        cast(king, sender, "hwkselfrevive", "anything");
        check(!fight.selfRevive() && state.containsKey("-hwkg::ready::" + g.id), "switch off preserves ready ghosts and helping");
        helper.tags.add("hwpot_hide"); // Helping uses arena(), not arenaSeen().
        halfSecond(king);
        check(helper.tags.contains("hwk_helping") && state.get("-hwkg::hold::" + g.id).equals(0.5), "helping begins despite hidden potion and selfrevive off");
        var attack = new org.bukkit.event.entity.EntityDamageByEntityEvent(helper.player, boss.mob,
                org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, 10);
        fight.onBossDamage(attack);
        check(attack.isCancelled() && fight.damage().get(helper.id) == 5 && helper.messages.getLast().contains("仲間の手を取っている間は殴れない"), "helping cancels after original damage tally");
        Player shooter = helper.player;
        org.bukkit.entity.Arrow arrow = proxy(org.bukkit.entity.Arrow.class, (p, m, a) -> m.equals("getShooter") ? shooter : null);
        attack = new org.bukkit.event.entity.EntityDamageByEntityEvent(arrow, boss.mob, org.bukkit.event.entity.EntityDamageEvent.DamageCause.PROJECTILE, 10);
        fight.onBossDamage(attack);
        check(attack.isCancelled() && helper.messages.getLast().contains("仲間の手を取っている間は殴れない"),
                "helping resolves arrow shooter like Skript ExprAttacker");
        KingBody other = new KingBody(world, "別のスケルトン", 0.5, -85.5);
        org.bukkit.entity.Arrow stray = proxy(org.bukkit.entity.Arrow.class, (p, m, a) -> m.equals("getShooter") ? other.mob : null);
        attack = new org.bukkit.event.entity.EntityDamageByEntityEvent(stray, boss.mob, org.bukkit.event.entity.EntityDamageEvent.DamageCause.PROJECTILE, 10);
        fight.onBossDamage(attack); check(!attack.isCancelled(), "non-player arrow shooter is not helping");
        attack = new org.bukkit.event.entity.EntityDamageByEntityEvent(helper.player, other.mob, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, 10);
        fight.onBossDamage(attack); check(attack.isCancelled(), "helping also blocks other wither skeletons");
        state.put("-hwk::shield", true);
        int messages = helper.messages.size();
        attack = new org.bukkit.event.entity.EntityDamageByEntityEvent(helper.player, boss.mob, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, 10);
        fight.onBossDamage(attack);
        check(attack.isCancelled() && state.get("-hwk::shdtotal").equals(5d) && helper.messages.size() == messages + 1,
                "shield cancellation still runs helping at the same Skript priority");
        state.keySet().removeIf(k -> k.equals("-hwk::shield") || k.equals("-hwk::shdtotal") || k.startsWith("-hwk::shd::"));
        helper.loc.add(0, 0, 2.01); halfSecond(king);
        check(!helper.tags.contains("hwk_helping") && !state.containsKey("-hwkg::hold::" + g.id), "leaving resets hold and removes helping tag");
        helper.loc = g.loc.clone().add(2, 0, 0);
        for (int n = 0; n < 5; n++) halfSecond(king);
        check(fight.deadPlayers().contains(g.id), "five half-second samples cannot revive");
        halfSecond(king);
        check(!fight.deadPlayers().contains(g.id) && g.mode == GameMode.SURVIVAL && g.flySpeed == 0.1f && g.health == 30
                && g.loc.equals(helper.loc) && state.containsKey("-hwkg::self::" + g.id), "sixth sample revives at first helper with thirty-percent health");
        check(g.effects.stream().anyMatch(e -> e.getType() == org.bukkit.potion.PotionEffectType.WEAKNESS && e.getDuration() == 200 && e.getAmplifier() == 1)
                && g.effects.stream().anyMatch(e -> e.getType() == org.bukkit.potion.PotionEffectType.RESISTANCE && e.getDuration() == 60 && e.getAmplifier() == 4)
                && lines.contains("HWGHOST|self|ReadyGhost"), "self revive logs and exact potion levels/times");
        halfSecond(king); check(!helper.tags.contains("hwk_helping"), "helping tag lasts until following sample after revive");
        state.put("-hwkg::n::" + later.id, 4); state.put("-hwkg::t0::" + later.id, System.currentTimeMillis() / 1000.0 - 30);
        halfSecond(king);
        check(!state.containsKey("-hwkg::n::" + later.id) && later.messages.stream().anyMatch(s -> s.contains("時間切れ — 魂の欠片が散った")), "thirty real seconds resets fragments");
        state.put("-hwkg::ready::" + helper.id, true); state.put("-hwkg::hold::" + helper.id, 2d); halfSecond(king);
        check(!state.containsKey("-hwkg::ready::" + helper.id), "ready marker removed when player is not ghost");
        // The fragment pass precedes the timeout pass: a fifth fragment at the deadline wins.
        cast(king, sender, "hwkselfrevive", "on");
        helper.loc = boss.loc.clone().add(10, 0, 0);
        state.put("-hwkg::n::" + later.id, 4);
        state.put("-hwkg::t0::" + later.id, System.currentTimeMillis() / 1000.0 - 30);
        state.put("-hwkg::frag::100", later.loc.clone());
        state.put("-hwkg::frag::101", later.loc.clone().add(0, 20, 0));
        state.put("-hwkg::frag::102", later.loc.clone().add(0, 20, 0));
        halfSecond(king);
        check(state.containsKey("-hwkg::ready::" + later.id) && state.get("-hwkg::n::" + later.id).equals(5)
                && !state.containsKey("-hwkg::t0::" + later.id), "fifth fragment precedes timeout in same sample");
        g.mode = GameMode.SPECTATOR; fight.setDead(g.id, true);
        online.remove(later.player); ghostTick(king);
        check(state.keySet().stream().noneMatch(k -> k.startsWith("-hwkg::frag::")), "self-revived ghost cannot collect again; no eligible ghosts clears fragments");
        online.add(later.player);
        // Seeing no active fight also cleans ready/hold/t0 even while selfrevive is off.
        cast(king, sender, "hwkselfrevive", "off");
        state.put("-hwkg::t0::" + g.id, System.currentTimeMillis() / 1000.0);
        helper.tags.add("hwk_helping");
        set(FightTracker.class, fight, "active", false); halfSecond(king);
        check(state.keySet().stream().noneMatch(k -> k.startsWith("-hwkg::ready::") || k.startsWith("-hwkg::hold::") || k.startsWith("-hwkg::t0::"))
                && !helper.tags.contains("hwk_helping"), "inactive helping pass clears rescue markers timers and tags");
        set(FightTracker.class, fight, "active", true);
        // All seven dashboard fields must be supplied by the owning classes, with original expiry.
        Map<?, ?> suppliers = (Map<?, ?>) field(fight, "stateFields");
        check(suppliers.keySet().containsAll(List.of("share", "ghost", "mark", "chain", "souls", "revive", "revivec")), "all seven state field suppliers wired");
        for (String f : List.of("share", "ghost", "souls")) {
            state.put("-hwkst::" + f, f.equals("souls") ? 3 : "FromSkill"); state.put("-hwkst::" + f + "t", System.currentTimeMillis());
            check(fight.stateSuffix().contains("|" + f + "=" + (f.equals("souls") ? "3" : "FromSkill")), "fresh source " + f);
            state.put("-hwkst::" + f + "t", System.currentTimeMillis() - 1501);
            check(fight.stateSuffix().contains("|" + f + "=" + (f.equals("souls") ? "-1" : "-")), "expired source " + f);
        }
        fight.release();
        check(state.keySet().stream().noneMatch(k -> k.startsWith("-hwkg::")) && !helper.tags.contains("hwk_helping"), "release clears all ghost state/tags");
        online.clear(); entities.clear(); fight.start(boss.id); entities.put(boss.id, boss.mob);
        helper = new Person("Burned", world, 0.5, -85.5); helper.tags.add("hwpot_dr22");
        g = new Person("Guard", world, 20.5, -85.5); g.mode = GameMode.SPECTATOR; fight.setDead(g.id, true);
        shelterChecks(world, sender, king, boss, helper, g);
        fight.setSelfRevive(false); online.clear(); entities.clear(); floorBlocks.clear();
    }
    private static void shelterChecks(World world, CommandSender sender, KingCommands king, KingBody boss, Person victim, Person ghost) throws Exception {
        FightTracker fight = plugin.fight();
        Object shelter = field(king, "shelter");
        int begin = lines.size();
        cast(king, victim.player, "hwkingshelter", boss.id.toString()); check(lines.size() == begin, "shelter rejects player");
        cast(king, sender, "hwkingshelter", "invalid"); check(lines.size() == begin, "invalid UUID creates no wall");
        int chargeParticles = particles.size();
        boss.loc.add(10, 0, 0); cast(king, sender, "hwkingshelter", boss.id.toString());
        List<String> logs = lines.subList(begin, lines.size());
        check(YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")).getInt("king.shelter.walls") == 1,
                "packaged shelter default is one wall");
        check(logs.size() == 2 && logs.get(0).startsWith("HWSHELTER|wall|1|") && logs.get(1).startsWith("HWSHELTER|start|"), "one wall precedes start with missing config");
        String[] wall = logs.getFirst().split("\\|"); double angle = Double.parseDouble(wall[3]);
        check(wall[4].equals("edge=60") && wall[5].equals("d=53"), "missing-edge fallback");
        check(victim.messages.stream().anyMatch(s -> s.contains("壁は 1 枚")), "one-wall guidance");
        check(particles.subList(chargeParticles, particles.size()).stream().filter(p -> p[0] == org.bukkit.Particle.END_ROD).count() == 12,
                "one wall draws twelve height markers");
        List<String> placed = plugin.store().yaml().getStringList("hwk.shwall");
        check(!placed.isEmpty() && new StateStore(new File("tests/.runtime")).yaml().getStringList("hwk.shwall").equals(placed), "wall coordinates persisted");
        check(placed.size() == new java.util.HashSet<>(placed).size() && victim.tags.contains("hwk_seal") && ghost.tags.contains("hwk_seal") && boss.loc.equals(new Location(world, 0.5, 65, -85.5)), "walls deduplicated, all world players sealed, king centered");
        Object[] title = victim.titles.getLast();
        check(title[0].equals("§c§l壁の陰に隠れろ！") && title[2].equals(10) && title[3].equals(60) && title[4].equals(20), "charge title matches source and default fade");
        var attack = new org.bukkit.event.entity.EntityDamageByEntityEvent(victim.player, boss.mob, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, 20);
        fight.onBossDamage(attack);
        check(attack.isCancelled() && fight.damage().get(victim.id) == 10, "shelter immunity after damage tally");
        victim.tags.add("hwk_helping"); int messages = victim.messages.size();
        attack = new org.bukkit.event.entity.EntityDamageByEntityEvent(victim.player, boss.mob, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, 2);
        fight.onBossDamage(attack);
        check(attack.isCancelled() && victim.messages.size() == messages + 1, "shelter cancellation still runs helping action bar");
        victim.tags.remove("hwk_helping");
        var fire = new org.bukkit.event.entity.EntityDamageEvent(boss.mob, org.bukkit.event.entity.EntityDamageEvent.DamageCause.FIRE, 2);
        king.onSkillDamage(fire); check(fire.isCancelled(), "shelter blocks environmental king damage");
        Person safe = new Person("InShadow", world, 0.5, -85.5);
        // Use full precision geometry from saved blocks to avoid a rounded angle boundary.
        double a = Math.toRadians(angle); safe.loc.add(90 * Math.cos(a), 0, 90 * Math.sin(a));
        advance(199); check(victim.health == 100, "shelter waits all two hundred charge ticks");
        advance(1); check(Math.abs(victim.health - 68.8) < 1e-9 && safe.health == 100 && ghost.health == 100, "first burn forty-percent true damage honors potion; shadow and ghost safe");
        check(lines.stream().anyMatch(s -> s.equals("HWTRUE|Burned|大王の炎に焼かれた！ 壁の陰に隠れろ|31.2|100|100")), "first burn exact HWTRUE reason and amount");
        advance(10); check(lines.stream().anyMatch(s -> s.startsWith("HWTRUE|Burned|shelter|31.2|")), "later burns quiet with shelter source");
        ghost.loc = victim.loc.clone().add(3.005, 0, 0); // actual source threshold is strictly <3.01.
        double hp = victim.health; advance(10);
        check(victim.health == hp && victim.messages.getLast().contains("亡霊に守られている"), "ghost protects nearest single survivor at original 3.01 threshold");
        Person nearest = new Person("Nearest", world, ghost.loc.getX(), ghost.loc.getZ()); nearest.tags.add("hwpot_inv");
        victim.tags.add("hwpot_inv"); int before = particles.size(); advance(10);
        check(particles.subList(before, particles.size()).stream().filter(p -> p[0] == org.bukkit.Particle.SOUL).count() == 1, "one ghost counts only for nearest survivor");
        advance(69); check(fight.temporary().containsKey("-hwk::shelter") && !lines.getLast().equals("HWSHELTER|end"), "shelter persists through last wait");
        advance(1); check(lines.getLast().equals("HWSHELTER|end") && !fight.temporary().containsKey("-hwk::shelter") && !victim.tags.contains("hwk_seal") && plugin.store().yaml().getStringList("hwk.shwall").isEmpty(), "end at three hundred ticks clears flag tags durable wall list");
        check(floorBlocks.values().stream().noneMatch(b -> b.type == org.bukkit.Material.CRYING_OBSIDIAN), "all temporary wall blocks removed");
        // A persisted wall is recovered even by a new skill instance (on-load path).
        floorBlocks.put(new Cell(4, 66, 5), new SavedBlock(org.bukkit.Material.CRYING_OBSIDIAN, "minecraft:crying_obsidian", ""));
        plugin.store().yaml().set("hwk.shwall", List.of("arena,4,66,5")); plugin.store().save(); victim.tags.add("hwk_seal");
        KingCommands loaded = new KingCommands(plugin); invoke(field(loaded, "shelter"), "clear", new Class<?>[0]);
        check(saved(new Cell(4, 66, 5)).type == org.bukkit.Material.AIR && !victim.tags.contains("hwk_seal"), "load clears persisted walls and seal");
        // Release cancels an unfinished charge; a later fight cannot resume its old waits.
        cast(king, sender, "hwkingshelter", boss.id.toString()); advance(50);
        fight.release(); int stopped = particles.size(); advance(400);
        check(particles.size() == stopped && !victim.tags.contains("hwk_seal") && !plugin.store().yaml().contains("hwk.shwall"),
                "release clears wall blocks tags and charge waits");
        fight.start(boss.id);
        // 旧仕様へ戻した場合は両方の壁を描き、それぞれの陰で保護する。
        plugin.getConfig().set("king.shelter.walls", 2); applyConfig();
        begin = lines.size(); chargeParticles = particles.size();
        cast(king, sender, "hwkingshelter", boss.id.toString());
        logs = lines.subList(begin, lines.size());
        check(logs.size() == 3 && logs.get(1).startsWith("HWSHELTER|wall|2|"), "configured two-wall layout");
        double first = Double.parseDouble(logs.get(0).split("\\|")[3]);
        double second = Double.parseDouble(logs.get(1).split("\\|")[3]);
        check(second - first >= 119.99 && second - first <= 240.01, "second wall separated by 120 to 240 degrees");
        check(victim.messages.getLast().contains("壁は 2 枚"), "two-wall guidance follows config");
        check(particles.subList(chargeParticles, particles.size()).stream().filter(p -> p[0] == org.bukkit.Particle.END_ROD).count() == 24,
                "two walls draw twenty-four height markers");
        Person firstShadow = new Person("FirstShadow", world, 0.5, -85.5);
        Person secondShadow = new Person("SecondShadow", world, 0.5, -85.5);
        firstShadow.loc.add(90 * Math.cos(Math.toRadians(first)), 0, 90 * Math.sin(Math.toRadians(first)));
        secondShadow.loc.add(90 * Math.cos(Math.toRadians(second)), 0, 90 * Math.sin(Math.toRadians(second)));
        advance(200);
        check(firstShadow.health == 100 && secondShadow.health == 100, "both configured wall shadows protect players");
        fight.release();
        check(floorBlocks.values().stream().noneMatch(b -> b.type == org.bukkit.Material.CRYING_OBSIDIAN), "release removes both configured walls");
        online.remove(firstShadow.player); online.remove(secondShadow.player);
        plugin.getConfig().set("king.shelter.walls", 1); applyConfig();
        fight.start(boss.id);
        // A solid at y+2 determines the first sampled edge; existing blocks are never recorded/removed.
        for (int x = -72; x <= 72; x++) for (int z = -158; z <= -13; z++) {
            double r = Math.hypot(x + 0.5 - 0.5, z + 0.5 + 85.5);
            if (r >= 46 && r <= 49) floorBlocks.put(new Cell(x, 67, z), new SavedBlock(org.bukkit.Material.STONE, "minecraft:stone", ""));
        }
        begin = lines.size(); cast(king, sender, "hwkingshelter", boss.id.toString());
        check(lines.get(begin).contains("edge=47|d=40"), "edge scan tests center floor plus two");
        boss.dead = true; advance(10);
        check(!fight.temporary().containsKey("-hwk::shelter") && !lines.getLast().equals("HWSHELTER|end"), "dead king aborts at next wait without end log");
        boss.dead = false; cast(king, sender, "hwkingshelter", boss.id.toString());
        fight.temporary().put("-hwkg::ready::" + ghost.id, true); victim.tags.add("hwk_helping");
        fight.wipe(); before = particles.size(); advance(400);
        check(particles.size() == before && !victim.tags.contains("hwk_seal") && !victim.tags.contains("hwk_helping")
                && fight.temporary().keySet().stream().noneMatch(k -> k.startsWith("-hwkg::")), "wipe cancels casts, clears ghost states and tags");
        fight.start(boss.id); cast(king, sender, "hwkingshelter", boss.id.toString());
        fight.temporary().put("-hwkg::hold::" + ghost.id, 2d); king.shutdown(); before = particles.size(); advance(400);
        check(particles.size() == before && !victim.tags.contains("hwk_seal") && !victim.tags.contains("hwk_helping")
                && !plugin.store().yaml().contains("hwk.shwall"), "disable clears walls waits tags and ghost state");
        check(floorBlocks.values().stream().anyMatch(b -> b.type == org.bukkit.Material.STONE), "preexisting solid ring survives every clear");
        jp.chiikawa.hwbossarena.king.ShelterTriggerChecks.run(plugin, world, boss.mob, king);
    }

    private record Cell(int x, int y, int z) {}
    private record SavedBlock(org.bukkit.Material type, String data, String tile) {}
    private static SavedBlock saved(Cell cell) {
        return floorBlocks.getOrDefault(cell, new SavedBlock(cell.y < 65 ? org.bukkit.Material.STONE : org.bukkit.Material.AIR,
                cell.y < 65 ? "minecraft:stone" : "minecraft:air", ""));
    }
    private static org.bukkit.block.Block block(Location at) {
        Cell cell = new Cell(at.getBlockX(), at.getBlockY(), at.getBlockZ());
        return proxy(org.bukkit.block.Block.class, (p, m, a) -> switch (m) {
            case "getType" -> saved(cell).type;
            case "getLocation" -> new Location(at.getWorld(), cell.x, cell.y, cell.z);
            case "getBlockData" -> proxy(org.bukkit.block.data.BlockData.class, (q, n, b) -> n.equals("getAsString") ? saved(cell).data : null);
            case "setType" -> { floorBlocks.put(cell, new SavedBlock((org.bukkit.Material) a[0], "minecraft:" + ((org.bukkit.Material) a[0]).name().toLowerCase(java.util.Locale.ROOT), "")); yield null; }
            case "setBlockData" -> { var data=(org.bukkit.block.data.BlockData)a[0]; floorBlocks.put(cell,new SavedBlock(data.getMaterial(),data.getAsString(),"")); yield null; }
            case "getState" -> blockState(cell,at.getWorld(),saved(cell));
            default -> null;
        });
    }
    private static org.bukkit.block.BlockState blockState(Cell cell, World world, SavedBlock snapshot) {
        return proxy(org.bukkit.block.BlockState.class,(p,m,a) -> switch(m) {
            case "copy" -> { Location target=(Location)a[0]; yield blockState(new Cell(target.getBlockX(),target.getBlockY(),target.getBlockZ()),world,snapshot); }
            case "update" -> { if (!((failBackupClone && cell.y == -60) || (failRestoreClone && cell.y == 64))) floorBlocks.put(cell,snapshot); yield true; }
            case "getType" -> snapshot.type;
            default -> null;
        });
    }
    private static final List<Soul> soulBodies = new ArrayList<>();
    private static List<Soul> spawnedSouls() { return soulBodies.stream().filter(s -> !s.dead).toList(); }
    private static final class Soul {
        final UUID id = UUID.randomUUID();
        final Set<String> tags = new java.util.HashSet<>();
        final org.bukkit.entity.LivingEntity mob;
        Location loc; boolean dead;
        Soul(World world, Location at, Class<?> kind) {
            loc = at.clone();
            Class<? extends org.bukkit.entity.LivingEntity> type = kind.asSubclass(org.bukkit.entity.LivingEntity.class);
            mob = proxy(type, (p, m, a) -> switch (m) {
                case "getUniqueId" -> id;
                case "getWorld" -> world;
                case "getLocation" -> loc.clone();
                case "getType" -> type == org.bukkit.entity.Silverfish.class ? EntityType.SILVERFISH : EntityType.VEX;
                case "getScoreboardTags" -> tags;
                case "addScoreboardTag" -> tags.add((String)a[0]);
                case "removeScoreboardTag" -> tags.remove(a[0]);
                case "getMaxHealth" -> 1d;
                case "getAttribute" -> proxy(org.bukkit.attribute.AttributeInstance.class, (q,n,b) -> n.equals("getValue") ? 1d : null);
                case "isDead" -> dead;
                case "isValid" -> !dead;
                case "teleport" -> { loc = ((Location) a[0]).clone(); yield true; }
                case "setHealth" -> { if(((Number)a[0]).doubleValue() <= 0) dead = true; yield null; }
                case "damage", "remove" -> { dead = true; yield null; }
                default -> null;
            });
            entities.put(id, mob); soulBodies.add(this);
        }
    }
    private static void simulateCommand(String command, World world, CommandSender sender) {
        String[] p = command.split(" ");
        if (p[0].equals("hwfield")) {
            cast(plugin.king(), sender, "hwfield", java.util.Arrays.copyOfRange(p, 1, p.length));
        } else if (command.startsWith("data merge entity ") && command.contains("hwsoul")) {
            for (Soul s : soulBodies) if (s.id.toString().equals(p[3])) {
                s.tags.add("hwsoul"); s.tags.add(command.contains("hwsoulfly") ? "hwsoulfly" : "hwsoulground");
            }
        } else if (p[0].equals("clone")) {
            int x1 = Integer.parseInt(p[1]), y1 = Integer.parseInt(p[2]), z1 = Integer.parseInt(p[3]);
            int x2 = Integer.parseInt(p[4]), y2 = Integer.parseInt(p[5]), z2 = Integer.parseInt(p[6]);
            int x3 = Integer.parseInt(p[7]), y3 = Integer.parseInt(p[8]), z3 = Integer.parseInt(p[9]);
            if ((failBackupClone && y3 == -60) || (failRestoreClone && y3 == 64)) return;
            for (int x = x1; x <= x2; x++) for (int y = y1; y <= y2; y++) for (int z = z1; z <= z2; z++)
                floorBlocks.put(new Cell(x3 + x - x1, y3 + y - y1, z3 + z - z1), saved(new Cell(x, y, z)));
        } else if (p[0].equals("fill")) {
            int x1 = Integer.parseInt(p[1]), z = Integer.parseInt(p[3]), x2 = Integer.parseInt(p[4]);
            for (int x = x1; x <= x2; x++) floorBlocks.put(new Cell(x, 64, z), new SavedBlock(org.bukkit.Material.RED_WOOL, "minecraft:red_wool", ""));
        } else if (command.equals("kill @e[tag=hwsoul]")) for (Soul s : soulBodies) s.dead = true;
    }
    private static org.bukkit.structure.StructureManager structureManager() {
        return proxy(org.bukkit.structure.StructureManager.class, (p, m, a) -> switch (m) {
            case "createStructure" -> new FakeStructure().api;
            case "saveStructure" -> {
                FakeStructure s = structures.get(a[1]);
                try (var out = new java.io.DataOutputStream((java.io.OutputStream) a[0])) {
                    out.writeInt(s.blocks.size());
                    for (var e : s.blocks.entrySet()) {
                        out.writeInt(e.getKey().x); out.writeInt(e.getKey().y); out.writeInt(e.getKey().z);
                        out.writeUTF(e.getValue().type.name()); out.writeUTF(e.getValue().data); out.writeUTF(e.getValue().tile);
                    }
                }
                yield null;
            }
            case "loadStructure" -> {
                FakeStructure s = new FakeStructure();
                try (var in = new java.io.DataInputStream((java.io.InputStream) a[0])) {
                    int n = in.readInt();
                    for (int i = 0; i < n; i++) s.blocks.put(new Cell(in.readInt(), in.readInt(), in.readInt()),
                            new SavedBlock(org.bukkit.Material.valueOf(in.readUTF()), in.readUTF(), in.readUTF()));
                }
                yield s.api;
            }
            default -> null;
        });
    }
    private static final class FakeStructure {
        final Map<Cell, SavedBlock> blocks = new LinkedHashMap<>();
        final org.bukkit.structure.Structure api;
        FakeStructure() {
            api = proxy(org.bukkit.structure.Structure.class, (p, m, a) -> switch (m) {
                case "getSize" -> new org.bukkit.util.BlockVector(191, 1, 191);
                case "fill" -> {
                    Location at = (Location) a[0]; org.bukkit.util.BlockVector size = (org.bukkit.util.BlockVector) a[1];
                    for (int x = 0; x < size.getBlockX(); x++) for (int y = 0; y < size.getBlockY(); y++) for (int z = 0; z < size.getBlockZ(); z++)
                        if (saved(new Cell(at.getBlockX() + x, at.getBlockY() + y, at.getBlockZ() + z)).type != org.bukkit.Material.STRUCTURE_VOID)
                            blocks.put(new Cell(x, y, z), saved(new Cell(at.getBlockX() + x, at.getBlockY() + y, at.getBlockZ() + z)));
                    yield null;
                }
                case "place" -> {
                    Location at = (Location) a[0];
                    for (var e : blocks.entrySet()) floorBlocks.put(new Cell(at.getBlockX() + e.getKey().x, at.getBlockY() + e.getKey().y, at.getBlockZ() + e.getKey().z), e.getValue());
                    yield null;
                }
                default -> null;
            });
            structures.put(api, this);
        }
    }

    private static void fieldChecks(World world, CommandSender sender) throws Exception {
        tasks.values().forEach(Task::cancel); online.clear(); entities.clear(); floorBlocks.clear();
        routeNewCommands = true;
        var descriptor = YamlConfiguration.loadConfiguration(new File("src/main/resources/plugin.yml"));
        for (String name : List.of("hwkingghostfire", "hwkingshare", "hwkingfissure", "hwkingdrain", "hwkinggrab",
                "hwkingshield", "hwkinguplift", "hwkingsouls", "hwkinglifefield", "hwfield"))
            check(descriptor.isConfigurationSection("commands." + name), "original command registered: " + name);
        check(descriptor.getString("commands.hwfield.permission").equals("op"), "hwfield retains op permission");
        File folder = plugin.getDataFolder(); Files.createDirectories(folder.toPath());
        File server = folder.getParentFile().getParentFile();
        var csv = server.toPath().resolve("plugins/Skript/variables.csv"); Files.createDirectories(csv.getParent()); Files.deleteIfExists(csv);
        var config = csv.resolveSibling("config.sk"); Files.deleteIfExists(config);
        plugin.store().yaml().set("hwf", null); plugin.store().save();
        KingCommands king = new KingCommands(plugin); set(HwBossArena.class, plugin, "king", king);
        Object floor = field(king, "floor"); invoke(floor, "load", new Class<?>[0]);
        int begin = lines.size(); advance(59); check(lines.size() == begin, "field prep waits three seconds");
        advance(1); check(lines.getLast().equals("HWFIELD|prep|127"), "field prep rows exact radius 63");
        // A nontrivial full-layer backup includes blocks outside the eligible circle and tile data.
        SavedBlock chest = new SavedBlock(org.bukkit.Material.CHEST, "minecraft:chest[facing=east]", "test-inventory");
        Cell chestAt = new Cell(80, 64, -48); floorBlocks.put(chestAt, chest);
        Cell voidAt = new Cell(-95, 64, 9); SavedBlock structureVoid = new SavedBlock(org.bukkit.Material.STRUCTURE_VOID, "minecraft:structure_void", "");
        floorBlocks.put(voidAt, structureVoid);
        cast(king, sender, "hwfield", "start", "0.5,-85.5");
        advance(9); check(!plugin.store().yaml().getBoolean("hwf.active"), "field waits ten ticks for loaded chunks");
        advance(1); check(!plugin.store().yaml().getBoolean("hwf.active"), "field verifies backup on following tick");
        advance(1);
        check(new StateStore(new File("tests/.runtime")).yaml().getBoolean("hwf.active") && Files.isRegularFile(folder.toPath().resolve("field-floor.nbt")), "field active and NBT backup durable before first fill");
        check(saved(new Cell(0, 64, -86)).type == org.bukkit.Material.STONE && saved(new Cell(6, 64, -86)).type == org.bukkit.Material.RED_WOOL,
                "floor excludes block centers inside safe circle");
        advance(32); check(!(boolean) field(floor, "busy"), "field fills outward in thirty-two waits");
        cast(king, sender, "hwfield", "end"); advance(44);
        check(!plugin.store().yaml().getBoolean("hwf.active") && saved(chestAt).equals(chest) && chunkTickets.isEmpty(), "field end restores full rectangle including tile data then unloads");
        check(lines.getLast().equals("HWFIELD|restored"), "field restored exact console row");

        cast(king, sender, "hwfield", "start"); advance(43);
        failRestoreClone = true; int restoredRows = (int) lines.stream().filter(s -> s.equals("HWFIELD|restored")).count();
        var logger = plugin.getLogger(); var level = logger.getLevel(); logger.setLevel(java.util.logging.Level.OFF);
        cast(king, sender, "hwfield", "end"); advance(44);
        logger.setLevel(level);
        check(plugin.store().yaml().getBoolean("hwf.active") && (boolean) field(floor, "recovering")
                && lines.stream().filter(s -> s.equals("HWFIELD|restored")).count() == restoredRows, "failed restore retains backup and active marker without success row");
        failRestoreClone = false; cast(king, sender, "hwfield", "restore"); advance(10);
        check(!plugin.store().yaml().getBoolean("hwf.active") && chunkTickets.isEmpty(), "manual restore retries failed recovery");

        cast(king, sender, "hwfield", "start"); advance(43);
        byte[] goodBackup = Files.readAllBytes(folder.toPath().resolve("field-floor.nbt"));
        Files.writeString(folder.toPath().resolve("field-floor.nbt"), "corrupt");
        logger.setLevel(java.util.logging.Level.OFF);
        cast(king, sender, "hwfield", "restore"); advance(10);
        logger.setLevel(level);
        check(plugin.store().yaml().getBoolean("hwf.active") && (boolean) field(floor, "recovering"), "checksum failure never clears active marker");
        Files.write(folder.toPath().resolve("field-floor.nbt"), goodBackup);
        cast(king, sender, "hwfield", "restore"); advance(10);
        check(!plugin.store().yaml().getBoolean("hwf.active"), "original backup can recover after checksum failure");

        SavedBlock special = new SavedBlock(org.bukkit.Material.GOLD_BLOCK, "minecraft:gold_block", "");
        Cell edge = new Cell(0, 64, -149); floorBlocks.put(edge, special);
        failBackupClone = true; begin = lines.size(); cast(king, sender, "hwfield", "start"); advance(11);
        check(!plugin.store().yaml().getBoolean("hwf.active") && lines.subList(begin, lines.size()).contains("HWFIELD|abort|backup-mismatch|1")
                && !(boolean) field(floor, "busy") && chunkTickets.isEmpty(), "backup mismatch aborts and permits retry without floor writes");
        failBackupClone = false;
        cast(king, sender, "hwfield", "start"); advance(1); king.cleanup(true); advance(100);
        check(!plugin.store().yaml().getBoolean("hwf.active") && chunkTickets.isEmpty(), "wipe during backup preparation cancels old field task");

        cast(king, sender, "hwfield", "start"); advance(43);
        plugin.store().yaml().set("hwf.since", System.currentTimeMillis() - 21_000);
        invoke(floor, "timeout", new Class<?>[0]); advance(44);
        check(!plugin.store().yaml().getBoolean("hwf.active") && lines.contains("HWFIELD|restore-timeout"), "twenty-second field timeout dispatches end");

        cast(king, sender, "hwfield", "start"); advance(43);
        check(saved(new Cell(0, 64, -86)).type == org.bukkit.Material.RED_WOOL, "field active before simulated crash");
        tasks.values().forEach(Task::cancel);
        // Destroy the underground copy. Startup must use the plugin file, including tile payload.
        for (int x = -95; x <= 95; x++) for (int z = -181; z <= 9; z++) floorBlocks.put(new Cell(x, -60, z), new SavedBlock(org.bukkit.Material.AIR, "minecraft:air", ""));
        king = new KingCommands(plugin); set(HwBossArena.class, plugin, "king", king); floor = field(king, "floor");
        invoke(floor, "load", new Class<?>[0]); advance(69); check(plugin.store().yaml().getBoolean("hwf.active"), "restore-on-load waits three seconds plus ten ticks");
        advance(1);
        check(!plugin.store().yaml().getBoolean("hwf.active") && saved(edge).equals(special) && saved(chestAt).equals(chest) && saved(voidAt).equals(structureVoid)
                && lines.contains("HWFIELD|restore-on-load"), "restart restores file rather than damaged underground copy");

        cast(king, sender, "hwfield", "start"); advance(43);
        king.shutdown(); check(!plugin.store().yaml().getBoolean("hwf.active") && chunkTickets.isEmpty(), "disable restores synchronously and releases chunk tickets");
        int afterShutdown = commands.size(); advance(200); check(commands.size() == afterShutdown, "disable cancels all independent floor timers");

        // Legacy migration reads actual CSV format and configured path, without modifying it.
        var legacyFile = csv.resolveSibling("legacy-fields.csv");
        String legacy = "# === Skript variables ===\n\"hwf::active\", \"boolean\", \"01\"\nhwf::since, date, 00112233\n";
        Files.writeString(legacyFile, legacy);
        Files.writeString(config, "databases:\n\tdisabled:\n\t\ttype: disabled\n\t\tfile: ignored.csv\n\tdefault:\n\t\ttype: CSV\n\t\tpattern: .*\n\t\tfile: ./plugins/Skript/legacy-fields.csv\n");
        byte[] sourceBytes = Files.readAllBytes(legacyFile);
        simulateCommand("clone -95 64 -181 -1 64 9 -95 -60 -181", world, sender);
        simulateCommand("clone 0 64 -181 95 64 9 0 -60 -181", world, sender);
        floorBlocks.put(new Cell(0, 64, -86), new SavedBlock(org.bukkit.Material.RED_WOOL, "minecraft:red_wool", ""));
        king = new KingCommands(plugin); set(HwBossArena.class, plugin, "king", king); floor = field(king, "floor");
        invoke(floor, "load", new Class<?>[0]); advance(70);
        check(saved(new Cell(0, 64, -86)).type == org.bukkit.Material.STONE && plugin.store().yaml().getString("hwf.legacy-restored") != null
                && java.util.Arrays.equals(sourceBytes, Files.readAllBytes(legacyFile)), "legacy marker restores y=-60 snapshot and records consumed identity only in plugin data");
        tasks.values().forEach(Task::cancel); begin = lines.size();
        king = new KingCommands(plugin); set(HwBossArena.class, plugin, "king", king); floor = field(king, "floor");
        invoke(floor, "load", new Class<?>[0]); advance(70);
        check(!lines.subList(begin, lines.size()).contains("HWFIELD|restore-on-load"), "stale legacy CSV is not replayed on next startup");
        Files.writeString(legacyFile, legacy + "hwf::active, null, \n");
        Class<?> backup = Class.forName("jp.chiikawa.hwbossarena.king.FieldBackup");
        var pending = backup.getDeclaredMethod("legacyPending", java.nio.file.Path.class); pending.setAccessible(true);
        check(pending.invoke(null, legacyFile) == null, "last CSV deletion record takes precedence over old true");
        king.shutdown(); routeNewCommands = false;
    }

    private static final class QueenBody {
        final UUID id = UUID.randomUUID();
        final Mob mob;
        Location loc;
        double health = 1000, maxHealth = 1000;
        boolean dead, valid = true;
        Player target;
        QueenBody(World world) {
            loc = new Location(world, 0.5, 65, -85.5);
            var attribute = proxy(org.bukkit.attribute.AttributeInstance.class, (p, m, a) -> m.equals("getValue") ? maxHealth : null);
            mob = proxy(org.bukkit.entity.Evoker.class, (p, m, a) -> switch (m) {
                case "getUniqueId" -> id;
                case "getType" -> EntityType.EVOKER;
                case "getWorld" -> world;
                case "getLocation" -> loc.clone();
                case "getHealth" -> health;
                case "getAttribute" -> attribute;
                case "isDead" -> dead;
                case "isValid" -> valid;
                case "getTarget" -> target;
                case "setTarget" -> { target = (Player) a[0]; yield null; }
                case "setRotation" -> { loc.setYaw((float) a[0]); loc.setPitch((float) a[1]); yield null; }
                default -> null;
            });
            entities.put(id, mob);
        }
    }

    private static org.bukkit.event.entity.EntityDamageByEntityEvent queenHit(QueenMechanics queen, Entity from, Mob to, double amount) {
        var event = new org.bukkit.event.entity.EntityDamageByEntityEvent(from, to,
                org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, amount);
        queen.onDamageScale(event);
        plugin.fight().onBossDamage(event);
        queen.onMirrorDamage(event);
        if (!event.isCancelled()) {
            queen.onCastDamage(event);
            plugin.fight().onQueenBossDamage(event);
        }
        return event;
    }

    private static void queenCommand(QueenMechanics queen, CommandSender sender, String command, String... args) {
        check(queen.onCommand(sender, command(command), command, args), command + " accepted");
    }

    private static void queenChecks(World world, CommandSender sender) throws Exception {
        tasks.values().forEach(Task::cancel); online.clear(); entities.clear(); routeNewCommands = false;
        set(HwBossArena.class, plugin, "king", null);
        var arena = plugin.controller(); var fight = plugin.fight();
        fight.release(); arena.reset();
        var defaults = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        check(defaults.getString("bosses.queen.mob").equals("HW_NightQueen")
                && defaults.getString("bosses.queen.entity").equals("EVOKER"), "queen defaults match draft");
        var parsed=Tuning.parse(defaults.saveToString(),Files.readString(java.nio.file.Path.of("src/main/resources/config.yml")));
        check(parsed.bosses().get("queen").mob().equals("HW_NightQueen") && parsed.bosses().get("queen").entity()==EntityType.EVOKER,"validated snapshot uses queen definition");
        var descriptor = YamlConfiguration.loadConfiguration(new File("src/main/resources/plugin.yml"));
        for (String name : List.of("hwqueenmirror", "hwqueencast"))
            check(descriptor.isConfigurationSection("commands." + name), "queen command registered: " + name);
        // Both directions: actual asks/countdowns and start commands share the same exclusion.
        Class<?> fc = Class.forName("jp.chiikawa.hwbossarena.commands.FightCommands");
        var fctor = fc.getDeclaredConstructor(HwBossArena.class); fctor.setAccessible(true);
        var generic = (CommandExecutor) fctor.newInstance(plugin);
        for (String first : List.of("king", "queen")) {
            String other = first.equals("king") ? "queen" : "king";
            arena.countdown(plugin.boss(first), "Tester");
            arena.ask(plugin.boss(other), "Other"); arena.countdown(plugin.boss(other), "Other");
            generic.onCommand(sender, command("hwbossstate"), "", new String[]{other, "start", UUID.randomUUID().toString()});
            check(arena.boss().id().equals(first) && arena.state() == ArenaState.COUNTDOWN && !fight.active(), "opposite boss denied while waiting: " + first);
            advance(40);
            generic.onCommand(sender, command("hwbossstate"), "", new String[]{first, "start", UUID.randomUUID().toString()});
            arena.ask(plugin.boss(other), "Other"); arena.countdown(plugin.boss(other), "Other");
            generic.onCommand(sender, command("hwbossstate"), "", new String[]{other, "start", UUID.randomUUID().toString()});
            check(arena.boss().id().equals(first) && fight.active(), "opposite boss denied while fighting: " + first);
            // Even resetting the countdown cannot allow an active fight to be replaced.
            arena.reset(); arena.ask(plugin.boss(other), "Other");
            check(arena.boss().id().equals(first), "active fight exclusion survives countdown reset");
            fight.release(); arena.reset();
        }
        arena.selectBoss(plugin.boss("queen"));
        QueenBody boss = new QueenBody(world);
        Person player = new Person("QueenAttacker", world, 0.5, -75.5);
        fight.start(boss.id);
        List<String> signals = new ArrayList<>();
        String[] type = {null};
        boolean[] reenter = {false};
        java.util.function.BiConsumer<Mob, String> send = (mob, name) -> {
            check(mob == boss.mob, "signal delivered only to casting queen"); signals.add(name);
            if (reenter[0] && name.equals("HWQ_CLEANUP")) fight.release();
        };
        var ctor = QueenMechanics.class.getDeclaredConstructor(HwBossArena.class, java.util.function.Function.class, java.util.function.BiConsumer.class);
        ctor.setAccessible(true);
        QueenMechanics queen = (QueenMechanics) ctor.newInstance(plugin, (java.util.function.Function<Player, String>) p -> type[0], send);
        set(HwBossArena.class, plugin, "queen", queen);
        check(queenHit(queen, player.player, boss.mob, 10).getDamage() == 7.5, "ordinary player attack is physical x0.75");
        for (String magic : List.of("STAFF", "WAND", "GREATSTAFF", "TOME", "CATALYST", "OFF_CATALYST")) {
            type[0] = magic;
            check(queenHit(queen, player.player, boss.mob, 10).getDamage() == 10, "main hand magic x1.0: " + magic);
        }
        type[0] = "SWORD";
        var arrow = proxy(org.bukkit.entity.Arrow.class, (p, m, a) -> m.equals("getShooter") ? player.player : null);
        check(queenHit(queen, arrow, boss.mob, 10).getDamage() == 7.5, "projectile uses shooter's hand");
        type[0] = "TOME";
        check(queenHit(queen, arrow, boss.mob, 10).getDamage() == 10, "magic projectile uses shooter");
        var stray = proxy(org.bukkit.entity.Arrow.class, (p, m, a) -> null);
        check(queenHit(queen, stray, boss.mob, 10).getDamage() == 10, "non-player projectile unscaled");
        QueenMechanics absent = new QueenMechanics(plugin);
        check(queenHit(absent, player.player, boss.mob, 10).getDamage() == 7.5, "MMOItems absent safely falls back to physical");
        KingBody king = new KingBody(world, "大王", 2, -128);
        check(queenHit(queen, player.player, king.mob, 10).getDamage() == 10, "king not scaled by queen mechanics");
        QueenBody otherQueen = new QueenBody(world);
        check(queenHit(queen, player.player, otherQueen.mob, 10).getDamage() == 10, "untracked evoker not scaled");

        type[0] = null;
        queenCommand(queen, player.player, "hwqueenmirror", "on", boss.id.toString());
        check(field(queen, "mirror") == null, "queen commands reject player sender");
        queenCommand(queen, sender, "hwqueenmirror", "on", boss.id.toString());
        for (double angle : new double[]{-45, 45, -44.999, 44.999, 0, -45.001, 45.001, 60, 180}) {
            double rad = Math.toRadians(angle);
            player.loc = boss.loc.clone().add(-Math.sin(rad) * 10, 50, Math.cos(rad) * 10);
            player.health = 100;
            double tally = fight.damage().getOrDefault(player.id, 0d);
            var hit = queenHit(queen, player.player, boss.mob, 10);
            boolean front = Math.abs(angle) <= 45; // 11-09 ±60 → ±45
            check(hit.isCancelled() == front, "mirror inclusive horizontal boundary: " + angle);
            check(player.health == (front ? 96.25 : 100), "mirror reflects half of corrected damage: " + angle);
            if (front) check(fight.damage().getOrDefault(player.id, 0d) == tally, "mirror cancellation excluded from HWPDMG");
        }
        check(lines.stream().anyMatch(s -> s.startsWith("HWTRUE|QueenAttacker|mirror|3.75|")), "mirror TrueDamage reason");
        type[0] = "STAFF"; player.health = 100; player.loc = boss.loc.clone().add(0, 0, 10);
        queenHit(queen, arrow, boss.mob, 10);
        check(player.health == 95, "magic projectile mirror reflects corrected half");
        player.tags.add("hwpot_inv"); player.health = 100;
        check(queenHit(queen, player.player, boss.mob, 10).isCancelled() && player.health == 100, "mirror keeps TrueDamage potion immunity");
        player.tags.clear();
        // 11-09 鏡の耐久 300：反射した与ダメージで削れ、割れると反射しない。張り直しは off → on で満タン
        type[0] = null; player.loc = boss.loc.clone().add(0, 0, 10);
        for (int i = 0; i < 40; i++) { player.health = 100; queenHit(queen, player.player, boss.mob, 10); }
        check(lines.stream().anyMatch(s -> s.startsWith("HWCAST|MirrorBreak@")), "mirror breaks after 300 reflected damage");
        player.health = 100;
        check(!queenHit(queen, player.player, boss.mob, 10).isCancelled() && player.health == 100, "broken mirror does not reflect");
        queenCommand(queen, sender, "hwqueenmirror", "off"); queenCommand(queen, sender, "hwqueenmirror", "on", boss.id.toString());
        player.health = 100; check(queenHit(queen, player.player, boss.mob, 10).isCancelled(), "re-armed mirror reflects again");
        // AI may overwrite yaw during its tick: the next published yaw still advances by only 4.5 degrees (11-09: 90 degrees per second).
        boss.target = player.player; player.loc = boss.loc.clone().add(-10, 0, 0);
        boss.loc.setYaw(90);
        var end = new com.destroystokyo.paper.event.server.ServerTickEndEvent(1, 0, 0);
        queen.onTickEnd(end); check(boss.loc.getYaw() == 4.5f, "AI yaw overwrite cannot accelerate mirror rotation");
        boss.loc.setYaw(-90); queen.onTickEnd(end);
        check(boss.loc.getYaw() == 9, "mirror advances from owned yaw each tick");
        queenCommand(queen, sender, "hwqueenmirror", "on", boss.id.toString());
        queen.onTickEnd(end); check(boss.loc.getYaw() == 13.5f, "duplicate on cannot reset owned yaw");
        boss.target = null; queen.onTickEnd(end);
        check(boss.loc.getYaw() == 18, "mirror falls back to nearest living player");
        player.dead = true; queen.onTickEnd(end); check(boss.loc.getYaw() == 18, "dead target ignored"); player.dead = false;
        for (int i = 0; i < 20; i++) queen.onTickEnd(end);
        check(boss.loc.getYaw() == 90, "20 ticks reach the target yaw (90 deg) without overshoot");
        queenCommand(queen, sender, "hwqueenmirror", "off"); queen.onTickEnd(end);
        check(field(queen, "mirror") == null && boss.loc.getYaw() == 90, "off stops rotation");
        boss.loc.setYaw(179); player.loc = boss.loc.clone().add(0.174524, 0, -9.998477);
        queenCommand(queen, sender, "hwqueenmirror", "on", boss.id.toString()); queen.onTickEnd(end);
        check(boss.loc.getYaw() < -178 && boss.loc.getYaw() > -180.001, "rotation takes shortest path across +/-180");
        queenCommand(queen, sender, "hwqueenmirror", "off");

        signals.clear(); type[0] = "STAFF";
        queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString());
        Task staleTimeout = tasks.get(nextId);
        queenHit(queen, player.player, boss.mob, 13); // 13 of threshold 20
        advance(60); queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString());
        queenHit(queen, player.player, boss.mob, 6); // 19 < 20
        check(signals.isEmpty(), "cast below 2 percent does not interrupt");
        // A final damage modifier, after x1.0, proves accumulation uses effective damage rather than base.
        var finalHit = new org.bukkit.event.entity.EntityDamageByEntityEvent(player.player, boss.mob,
                org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                new HashMap<>(Map.of(org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BASE, 10d,
                       org.bukkit.event.entity.EntityDamageEvent.DamageModifier.ARMOR, -9d)),
                new HashMap<>(Map.of(org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BASE, (com.google.common.base.Function<Double, Double>) d -> 0d,
                        org.bukkit.event.entity.EntityDamageEvent.DamageModifier.ARMOR, (com.google.common.base.Function<Double, Double>) d -> -9d)));
        queen.onCastDamage(finalHit); // effective 1: exactly 20
        check(signals.isEmpty(), "broken signal deferred until damage applied");
        staleTimeout.runnable.run(); check(signals.isEmpty(), "stale timeout cannot win after threshold");
        advance(0); check(signals.equals(List.of("HWQ_BROKEN")), "exactly 2 percent sends broken once");
        advance(120); check(signals.size() == 1, "broken suppresses eclipse");
        signals.clear(); queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString());
        queenHit(queen, player.player, boss.mob, 19); // 19 < 20
        advance(119); check(signals.isEmpty(), "six-second cast not early");
        advance(1); check(signals.equals(List.of("HWQ_ECLIPSE")), "below threshold sends eclipse at 120 ticks");
        signals.clear(); queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString());
        Task deadline = tasks.get(nextId); tick += 120;
        queenHit(queen, player.player, boss.mob, 100);
        deadline.runnable.run(); advance(0);
        check(signals.equals(List.of("HWQ_ECLIPSE")), "exact deadline prioritizes eclipse independent of callback order");
        signals.clear(); queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString());
        queenHit(queen, player.player, boss.mob, 1000); advance(120);
        check(signals.isEmpty(), "lethal hit sends no cast signal");
        queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString()); boss.dead = true; advance(120);
        check(signals.isEmpty(), "dead queen sends no eclipse"); boss.dead = false;
        queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString()); boss.valid = false; advance(120);
        check(signals.isEmpty(), "removed queen sends no eclipse"); boss.valid = true;
        queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString());
        queenCommand(queen, sender, "hwqueenmirror", "on", boss.id.toString());
        queen.onRemove(new com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent(boss.mob, world)); advance(120);
        check(signals.isEmpty() && field(queen, "mirror") == null, "raw removal immediately cancels mirror and cast");
        queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString());
        Task oldCast = tasks.get(nextId);
        queen.cleanup(false);
        queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString());
        oldCast.runnable.run();
        check(signals.isEmpty(), "old cast callback cannot resolve a new cast");
        queenCommand(queen, sender, "hwqueenmirror", "on", boss.id.toString());
        var cancelled = new org.bukkit.event.entity.EntityDamageByEntityEvent(player.player, boss.mob,
                org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, 100);
        queen.onMirrorDamage(cancelled); check(cancelled.isCancelled(), "mirror cancels damage during cast");
        // EventBus ignoreCancelled means neither tally nor cast monitor receives this hit.
        advance(120); check(signals.equals(List.of("HWQ_ECLIPSE")), "mirror reflected damage cannot interrupt cast");
        queenCommand(queen, sender, "hwqueenmirror", "off");

        // Generic logs, targeting, spectator lifecycle and boss-defined text for queen.
        signals.clear(); fight.damage().clear(); player.health = 100;
        queenHit(queen, player.player, boss.mob, 10);
        generic.onCommand(sender, command("hwbosstarget"), "", new String[]{"queen", boss.id.toString()});
        check(boss.target == player.player, "generic queen target uses EVOKER UUID");
        int begin = lines.size();
        invoke(fight, "logPlayers", new Class<?>[0]);
        check(lines.subList(begin, lines.size()).stream().anyMatch(s -> s.startsWith("HWSTATE2|players=QueenAttacker:")), "queen HWSTATE2");
        CommandSender opConsole = proxy(ConsoleCommandSender.class, (p, m, a) -> m.equals("hasPermission") ? true : null);
        generic.onCommand(opConsole, command("hwbosslog"), "", new String[]{"queen", "cast", "EclipseCast@test"});
        check(lines.contains("HWCAST|EclipseCast@test"), "generic queen cast log");
        fight.setDead(player.id, true); player.mode = GameMode.SURVIVAL;
        fight.onRespawn(new org.bukkit.event.player.PlayerRespawnEvent(player.player, boss.loc, false)); advance(1);
        check(player.mode == GameMode.SPECTATOR, "queen death enters spectator");
        generic.onCommand(sender, command("hwbossslain"), "", new String[]{"queen"});
        check(player.titles.stream().anyMatch(t -> ((String) t[1]).contains(plugin.boss("queen").name())), "queen slain text uses boss name");
        queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString());
        queenCommand(queen, sender, "hwqueenmirror", "on", boss.id.toString());
        reenter[0] = true;
        generic.onCommand(sender, command("hwbossstate"), "", new String[]{"queen", "end"});
        reenter[0] = false;
        check(signals.equals(List.of("HWQ_CLEANUP")), "release sends cleanup once across MM synchronous end reentry");
        check(player.mode == GameMode.SURVIVAL && player.messages.stream().anyMatch(m -> m.contains("女王との戦いが終わった")), "queen release spectator text uses short name");
        check(lines.contains("HWPDMG|" + player.id + "|10"), "queen HWPDMG uses corrected HP units");
        check(field(queen, "mirror") == null && field(queen, "cast") == null, "release clears mirror and cast");
        advance(120); check(signals.size() == 1, "release cancels old callbacks");
        signals.clear(); fight.start(boss.id);
        queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString());
        queenCommand(queen, sender, "hwqueenmirror", "on", boss.id.toString());
        fight.setDead(player.id, true); player.mode = GameMode.SPECTATOR; reenter[0] = true;
        fight.wipe(); reenter[0] = false;
        check(fight.deadPlayers().contains(player.id) && player.mode == GameMode.SPECTATOR, "cleanup end reentry preserves pending wipe hub transfer");
        advance(60);
        check(!fight.deadPlayers().contains(player.id) && player.mode == GameMode.SURVIVAL
                && player.messages.stream().anyMatch(m -> m.contains("hub へ戻ります")), "wipe still transfers spectators after 60 ticks");
        advance(60);
        check(signals.equals(List.of("HWQ_CLEANUP")) && field(queen, "mirror") == null && field(queen, "cast") == null, "wipe cleans queen tasks and signals cleanup");
        check(player.messages.stream().anyMatch(m -> m.contains("宵闇の女王は闇へ還っていった")), "queen wipe text uses boss name");
        signals.clear(); fight.start(boss.id);
        queenCommand(queen, sender, "hwqueencast", "start", boss.id.toString());
        queenCommand(queen, sender, "hwqueenmirror", "on", boss.id.toString());
        plugin.onDisable(); advance(120);
        check(signals.isEmpty() && field(queen, "mirror") == null && field(queen, "cast") == null
                && fight.active() && plugin.store().yaml().getBoolean("hwk.active"), "onDisable cancels queen tasks and preserves saved fight state");
        set(HwBossArena.class, plugin, "queen", null);
        fight.release(); arena.reset(); online.clear(); entities.clear();
    }

    private static List<Entity> select(String selector) {
        LinkedHashMap<UUID,Entity> candidates = new LinkedHashMap<>(entities);
        for(Player player : online) candidates.put(player.getUniqueId(),player);
        if(!selector.startsWith("@")) return candidates.values().stream().filter(e -> selector.equals(e.getUniqueId().toString()) || selector.equals(e.getName())).toList();
        List<Entity> result = new ArrayList<>();
        for(Entity entity : candidates.values()) {
            if((selector.startsWith("@a") || selector.startsWith("@p")) && !(entity instanceof Player)) continue;
            var tag=java.util.regex.Pattern.compile("(?:\\[|,)tag=([^,\\]]+)").matcher(selector);
            if(tag.find() && !entity.getScoreboardTags().contains(tag.group(1))) continue;
            var type=java.util.regex.Pattern.compile("(?:\\[|,)type=(?:minecraft:)?([^,\\]]+)").matcher(selector);
            if(type.find() && !(type.group(1).equals("block_display") && entity instanceof BlockDisplay)
                    && (entity.getType()==null || !entity.getType().name().equalsIgnoreCase(type.group(1)))) continue;
            result.add(entity);
        }
        return result;
    }

    private static org.bukkit.scoreboard.Scoreboard scoreboard() {
        return proxy(org.bukkit.scoreboard.Scoreboard.class, (p,m,a) -> switch(m) {
            case "getTeam" -> teams.get(a[0]);
            case "getTeams" -> new java.util.HashSet<>(teams.values());
            case "registerNewTeam" -> {
                String name = (String)a[0];
                var team = proxy(org.bukkit.scoreboard.Team.class, (q,n,b) -> {
                    if(n.equals("getName")) return name;
                    if(n.equals("unregister")) teams.remove(name);
                    return null;
                });
                teams.put(name,team); yield team;
            }
            case "getObjective" -> objectives.get(a[0]);
            case "registerNewObjective" -> {
                String name = (String)a[0];
                var objective = proxy(org.bukkit.scoreboard.Objective.class, (q,n,b) -> n.equals("getScore") ? proxy(org.bukkit.scoreboard.Score.class,(r,o,c) -> null) : n.equals("getName") ? name : null);
                objectives.put(name,objective); yield objective;
            }
            default -> null;
        });
    }

    private static boolean particleMatches(Object[] args, Location at, int count, double dx, double dy, double dz, double speed) {
        return args[1] instanceof Location loc && loc.distanceSquared(at) < 1e-9 && ((Number)args[2]).intValue() == count
                && ((Number)args[3]).doubleValue() == dx && ((Number)args[4]).doubleValue() == dy
                && ((Number)args[5]).doubleValue() == dz && ((Number)args[6]).doubleValue() == speed;
    }

    private interface Call { Object call(Object proxy, String name, Object[] args) throws Throwable; }
    private static <T> T proxy(Class<T> type, Call call) {
        Map<String,Object> values = new HashMap<>();
        Set<String> defaultTags = new java.util.HashSet<>();
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> {
            if (m.getName().equals("equals")) return p == a[0];
            if (m.getName().equals("hashCode")) return System.identityHashCode(p);
            if (m.getName().equals("toString")) return "fake-" + type.getSimpleName();
            String name = m.getName();
            if ((p instanceof Entity || p instanceof org.bukkit.scoreboard.Team) && (name.startsWith("set") || name.startsWith("add") || name.startsWith("remove") || name.equals("teleport") || name.equals("unregister"))) apiCalls.add(new ApiCall(p, name, a == null ? new Object[0] : a.clone()));
            Object value = call.call(p, name, a);
            if (value == null && p instanceof Entity entity) {
                if (name.equals("getType") && entity instanceof BlockDisplay) value = EntityType.BLOCK_DISPLAY;
                else if (name.equals("getScoreboardTags")) value = defaultTags;
                else if (name.equals("addScoreboardTag")) value = defaultTags.add((String)a[0]);
                else if (name.equals("removeScoreboardTag")) value = defaultTags.remove(a[0]);
                else if (name.equals("remove")) entities.remove(entity.getUniqueId());
                else if (name.equals("getWorld")) { Location loc = entity.getLocation(); if(loc != null) value = loc.getWorld(); }
                else if (name.startsWith("set") && a != null && a.length == 1) values.put(name.substring(3),a[0]);
                else if (name.startsWith("is")) value = values.get(name.substring(2));
                else if (name.startsWith("get")) value = values.get(name.substring(3));
            }
            if (value == null && m.getReturnType().isPrimitive()) {
                if (m.getReturnType() == boolean.class) return false;
                if (m.getReturnType() == long.class) return 0L;
                if (m.getReturnType() == double.class) return 0d;
                if (m.getReturnType() == float.class) return 0f;
                if (m.getReturnType() != void.class) return 0;
            }
            return value;
        }));
    }
    private static void set(Class<?> type, Object target, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }
    private static final class Task implements BukkitTask {
        final int id;
        final Runnable runnable;
        final long period;
        boolean cancelled;
        long due;
        Task(int id, Runnable runnable, long period, long due) { this.id = id; this.runnable = runnable; this.period = period; this.due = due; }
        public int getTaskId() { return id; }
        public Plugin getOwner() { return plugin; }
        public boolean isSync() { return true; }
        public boolean isCancelled() { return cancelled; }
        public void cancel() { cancelled = true; }
    }
}
