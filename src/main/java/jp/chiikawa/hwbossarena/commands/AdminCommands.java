package jp.chiikawa.hwbossarena.commands;
import jp.chiikawa.hwbossarena.HwBossArena;
import org.bukkit.command.*;
import java.util.*;
public final class AdminCommands implements CommandExecutor, TabCompleter {
    private final HwBossArena plugin;
    public AdminCommands(HwBossArena plugin) {this.plugin=plugin;}
    public void register() {var c=Objects.requireNonNull(plugin.getCommand("hwbossarena"));c.setExecutor(this);c.setTabCompleter(this);}
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args) {
        if(!sender.hasPermission("hwbossarena.admin")) {plugin.text(sender,"&c権限がありません");return true;}
        if(args.length==1 && args[0].equalsIgnoreCase("reload")) {
            try {
                int n=plugin.reloadTuning();plugin.text(sender,"&a設定を再読み込みしました（変更 "+n+" 項目）"+(plugin.tuning().warnings().contains("戦闘中のため bosses は据え置き")?" 戦闘中のため bosses は据え置き":""));
                plugin.tuning().warnings().stream().limit(10).forEach(w->plugin.text(sender,"&e"+w));
            }
            catch(Exception e) {plugin.text(sender,"&c再読み込み失敗。以前の設定を継続: "+e.getMessage());}
            return true;
        }
        if(args.length==1 && args[0].equalsIgnoreCase("revive")) {
            plugin.text(sender, plugin.king()!=null && plugin.king().forceRevive()?"&a蘇生円を出しました":"&c出せませんでした（戦闘中でない・既に出ている・置き場所なし）");
            return true;
        }
        if(args.length==2 && args[0].equalsIgnoreCase("respawn")) {
            var t=org.bukkit.Bukkit.getPlayerExact(args[1]);
            plugin.text(sender, t==null?"&cいません":plugin.fixGhost(t)?"&aリスポーンさせました":"&7死んだままではありません");
            return true;
        }
        if(args.length==2 && args[0].equalsIgnoreCase("testmode")) {
            if(!(sender instanceof org.bukkit.entity.Player p)) {plugin.text(sender,"&cプレイヤーだけが使えます");return true;}
            switch(args[1].toLowerCase()) {
                case "on" -> plugin.testMode().on(p);
                case "off" -> plugin.testMode().off(p);
                default -> plugin.text(p, (plugin.testMode().globalOn() ? "&e練習モード: on（全員）" : "&7練習モード: off") + (plugin.testMode().active(p) ? " &e・あなたは控えあり" : ""));
            }
            return true;
        }
        if(args.length==2 && args[0].equalsIgnoreCase("get")) {
            Object v=plugin.tuning().get(args[1]);plugin.text(sender,args[1]+" = "+(v==null?"未定義":jp.chiikawa.hwbossarena.Tuning.display(v)));return true;
        }
        return false;
    }
    @Override public List<String> onTabComplete(CommandSender sender,Command command,String alias,String[] args) {
        if(!sender.hasPermission("hwbossarena.admin"))return List.of();
        return args.length==1?List.of("reload","get","testmode","respawn","revive").stream().filter(s->s.startsWith(args[0])).toList():List.of();
    }
}
