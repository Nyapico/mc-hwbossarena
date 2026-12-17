package jp.chiikawa.hwbossarena.commands;

import jp.chiikawa.hwbossarena.BossDef;
import jp.chiikawa.hwbossarena.HwBossArena;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

final class CountdownCommands implements CommandExecutor {
    private final HwBossArena plugin;
    CountdownCommands(HwBossArena plugin) { this.plugin = plugin; }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName();
        if (name.equals("hwparty")) {
            if (!(sender instanceof Player player)) return true;
            if (args.length < 2) return false;
            plugin.controller().party().answer(player, args[0], join(args, 1));
            return true;
        }
        if (sender instanceof Player) return true;
        if (name.equals("hwpartyreq")) {
            if (args.length == 0) return false;
            plugin.controller().party().request(join(args, 0));
            return true;
        }
        boolean generic = name.startsWith("hwboss");
        int offset = generic ? 1 : 0;
        if (generic && args.length == 0) return false;
        BossDef boss = plugin.boss(generic ? args[0] : "king");
        if (boss == null) return true;
        if (name.endsWith("reset")) {
            if (args.length != offset) return false;
            if (plugin.controller().boss().id().equals(boss.id())) plugin.controller().reset();
        } else {
            if (args.length <= offset) return false;
            String player = join(args, offset);
            if (name.equals("hwkingask")) plugin.controller().askBell(player);
            else if (name.endsWith("ask")) plugin.controller().ask(boss, player);
            else plugin.controller().countdown(boss, player);
        }
        return true;
    }

    static String join(String[] args, int start) {
        return String.join(" ", java.util.Arrays.copyOfRange(args, start, args.length));
    }
}
