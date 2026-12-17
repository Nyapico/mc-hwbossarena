package jp.chiikawa.hwbossarena;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

/**
 * 11-07 運営の試し用モード（DomDuel の NORMAL と同じ考え方）。on で印を付け、ボスが出る直前（戦闘開始）の持ち物・経験値・体力・効果・ゲームモードを
 * plugins/HwBossArena/testmode/<uuid>.yml に控え、hwboss を抜けるとき（/hub・切断・鯖の停止）に MPB が保存する前（Quit の LOWEST。
 * MPB は HIGHEST）と、戦闘が終わったときに書き戻す。印は off まで残るので、毎回ボスを呼ぶ直前の状態から練習できる。モード中は物を外へ出す経路（落とす・拾う・入れ物・額縁など・死亡時のドロップ）を止める。
 * 残る穴: モード中に鯖が落ちると、MPB の 30 秒ごとの自動保存にモード中の状態が残り得る（控えは次に hwboss へ入ったとき戻す）。
 */
public final class TestMode implements Listener {
    private final HwBossArena plugin;
    private final File dir;
    private final Set<UUID> active = new HashSet<>();
    /** 11-07 全体の練習モード。on の間は、戦闘開始の直前に闘技場の全員の控えを取る。off まで残る。 */
    private boolean globalOn;
    /** 11-07 この回だけの練習（/practice・呼び鈴を鳴らした人が決める）。戦闘が終わるか中止で外れる。 */
    private boolean fightPractice;

