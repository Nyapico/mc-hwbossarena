package jp.chiikawa.hwbossarena;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitRunnable;

/** One shared arena state machine, including the original bell selection screen. */
public final class ArenaController implements Listener {
    private final HwBossArena plugin;
    private final PartyManager party;
    private ArenaState state = ArenaState.IDLE;
    private BossDef boss;
    private UUID asker;
    /** 11-07 この回の呼び鈴を鳴らした人（パーティー戦ならリーダー）。/practice を使える。 */
    private String caller;
    private Long fightStart;
    private long generation;
    private Inventory bossSelection;
    private List<BossDef> bellChoices = List.of();

    public ArenaController(HwBossArena plugin) {
        this.plugin = plugin;
        this.party = new PartyManager(plugin, this);
    }

    public void load() {
        boss = plugin.boss(plugin.store().yaml().getString("kc.boss", "king"));
        if (boss == null) boss = plugin.boss("king");
        try {
            state = ArenaState.valueOf(plugin.store().yaml().getString("kc.state", "idle").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            state = ArenaState.IDLE;
        }
        party.load();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getPluginManager().registerEvents(party, plugin);
        plugin.dispatch("scoreboard objectives add hw_kingcd dummy");
        plugin.dispatch("bossbar remove hw:kingcd");
        if (state != ArenaState.FIGHT) setState(ArenaState.IDLE);
        else SkriptStateBridge.sync(plugin);
        new BukkitRunnable() {
            @Override public void run() {
                if (state == ArenaState.FIGHT && fightStart != null
                        && System.currentTimeMillis() - fightStart > 20_000 && !fight().active()) {
                    setState(ArenaState.IDLE);
                }
            }
        }.runTaskTimer(plugin, 100L, 100L);
    }

    public BossDef boss() { return boss == null ? null : plugin.boss(boss.id()); }
    private static String duration(int seconds) {return seconds % 60 == 0 ? (seconds / 60) + " 分" : seconds + " 秒";}
    public World world() { return Bukkit.getWorld(plugin.tuning().s("arena.world")); }
    public double radius() { return plugin.tuning().d("arena.radius"); }
    public ArenaState state() { return state; }
    public FightTracker fight() { return plugin.fight(); }
    public PartyManager party() { return party; }
    public UUID asker() { return asker; }
    public String caller() { return caller; }

    /** Select the definition for a MythicMobs start command without admitting another boss. */
    public boolean selectBoss(BossDef definition) {
        if (definition == null) return false;
        if ((state != ArenaState.IDLE || fight().active()) && boss != null && !boss.id().equals(definition.id())) return false;
        boss = definition;
        plugin.store().yaml().set("kc.boss", definition.id());
        plugin.store().save();
        return true;
    }

    private void setState(ArenaState next) {
        generation++;
        ArenaState previous = state;
        state = next;
        SkriptStateBridge.sync(plugin);
        plugin.store().yaml().set("kc.state", next.name().toLowerCase(Locale.ROOT));
        if (next == ArenaState.IDLE) {
            caller = null;
            if (plugin.testMode() != null && previous != ArenaState.FIGHT) plugin.testMode().resetFight();
            bossSelection = null;
            bellChoices = List.of();
            party.clear();
            asker = null;
            plugin.dispatch("scoreboard players set __GLOBAL__ hw_kingcd 0");
        } else {
            plugin.dispatch("scoreboard players set __GLOBAL__ hw_kingcd 1");
        }
        plugin.store().save();
        if (next == ArenaState.COUNTDOWN) ConsoleLog.emit("BOSSARENA:boss " + boss.id());
        ConsoleLog.emit("BOSSARENA:" + next.name().toLowerCase(Locale.ROOT));
        if (previous == ArenaState.FIGHT && next == ArenaState.IDLE && plugin.testMode() != null) plugin.testMode().afterFight();
    }

    public void reset() {
        plugin.dispatch("bossbar remove hw:kingcd");
        setState(ArenaState.IDLE);
    }

    /** The bell chooses a boss; direct boss asks (including the mirror) keep their route. */
    public void askBell(String name) {
        if (state != ArenaState.IDLE || fight().active()) return;
        List<BossDef> choices = List.of("king", "queen").stream()
                .filter(id -> Boolean.TRUE.equals(plugin.tuning().get("bosses." + id + ".selectable")))
                .map(plugin::boss).filter(java.util.Objects::nonNull).toList();
        if (choices.isEmpty()) return;
        if (choices.size() == 1) { ask(choices.getFirst(), name); return; }
        Player player = plugin.resolvePlayer(name);
        if (player == null || !selectBoss(choices.getFirst())) return;
        setState(ArenaState.CHOOSING);
        long selection = generation;
        asker = player.getUniqueId();
        bellChoices = choices;
        bossSelection = Bukkit.createInventory(null, 9, "どちらを呼ぶ？");
        bossSelection.setItem(2, choice(Material.CARVED_PUMPKIN, "§6§l" + choices.get(0).name(),
                List.of("§7カボチャの王に挑もう")));
        bossSelection.setItem(6, choice(Material.AMETHYST_SHARD, "§5§l" + choices.get(1).name(),
                List.of("§7宵闇を統べる女王に挑もう")));
        player.openInventory(bossSelection);
        new BukkitRunnable() {
            @Override public void run() {
                if (generation != selection || state != ArenaState.CHOOSING || bossSelection == null) return;
                setState(ArenaState.IDLE);
                player.closeInventory();
            }
        }.runTaskLater(plugin, plugin.tuning().i("countdown.gui-timeout-ticks"));
    }

    public void ask(BossDef definition, String name) {
        if (state != ArenaState.IDLE || fight().active() || !selectBoss(definition)) return;
        Player player = plugin.resolvePlayer(name);
        if (player == null) {
            countdown(definition, name);
            return;
        }
        openParticipation(player);
    }

    private void openParticipation(Player player) {
        String name = player.getName();
        setState(ArenaState.CHOOSING);
        long selection = generation;
        party.mode("open");
        asker = player.getUniqueId();
        Inventory inventory = Bukkit.createInventory(null, 9, guiTitle());
        inventory.setItem(2, choice(Material.LIME_WOOL, "§a§lだれでも参加", List.of("§7/bossarena で誰でも闘技場に入れる")));
        inventory.setItem(6, choice(Material.LIGHT_BLUE_WOOL, "§b§lパーティー", List.of("§7いま闘技場にいる人をロビーへ戻し、", "§7申し込んだ人をあなたが [ACCEPT] / [DENY] で決める")));
        player.openInventory(inventory);
        new BukkitRunnable() {
            @Override public void run() {
                if (generation != selection || state != ArenaState.CHOOSING || !player.getUniqueId().equals(asker)) return;
                player.closeInventory();
                begin(name, "open");
            }
        }.runTaskLater(plugin, plugin.tuning().i("countdown.gui-timeout-ticks"));
    }

    private static ItemStack choice(Material type, String name, List<String> lore) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private String guiTitle() { return boss().shortName() + "戦の参加のしかた"; }

    private void begin(String name, String mode) {
        if (state != ArenaState.CHOOSING) return;
        party.begin(name, mode);
        asker = null;
        countdown(boss(), name);
    }

    public void countdown(BossDef definition, String name) {
        if ((state != ArenaState.IDLE && state != ArenaState.CHOOSING) || fight().active() || !selectBoss(definition)) return;
        setState(ArenaState.COUNTDOWN);
        caller = name;
        long countdown = generation;
        if (party.isParty()) {
            ConsoleLog.emit("BOSSARENA:party-by " + name);
            broadcast(definition.id().equals("queen") ? "<gold>宵闇の女王が近づいている…" : "<gold><bold>【ボス戦】<reset><yellow>" + name + " がパーティー戦で" + definition.shortName() + "の呼び鈴を鳴らした！ <gold>" + duration(plugin.tuning().i("countdown.seconds")) + "後にボス戦が開始されます！");
        } else {
            ConsoleLog.emit("BOSSARENA:countdown-by " + name);
            broadcast(definition.id().equals("queen") ? "<gold>宵闇の女王が近づいている…" : "<gold><bold>【ボス戦】<reset><yellow>" + name + " が" + definition.shortName() + "の呼び鈴を鳴らした！ <gold>" + duration(plugin.tuning().i("countdown.seconds")) + "後にボス戦が開始されます！");
        }
        int seconds = Math.max(0, plugin.tuning().i("countdown.seconds"));
        plugin.dispatch("bossbar add hw:kingcd \"ボス戦開始まで\"");
        plugin.dispatch("bossbar set hw:kingcd color red");
        plugin.dispatch("bossbar set hw:kingcd max " + seconds);
        // The first iteration is immediate; each following iteration follows the original wait.
        if (seconds == 0) {
            spawn(definition);
            return;
        }
        updateBar(seconds);
        new BukkitRunnable() {
            private int remaining = seconds - 1;
            @Override public void run() {
                if (generation != countdown || state != ArenaState.COUNTDOWN) { cancel(); return; }
                if (remaining <= 0) {
                    cancel();
                    spawn(definition);
                    return;
                }
                updateBar(remaining);
                remaining--;
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    /** 11-07 /start: カウントダウンを飛ばして今すぐ始める。 */
    public boolean startNow(String by) {
        if (state != ArenaState.COUNTDOWN) return false;
        ConsoleLog.emit("BOSSARENA:start-now " + by);
        broadcast("<gold><bold>【ボス戦】<reset><yellow>" + by + " がすぐに開始した！");
        spawn(boss());
        return true;
    }

    private void updateBar(int remaining) {
        String time = (remaining / 60) + ":" + String.format(Locale.ROOT, "%02d", remaining % 60);
        plugin.dispatch("bossbar set hw:kingcd name {\"text\":\"" + (boss().id().equals("queen") ? "宵闇の女王が近づいている…" : "ボス戦開始まで " + time) + "\",\"color\":\"gold\"}");
        plugin.dispatch("bossbar set hw:kingcd value " + remaining);
        plugin.dispatch("bossbar set hw:kingcd players @a");
    }

    private void spawn(BossDef definition) {
        plugin.dispatch("bossbar remove hw:kingcd");
        if (state != ArenaState.COUNTDOWN) return;
        if (plugin.testMode() != null) plugin.testMode().beforeFight();
        setState(ArenaState.FIGHT);
        party.fightStarted();
        fightStart = System.currentTimeMillis();
        broadcast("<dark red><bold>【ボス戦】" + definition.name() + "が現れた！");
        Location center = definition.location(plugin.tuning().s("arena.world"));
        if (world() != null) plugin.dispatch("mm m spawn " + definition.mob() + " 1 " + world().getName() + "," + center.getBlockX() + "," + center.getBlockY() + "," + center.getBlockZ());
    }

    public void broadcast(String message) {
        Bukkit.broadcast(plugin.component(message));
    }

    @EventHandler(priority = EventPriority.HIGH) public void onClick(InventoryClickEvent event) {
        if (bossSelection != null && event.getView().getTopInventory() == bossSelection
                && state == ArenaState.CHOOSING && event.getWhoClicked().getUniqueId().equals(asker)) {
            event.setCancelled(true);
            int index = event.getRawSlot() == 2 ? 0 : event.getRawSlot() == 6 ? 1 : -1;
            if (index < 0) return;
            BossDef selected = bellChoices.get(index);
            long selection = ++generation;
            Player player = (Player) event.getWhoClicked();
            new BukkitRunnable() {
                @Override public void run() {
                    if (generation != selection || state != ArenaState.CHOOSING) return;
                    if (!player.isOnline()) { setState(ArenaState.IDLE); return; }
                    boss = selected;
                    plugin.store().yaml().set("kc.boss", selected.id());
                    plugin.store().save();
                    bossSelection = null;
                    openParticipation(player);
                }
            }.runTaskLater(plugin, 1L);
            return;
        }
        if (state != ArenaState.CHOOSING || !event.getWhoClicked().getUniqueId().equals(asker)
                || !event.getView().getTitle().equals(guiTitle())) return;
        event.setCancelled(true);
        if (event.getRawSlot() < 0 || event.getRawSlot() >= event.getView().getTopInventory().getSize()) return;
        ItemStack item = event.getCurrentItem();
        if (item == null) return;
        String mode;
        if (item.getType() == Material.LIME_WOOL) mode = "open";
        else if (item.getType() == Material.LIGHT_BLUE_WOOL) mode = "party";
        else return;
        Player player = (Player) event.getWhoClicked();
        player.closeInventory();
        begin(player.getName(), mode);
    }

    @EventHandler(priority = EventPriority.HIGH) public void onClose(InventoryCloseEvent event) {
        if (state != ArenaState.CHOOSING || !event.getPlayer().getUniqueId().equals(asker)) return;
        if (event.getInventory() == bossSelection) { setState(ArenaState.IDLE); return; }
        if (!event.getView().getTitle().equals(guiTitle())) return;
        long selection = generation;
        new BukkitRunnable() {
            @Override public void run() {
                if (generation == selection && state == ArenaState.CHOOSING && event.getPlayer().getUniqueId().equals(asker))
                    begin(event.getPlayer().getName(), "open");
            }
        }.runTaskLater(plugin, 2L);
    }

    @EventHandler(priority = EventPriority.HIGH) public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (state != ArenaState.FIGHT || player.isOp()) return;
        new BukkitRunnable() {
            @Override public void run() {
                if (!player.isOnline()) return;
                plugin.text(player, "<red>ボス戦の最中なので闘技場には入れません。終わるまでお待ちください。");
                plugin.hub(player);
            }
        }.runTaskLater(plugin, 20L);
    }
}
