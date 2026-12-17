package jp.chiikawa.hwbossarena.commands;

import java.util.UUID;
import jp.chiikawa.hwbossarena.BossDef;
import jp.chiikawa.hwbossarena.ConsoleLog;
import jp.chiikawa.hwbossarena.HwBossArena;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

final class FightCommands implements CommandExecutor {
    private final HwBossArena plugin;
    FightCommands(HwBossArena plugin) { this.plugin = plugin; }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName();
        boolean generic = name.startsWith("hwboss");
        int offset = generic ? 1 : 0;
        if (generic && args.length == 0) return false;
        BossDef boss = plugin.boss(generic ? args[0] : "king");
        if (boss == null) return true;
        if (name.endsWith("log")) {
            // 原作は executable by 制限なし、permission: op。
            if (!sender.hasPermission("op")) return true;
            if (args.length < offset + 2) return false;
            if (!plugin.fight().active() || !plugin.controller().boss().id().equals(boss.id())) return true;
            if (args[offset].equalsIgnoreCase("cast")) ConsoleLog.emit("HWCAST|" + CountdownCommands.join(args, offset + 1));
            else if (args[offset].equalsIgnoreCase("state")) ConsoleLog.emit("HWSTATE|" + CountdownCommands.join(args, offset + 1));
            return true;
        }
        if (sender instanceof Player) return true;
        if (name.endsWith("true")) {
            if (args.length != offset + 2) return false;
            if (!plugin.controller().boss().id().equals(boss.id())) return true;
            Player player = plugin.resolvePlayer(args[offset]);
            try {
                double damage = Double.parseDouble(args[offset + 1]);
                if (player != null && Double.isFinite(damage))
                    plugin.fight().trueDamage().trueDamage(player, damage, "カボチャが直撃した！");
            } catch (NumberFormatException e) { return false; }
            return true;
        }
        if (name.endsWith("state")) {
            if (args.length < offset + 1 || (generic && args.length > offset + 2)) return false;
            String action = args[offset];
            if (action.equalsIgnoreCase("start")) {
                if (generic && args.length != offset + 2) return false;
                UUID uuid = args.length >= offset + 2 ? uuid(CountdownCommands.join(args, offset + 1)) : null;
                if ((!generic || uuid != null) && plugin.controller().selectBoss(boss)) plugin.fight().start(uuid);
            } else if (plugin.controller().boss().id().equals(boss.id())) {
                if (action.equalsIgnoreCase("alive")) plugin.fight().alive();
                else plugin.fight().release();
            }
        } else if (name.endsWith("slain")) {
            if (args.length != offset) return false;
            if (plugin.controller().boss().id().equals(boss.id())) plugin.fight().slain();
        } else if (name.endsWith("target")) {
            if (args.length < offset + 1) return false;
            UUID uuid = uuid(CountdownCommands.join(args, offset));
            if (uuid != null && plugin.controller().boss().id().equals(boss.id())) plugin.fight().target(uuid);
        } else if (name.endsWith("lock")) {
            if (args.length <= offset) return false;
            if (plugin.controller().boss().id().equals(boss.id()))
                plugin.fight().setLocked(CountdownCommands.join(args, offset).equalsIgnoreCase("on"));
        }
        return true;
    }

    private static UUID uuid(String text) {
        try { return UUID.fromString(text); } catch (IllegalArgumentException e) { return null; }
    }
}
