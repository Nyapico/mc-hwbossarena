package jp.chiikawa.hwbossarena.commands;

import java.util.List;
import java.util.Objects;
import jp.chiikawa.hwbossarena.HwBossArena;
import org.bukkit.command.CommandExecutor;

/** コマンドを受付/パーティー系と戦闘系に分離。 */
public final class ArenaCommands {
    private final HwBossArena plugin;
    public ArenaCommands(HwBossArena plugin) { this.plugin = plugin; }

    public void register() {
        bind(new CountdownCommands(plugin), List.of("hwkingask", "hwkingcountdown", "hwkingcountdownreset",
                "hwbossask", "hwbosscountdown", "hwbosscountdownreset", "hwpartyreq", "hwparty"));
        bind(new FightCommands(plugin), List.of("hwkingstate", "hwkingslain", "hwkingtarget", "hwkinglock",
                "hwktrue", "hwklog", "hwbossstate", "hwbossslain", "hwbosstarget", "hwbosslock", "hwbosstrue", "hwbosslog"));
    }

    private void bind(CommandExecutor executor, List<String> names) {
        for (String name : names) Objects.requireNonNull(plugin.getCommand(name), name).setExecutor(executor);
    }
}
