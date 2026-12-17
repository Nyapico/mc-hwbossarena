package jp.chiikawa.hwbossarena;

import ch.njol.skript.variables.Variables;
import java.util.Locale;
import org.bukkit.Bukkit;

/** Optional write-through for active Skript readers of the shared arena state. */
final class SkriptStateBridge {
    private SkriptStateBridge() {}

    static void sync(HwBossArena plugin) {
        if (!Bukkit.getPluginManager().isPluginEnabled("Skript")) return;
        if (!Bukkit.isPrimaryThread()) {
            // Read the current state when this runs so an older task cannot restore a stale value.
            Bukkit.getScheduler().runTask(plugin, () -> sync(plugin));
            return;
        }
        Variables.setVariable("kc::state", plugin.controller().state().name().toLowerCase(Locale.ROOT), null, false);
    }
}