    TestMode(HwBossArena plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "testmode");
        // off まで残す（鯖の再起動をまたぐ）
        globalOn = armedFile().exists();
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (UUID id : active) { Player p = Bukkit.getPlayer(id); if (p != null) p.sendActionBar(net.kyori.adventure.text.Component.text("§e練習モードの戦闘中（終わるか hwboss を抜けると元に戻ります・報酬なし）")); }
        }, 40, 40);
    }

    private File file(UUID id) { return new File(dir, id + ".yml"); }
    private File armedFile() { return new File(dir, "armed.txt"); }
    private void saveArmed() {
        try { dir.mkdirs(); if (globalOn) Files.writeString(armedFile().toPath(), "on\n"); else Files.deleteIfExists(armedFile().toPath()); } catch (IOException ignored) { }
    }
    public boolean active(Player p) { return active.contains(p.getUniqueId()); }
    public boolean globalOn() { return globalOn; }
    public boolean fightPractice() { return fightPractice; }
    public void resetFight() { fightPractice = false; }

    /** /practice on|off（呼び鈴を鳴らした人・カウントダウン中だけ）。 */
    public void setFightPractice(Player by, boolean on) {
        if (fightPractice == on) { plugin.text(by, on ? "&7すでに練習モードです。" : "&7練習モードではありません。"); return; }
        fightPractice = on;
        ConsoleLog.emit("BOSSARENA:practice " + (on ? "on" : "off"));
        String msg = on ? "&e&l【練習モード】&r&e" + by.getName() + " が今回の戦闘を練習モードにしました。戦闘が終わるか抜けると持ち物などは元に戻り、報酬は出ません。"
                : "&7【練習モード】" + by.getName() + " が練習モードを取り消しました。今回の戦闘は通常です。";
        for (Player p : Bukkit.getOnlinePlayers()) plugin.text(p, msg);
    }

    public void on(Player p) {
        globalOn = true; saveArmed();
        ConsoleLog.emit("TESTMODE|arm|" + p.getName());
        plugin.text(p, "&e練習モードを on にしました（off まで続きます）。次からの戦闘は、ボスが出る直前に闘技場の全員の持ち物などを控え、戦闘が終わるか hwboss を抜けると元に戻します。報酬は出ません。");
    }

    /** 戦闘開始の直前（ArenaController.spawn）。全体 on なら闘技場の全員の控えを取る。 */
    public void beforeFight() {
        if (!globalOn && !fightPractice) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (active(p)) continue;
            if (p.isDead() || !TrueDamage.playable(p)) continue;
            if (snapshot(p)) plugin.text(p, "&e&l練習モードの戦闘です。&r&e終わるか hwboss を抜けると、持ち物などは今の状態に戻ります。報酬は出ません。");
            else plugin.text(p, "&c練習モード: 持ち物を控えられませんでした。");
        }
    }

    /** 戦闘が終わって IDLE に戻ったとき。 */
    public void afterFight() {
        fightPractice = false;
        for (UUID id : new ArrayList<>(active)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && restore(p, "fight-end")) plugin.text(p, "&aテストモード: 戦闘が終わったので元の状態に戻しました。");
        }
    }

    private boolean snapshot(Player p) {
        if (active(p) || file(p.getUniqueId()).exists()) return false;
        YamlConfiguration y = new YamlConfiguration();
        ItemStack[] contents = p.getInventory().getContents();
        List<String> items = new ArrayList<>();
        for (ItemStack item : contents) items.add(item == null || item.getType().isAir() ? "" : Base64.getEncoder().encodeToString(item.serializeAsBytes()));
        y.set("name", p.getName());
        y.set("items", items);
        y.set("level", p.getLevel()); y.set("exp", (double) p.getExp()); y.set("total-exp", p.getTotalExperience());
        y.set("health", p.getHealth()); y.set("food", p.getFoodLevel()); y.set("saturation", (double) p.getSaturation());
        y.set("effects", new ArrayList<>(p.getActivePotionEffects()));
        y.set("gamemode", p.getGameMode().name());
        try {
            dir.mkdirs();
            File tmp = new File(dir, p.getUniqueId() + ".yml.tmp");
            y.save(tmp);
            Files.move(tmp.toPath(), file(p.getUniqueId()).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) { plugin.text(p, "&c控えを保存できませんでした: " + e.getMessage()); return false; }
        active.add(p.getUniqueId());
        p.addScoreboardTag("hw_practice"); // HalloweenLoot 0.3.5 はこの間の与ダメを数えない（報酬・順位の対象外）
        ConsoleLog.emit("TESTMODE|on|" + p.getName());
        return true;
    }

    /** 控えに戻す。控えが無ければ false。 */
    public boolean restore(Player p, String reason) {
        File f = file(p.getUniqueId());
        if (!f.exists()) { active.remove(p.getUniqueId()); return false; }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        List<String> items = y.getStringList("items");
        ItemStack[] contents = new ItemStack[p.getInventory().getSize()];
        for (int i = 0; i < Math.min(items.size(), contents.length); i++)
            contents[i] = items.get(i).isEmpty() ? null : ItemStack.deserializeBytes(Base64.getDecoder().decode(items.get(i)));
        p.getInventory().setContents(contents);
        p.setItemOnCursor(null);
        p.setLevel(y.getInt("level")); p.setExp((float) y.getDouble("exp")); p.setTotalExperience(y.getInt("total-exp"));
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        for (Object o : y.getList("effects", List.of())) if (o instanceof PotionEffect e) p.addPotionEffect(e);
        try { p.setGameMode(GameMode.valueOf(y.getString("gamemode", "SURVIVAL"))); } catch (IllegalArgumentException ignored) { }
        if (!p.isDead()) p.setHealth(Math.max(1, Math.min(y.getDouble("health", 20), p.getAttribute(Attribute.MAX_HEALTH).getValue())));
        p.setFoodLevel(y.getInt("food", 20)); p.setSaturation((float) y.getDouble("saturation", 5));
        active.remove(p.getUniqueId());
        p.removeScoreboardTag("hw_practice");
        File done = new File(dir, p.getUniqueId() + ".restored-" + System.currentTimeMillis() + ".yml");
        if (!f.renameTo(done)) f.delete();
        ConsoleLog.emit("TESTMODE|restore|" + p.getName() + "|" + reason);
        return true;
    }

    public void off(Player p) {
        boolean was = globalOn; globalOn = false; saveArmed();
        ConsoleLog.emit("TESTMODE|disarm|" + p.getName());
        plugin.text(p, was ? "&a練習モードを off にしました。次の戦闘からは通常です（いま控えのある人は、戦闘が終わるか抜けたときに戻ります）。" : "&7練習モードは off です。");
    }

    public void restoreAll(String reason) {
        for (UUID id : new ArrayList<>(active)) { Player p = Bukkit.getPlayer(id); if (p != null) restore(p, reason); }
    }

    // MPB の退出保存（HIGHEST）より先に戻す。/hub の鯖移動も切断もここを通る。
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        if (active(event.getPlayer())) restore(event.getPlayer(), "quit");
    }

    // 鯖が落ちた等で控えが残っていたら、MPB の読み込みが済んだころに戻す。
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (!file(p.getUniqueId()).exists()) {
            p.removeScoreboardTag("hw_practice");
            if (globalOn && p.isOp()) plugin.text(p, "&e練習モードは on のままです（やめるときは /hwbossarena testmode off）。");
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && restore(p, "join-leftover")) plugin.text(p, "&eテストモードの控えが残っていたので、元の状態に戻しました。");
        }, 100);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) { if (active(event.getPlayer())) { event.setCancelled(true); plugin.text(event.getPlayer(), "&7テストモード中は物を落とせません"); } }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) { if (event.getEntity() instanceof Player p && active(p)) event.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player p) || !active(p)) return;
        var top = event.getInventory();
        // ブロック・実体の入れ物とエンダーチェスト・取引を止める。プラグインの画面（場所なし）は通す（呼び鈴の選択など）。
        if (top.getLocation() != null || top.getType() == InventoryType.ENDER_CHEST || top.getType() == InventoryType.MERCHANT) {
            event.setCancelled(true); plugin.text(p, "&7テストモード中は入れ物を開けません");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntity(PlayerInteractEntityEvent event) {
        if (active(event.getPlayer()) && (event.getRightClicked() instanceof ItemFrame || event.getRightClicked() instanceof ArmorStand
                || event.getRightClicked() instanceof Allay || event.getRightClicked() instanceof org.bukkit.inventory.InventoryHolder)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) { if (active(event.getPlayer())) event.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        if (!active(event.getEntity())) return;
        event.getDrops().clear(); event.setDroppedExp(0); event.setKeepInventory(true); event.setKeepLevel(true);
    }
}
