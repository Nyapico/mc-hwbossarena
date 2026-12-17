package jp.chiikawa.hwbossarena.commands;

import java.util.Objects;
import jp.chiikawa.hwbossarena.ArenaState;
import jp.chiikawa.hwbossarena.HwBossArena;
import org.bukkit.command.*;
import org.bukkit.entity.Player;

/** 11-07 /start: 呼び鈴を鳴らした人（パーティー戦ならリーダー）がカウントダウンを飛ばして今すぐ始める。op はいつでも。 */
public final class StartCommand implements CommandExecutor {
    private final HwBossArena plugin;
    public StartCommand(HwBossArena plugin) { this.plugin = plugin; }
    public void register() { Objects.requireNonNull(plugin.getCommand("start")).setExecutor(this); }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) { plugin.text(sender, "&cプレイヤーだけが使えます"); return true; }
        if (plugin.controller().state() != ArenaState.COUNTDOWN) { plugin.text(p, "&c呼び鈴を鳴らしてから戦闘が始まるまでの間だけ使えます。"); return true; }
        String caller = plugin.controller().caller();
        if (!p.isOp() && (caller == null || !caller.equalsIgnoreCase(p.getName()))) { plugin.text(p, "&c呼び鈴を鳴らした人（パーティー戦はリーダー）だけが使えます。"); return true; }
        if (!plugin.controller().startNow(p.getName())) plugin.text(p, "&c開始できませんでした。");
        return true;
    }
}
