package jp.chiikawa.hwbossarena.commands;

import java.util.List;
import java.util.Objects;
import jp.chiikawa.hwbossarena.ArenaState;
import jp.chiikawa.hwbossarena.HwBossArena;
import org.bukkit.command.*;
import org.bukkit.entity.Player;

/** 11-07 /practice on|off: 呼び鈴を鳴らした人（パーティー戦ならリーダー）が、カウントダウン中にこの回を練習モードにする。op はいつでも。 */
public final class PracticeCommand implements CommandExecutor, TabCompleter {
    private final HwBossArena plugin;
    public PracticeCommand(HwBossArena plugin) { this.plugin = plugin; }
    public void register() { var c = Objects.requireNonNull(plugin.getCommand("practice")); c.setExecutor(this); c.setTabCompleter(this); }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) { plugin.text(sender, "&cプレイヤーだけが使えます"); return true; }
        if (args.length != 1 || !(args[0].equalsIgnoreCase("on") || args[0].equalsIgnoreCase("off"))) {
            plugin.text(p, "&7使い方: /practice on|off（呼び鈴を鳴らした人が、戦闘が始まる前に）。今: "
                    + (plugin.testMode().fightPractice() || plugin.testMode().globalOn() ? "&e練習モード" : "&7通常"));
            return true;
        }
        if (plugin.controller().state() != ArenaState.COUNTDOWN) { plugin.text(p, "&c呼び鈴を鳴らしてから戦闘が始まるまでの間だけ切り替えられます。"); return true; }
        String caller = plugin.controller().caller();
        if (!p.isOp() && (caller == null || !caller.equalsIgnoreCase(p.getName()))) { plugin.text(p, "&c呼び鈴を鳴らした人（パーティー戦はリーダー）だけが切り替えられます。"); return true; }
        plugin.testMode().setFightPractice(p, args[0].equalsIgnoreCase("on"));
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        return a.length == 1 ? List.of("on", "off").stream().filter(x -> x.startsWith(a[0].toLowerCase())).toList() : List.of();
    }
}
