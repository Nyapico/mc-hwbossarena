package jp.chiikawa.hwbossarena;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitRunnable;

/** Persisted party admissions and temporary relay requests from hw-bosscountdown.sk. */
public final class PartyManager implements Listener {
    private final HwBossArena plugin;
    private final ArenaController arena;
    private String mode = "open";
    private String leader;
    // Skript variable paths are case-insensitive, including player-name list indices.
    private final Set<String> accepted = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private final Set<String> denied = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private final Set<String> acceptedUuids = new HashSet<>();
    private final Set<String> deniedUuids = new HashSet<>();
    private final Map<String, Long> requests = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Set<UUID> waiting = new HashSet<>();

    public PartyManager(HwBossArena plugin, ArenaController arena) {
        this.plugin = plugin;
        this.arena = arena;
    }

    public void load() {
        mode = plugin.store().yaml().getString("kc.mode", "open");
        leader = plugin.store().yaml().getString("kc.leader");
        accepted.addAll(plugin.store().yaml().getStringList("kc.okn"));
        denied.addAll(plugin.store().yaml().getStringList("kc.deniedn"));
        acceptedUuids.addAll(plugin.store().yaml().getStringList("kc.ok"));
        deniedUuids.addAll(plugin.store().yaml().getStringList("kc.denied"));
    }

    private void save() {
        plugin.store().yaml().set("kc.mode", mode);
        plugin.store().yaml().set("kc.leader", leader);
        plugin.store().yaml().set("kc.okn", accepted.stream().sorted().toList());
        plugin.store().yaml().set("kc.deniedn", denied.stream().sorted().toList());
        plugin.store().yaml().set("kc.ok", acceptedUuids.stream().sorted().toList());
        plugin.store().yaml().set("kc.denied", deniedUuids.stream().sorted().toList());
        plugin.store().save();
    }

    public boolean isParty() { return "party".equals(mode); }
    public String mode() { return mode; }
    public String leader() { return leader; }
    public Set<UUID> waiting() { return waiting; }
    public Map<String, Long> requests() { return requests; }
    public Set<String> accepted() { return accepted; }
    public Set<String> denied() { return denied; }
    public void mode(String value) { mode = value; save(); }

    public void clear() {
        mode = "open";
        leader = null;
        accepted.clear();
        denied.clear();
        acceptedUuids.clear();
        deniedUuids.clear();
        requests.clear();
        waiting.clear();
        save();
    }

    public void begin(String name, String selectedMode) {
        mode = selectedMode;
        if (isParty()) {
            leader = name;
            acceptedUuids.clear();
            accepted.clear();
            denied.clear();
            requests.clear();
            waiting.clear();
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.isOp() || player.getName().equalsIgnoreCase(name)) continue;
                plugin.text(player, "<yellow>" + name + " がパーティー戦を始めたため、ロビーへ戻します。<gray>（/bossarena で申し込めます）");
                plugin.hub(player);
            }
        }
        save();
    }

    public void fightStarted() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!waiting.remove(player.getUniqueId())) continue;
            plugin.text(player, "<red>許可が出ないままボス戦が始まりました。");
            plugin.hub(player);
        }
    }

    public void request(String name) {
        if (arena.state() != ArenaState.COUNTDOWN || !isParty()) return;
        if (denied.contains(name)) { ConsoleLog.emit("HWPARTY|denied|" + name); return; }
        if (accepted.contains(name)) { ConsoleLog.emit("HWPARTY|accept|" + name); return; }
        Player player = plugin.resolvePlayer(leader);
        if (player == null || !player.isOnline()) return;
        requests.put(name, System.currentTimeMillis());
        plugin.dispatch("tellraw " + leader + " [{\"text\":\"【パーティー】 \",\"color\":\"gold\"},{\"text\":\"" + name + "\",\"color\":\"white\",\"bold\":true},{\"text\":\" が参加を申し込んだ  \",\"color\":\"gold\"},{\"text\":\"[ACCEPT]\",\"color\":\"green\",\"bold\":true,\"click_event\":{\"action\":\"run_command\",\"command\":\"/hwparty accept " + name + "\"}},{\"text\":\"  \"},{\"text\":\"[DENY]\",\"color\":\"red\",\"bold\":true,\"click_event\":{\"action\":\"run_command\",\"command\":\"/hwparty deny " + name + "\"}}]");
        player.playSound(player.getLocation(), "block.note_block.pling", 1f, 1.5f);
        new BukkitRunnable() {
            @Override public void run() {
                // The original checks only existence, even when a repeated request replaced it.
                if (requests.remove(name) != null) ConsoleLog.emit("HWPARTY|timeout|" + name);
            }
        }.runTaskLater(plugin, plugin.tuning().i("countdown.party-request-ticks"));
    }

    public void answer(Player player, String action, String name) {
        if (!isParty()) return;
        if (!player.getName().equalsIgnoreCase(leader)) {
            plugin.text(player, "<red>パーティーのリーダーだけが決められます。");
            return;
        }
        if (requests.remove(name) == null) {
            plugin.text(player, "<gray>" + name + " はもう決まっています。");
            return;
        }
        if (action.equalsIgnoreCase("accept")) {
            accepted.add(name);
            ConsoleLog.emit("HWPARTY|accept|" + name);
            plugin.text(player, "<green>" + name + " の参加を許可しました（闘技場へ送ります）。");
        } else {
            denied.add(name);
            ConsoleLog.emit("HWPARTY|deny|" + name);
            plugin.text(player, "<gray>" + name + " の参加を断りました（このパーティー戦にはもう申し込めません）。");
        }
        save();
    }

    @EventHandler(priority = EventPriority.HIGH) public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (arena.state() != ArenaState.COUNTDOWN || !isParty() || player.isOp()
                || player.getName().equalsIgnoreCase(leader) || acceptedUuids.contains(player.getUniqueId().toString())
                || accepted.contains(player.getName())) return;
        new BukkitRunnable() {
            @Override public void run() {
                if (!player.isOnline() || arena.state() != ArenaState.COUNTDOWN || !isParty()) return;
                plugin.text(player, "<gold>パーティー戦です。<gray>ロビーで /bossarena を打つと " + leader + " に参加を申し込めます。");
                plugin.hub(player);
            }
        }.runTaskLater(plugin, 20L);
    }

    @EventHandler(priority = EventPriority.HIGH) public void onQuit(PlayerQuitEvent event) {
        if (!isParty() || arena.state() != ArenaState.COUNTDOWN || !event.getPlayer().getName().equalsIgnoreCase(leader)) return;
        mode = "open";
        save();
        ConsoleLog.emit("BOSSARENA:party-open");
        arena.broadcast("<gold>【ボス戦】<yellow>リーダーが抜けたため、誰でも参加できるようになりました。");
        World world = arena.world();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!waiting.remove(player.getUniqueId())) continue;
            player.setGameMode(GameMode.SURVIVAL);
            player.setFlySpeed(0.1f);
            if (world != null) player.teleport(world.getSpawnLocation());
        }
    }
}
