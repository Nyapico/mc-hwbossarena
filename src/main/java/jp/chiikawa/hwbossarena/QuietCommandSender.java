package jp.chiikawa.hwbossarena;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

/** Paper's native feedback sender preserves console permissions and its command origin.
 * Its native source does not inform admins, and every feedback component is discarded. */
final class QuietCommandSender {
    private QuietCommandSender() {}
    static CommandSender create() {
        return Bukkit.createCommandSender(ignored -> {});
    }
}
