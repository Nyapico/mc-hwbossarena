package jp.chiikawa.hwbossarena;

import io.lumine.mythic.bukkit.MythicBukkit;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import jp.chiikawa.hwbossarena.commands.ArenaCommands;
import jp.chiikawa.hwbossarena.king.KingCommands;
import jp.chiikawa.hwbossarena.queen.QueenMechanics;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class HwBossArena extends JavaPlugin {
    private final java.util.concurrent.atomic.AtomicReference<Tuning> tuning = new java.util.concurrent.atomic.AtomicReference<>();
    private final ThreadLocal<Tuning> scope = new ThreadLocal<>();
    private jp.chiikawa.hwbossarena.king.KingTriggers triggers;
    private StateStore store;
    private ArenaController controller;
    private FightTracker fight;
    private KingCommands king;
    private QueenMechanics queen;
    private VanillaExecutor vanilla;

    @Override public void onEnable() {
        saveDefaultConfig();
        try {
            reloadTuning();
            vanilla = new VanillaExecutor(this);
            Objects.requireNonNull(getCommand("hwsilent")).setExecutor((sender, command, label, args) -> {
                if (!sender.hasPermission("hwbossarena.admin")) return true;
                if (args.length == 1 && args[0].equalsIgnoreCase("stats")) {
                    if (!(sender instanceof org.bukkit.command.ConsoleCommandSender))
                        sender.sendMessage(vanilla.fallbackCounts().toString());
                    return true;
                }
                if (args.length > 0) dispatch(String.join(" ", args));
                return true;
            });
            store = new StateStore(getDataFolder());
            controller = new ArenaController(this);
            fight = new FightTracker(this);
            getServer().getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");
            new ArenaCommands(this).register();
            new jp.chiikawa.hwbossarena.commands.AdminCommands(this).register();
            new jp.chiikawa.hwbossarena.commands.PracticeCommand(this).register();
            new jp.chiikawa.hwbossarena.commands.StartCommand(this).register();
            triggers = new jp.chiikawa.hwbossarena.king.KingTriggers(this);
            triggers.register();
            king = new KingCommands(this);
            king.register();
            queen = new QueenMechanics(this);
            queen.register();
            getServer().getPluginManager().registerEvents(new PlayerSkillBossDamage(this), this);
            ghost = new GhostRespawn(this);
            getServer().getPluginManager().registerEvents(ghost, this);
            kills = new KillRecords(this);
            Objects.requireNonNull(getCommand("hwboss")).setTabCompleter((sender, cmd, label, args) ->
                    args.length == 1 && "ranking".startsWith(args[0].toLowerCase()) ? java.util.List.of("ranking") : java.util.List.of());
            Objects.requireNonNull(getCommand("hwboss")).setExecutor((sender, cmd, label, args) -> {
                if (args.length >= 1 && args[0].equalsIgnoreCase("ranking")) { for (String line : kills.ranking(5)) sender.sendMessage(line); return true; }
                sender.sendMessage("§7使い方: /hwboss ranking");
                return true;
            });
            testMode = new TestMode(this);
            getServer().getPluginManager().registerEvents(testMode, this);
            // 11-07 DomCore が無い台では守護天使をこちらで再現する（DomCore がある台では二重にしない）
            if (getServer().getPluginManager().getPlugin("DomCore") == null) {
                guardian = new GuardianAngelCompat(this);
                getServer().getPluginManager().registerEvents(guardian, this);
            }
            fight.load();
            king.startGhostTimer();
            controller.load();
        } catch (Exception e) {
            getLogger().log(java.util.logging.Level.SEVERE, "HwBossArena を初期化できません", e);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override public void onDisable() {
        // Skript 同様、停止時に fight/active/dead を解除しない。次のloadで復元する。
        if (testMode != null) testMode.restoreAll("disable");
        if (queen != null) queen.cleanup(false);
        if (king != null) king.shutdown();
        if (store != null) store.save();
        getServer().getMessenger().unregisterOutgoingPluginChannel(this);
    }

    public Tuning tuning() { Tuning local=scope.get(); return local==null?tuning.get():local; }
    public <T> T withTuning(Tuning snapshot, java.util.function.Supplier<T> action) {
        Tuning previous=scope.get(); scope.set(snapshot);
        try {return action.get();} finally {if(previous==null) scope.remove(); else scope.set(previous);}
    }
    public int reloadTuning() throws Exception {
        Tuning candidate;
        try(var defaults=Objects.requireNonNull(HwBossArena.class.getResourceAsStream("/config.yml"))) {
            candidate=Tuning.load(new java.io.File(getDataFolder(),"config.yml"),defaults);
        }
        Tuning previous=tuning.get();
        if (previous != null && controller != null
                && (controller.state() == ArenaState.FIGHT || controller.state() == ArenaState.COUNTDOWN))
            candidate = candidate.retainBosses(previous);
        tuning.set(candidate);
        ParticleBudget.set(candidate.d("common.particle-scale"));
        candidate.warnings().forEach(getLogger()::warning);
        return previous==null?0:candidate.changes(previous);
    }
    public jp.chiikawa.hwbossarena.king.KingTriggers triggers() {return triggers;}
    public BossDef boss(String id) { return tuning().bosses().get(id.toLowerCase(Locale.ROOT)); }
    public Map<String, BossDef> bosses() { return tuning().bosses(); }
    public StateStore store() { return store; }
    public ArenaController controller() { return controller; }
    public FightTracker fight() { return fight; }
    private GuardianAngelCompat guardian;
    private TestMode testMode;
    private KillRecords kills;
    public KillRecords kills() { return kills; }
    private GhostRespawn ghost;
    public boolean fixGhost(org.bukkit.entity.Player p) { return ghost != null && ghost.fix(p, "command"); }
    public TestMode testMode() { return testMode; }
    public GuardianAngelCompat guardian() { return guardian; }
    public KingCommands king() { return king; }
    public QueenMechanics queen() { return queen; }

    /** Skript <player> / parsed as player: UUID、完全一致、唯一の前方一致。 */
    public Player resolvePlayer(String input) {
        if (input == null || input.isEmpty()) return null;
        if (input.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))
            return Bukkit.getPlayer(UUID.fromString(input));
        String prefix = input.toLowerCase(Locale.ENGLISH);
        Player match = null;
        int matches = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            String name = player.getName().toLowerCase(Locale.ENGLISH);
            if (!name.startsWith(prefix)) continue;
            if (name.length() == prefix.length()) return player;
            match = player;
            matches++;
        }
        return matches == 1 ? match : null;
    }

    public VanillaExecutor vanilla() { return vanilla; }
    public void dispatch(String command) { vanilla.execute(command); }

    public void text(CommandSender sender, String text) {
        sender.sendMessage(component(text));
    }

    public Component component(String text) {
        return text.contains("&")
                ? LegacyComponentSerializer.legacyAmpersand().deserialize(text)
                : MiniMessage.miniMessage().deserialize(text.replace("<dark red>", "<dark_red>"));
    }

    public void hub(Player player) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeUTF("Connect");
                out.writeUTF("hub");
            }
            player.sendPluginMessage(this, "BungeeCord", bytes.toByteArray());
        } catch (IOException e) { throw new IllegalStateException(e); }
    }

    /** Skript 同様、指定UUIDのarena内の種類だけで照合する（分身・制御mobも含む）。 */
    public Entity bossEntity(BossDef def, UUID uuid) {
        if (def == null || uuid == null) return null;
        Entity entity = Bukkit.getEntity(uuid);
        return entity != null && entity.getType() == def.entity()
                && entity.getWorld().equals(controller.world()) ? entity : null;
    }

    /** * は前方一致として実在の内部名へ展開。原作同様に報酬なしのmm m killを使う。 */
    public void cleanup(BossDef def) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (String pattern : def.cleanup()) {
            if (pattern.endsWith("*")) {
                String prefix = pattern.substring(0, pattern.length() - 1);
                MythicBukkit.inst().getMobManager().getMobNames().stream()
                        .filter(name -> name.startsWith(prefix)).sorted().forEach(names::add);
            } else names.add(pattern);
        }
        for (String name : names) {
            dispatch("mm m kill " + name);
            if (def.id().equals("king")) {
                if (name.equals("HW_SafeLight")) dispatch("kill @e[type=block_display,tag=hwsafe]");
                if (name.equals("HW_KingClone")) {
                    dispatch("hwfield end");
                    dispatch("kill @e[tag=hwsoul]");
                }
            }
        }
        if (!def.id().equals("king") || !names.contains("HW_SafeLight"))
            dispatch("kill @e[type=block_display,tag=hwsafe]");
        if (!def.id().equals("king") || !names.contains("HW_KingClone")) {
            dispatch("hwfield end");
            dispatch("kill @e[tag=hwsoul]");
        }
    }
}
