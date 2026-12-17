package jp.chiikawa.hwbossarena;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * 11-07 死亡画面のまま切断した人が入り直すと、鯖は「死んだまま」で読み込み、MPB が体力を書き込むので
 * 「死んでいるのに体力がある」幽霊になる（S4ya_0w0）。入ってきた人が死んだままなら、MPB の読み込みが
 * 済んだころにリスポーンさせる。hwboss は keepInventory が true なので持ち物は残る。
 */
final class GhostRespawn implements Listener {
    private final HwBossArena plugin;
    GhostRespawn(HwBossArena plugin) { this.plugin = plugin; }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        for (long delay : new long[]{20, 60, 120}) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> fix(p, "join"), delay);
        }
    }

    boolean fix(Player p, String why) {
        if (!p.isOnline() || !p.isDead()) return false;
        Boolean keep = p.getWorld().getGameRuleValue(org.bukkit.GameRule.KEEP_INVENTORY);
        var contents = p.getInventory().getContents().clone();
        p.spigot().respawn();
        // keepInventory でない世界でも消さないよう、持ち物を戻す
        if (!Boolean.TRUE.equals(keep)) p.getInventory().setContents(contents);
        ConsoleLog.emit("HWGHOST|" + p.getName() + "|" + why + "|keepInventory=" + keep);
        return true;
    }
}
