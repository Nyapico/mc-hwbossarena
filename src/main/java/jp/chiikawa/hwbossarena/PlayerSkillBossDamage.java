package jp.chiikawa.hwbossarena;

import io.lumine.mythic.bukkit.events.MythicDamageEvent;
import java.util.UUID;
import java.util.function.Function;
import jp.chiikawa.hwbossarena.queen.QueenMechanics;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/** 11-06: 魔法系の武器（MMOItems の STAFF など）を持ったプレイヤーが唱えた MythicMobs の技が、戦闘中のボスに当たったら倍率を掛ける。 */
final class PlayerSkillBossDamage implements Listener {
    private final HwBossArena plugin;
    private final Function<Player, String> itemType = QueenMechanics.optionalItemType();

    PlayerSkillBossDamage(HwBossArena plugin) { this.plugin = plugin; }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onSkillDamage(MythicDamageEvent event) {
        if (event.getCaster() == null || event.getCaster().getEntity() == null || event.getTarget() == null) return;
        if (!(event.getCaster().getEntity().getBukkitEntity() instanceof Player player)) return;
        String type = itemType.apply(player);
        if (type == null || !QueenMechanics.MAGIC.contains(type)) return;
        FightTracker fight = plugin.fight();
        UUID boss = fight == null ? null : fight.kingId();
        Entity target = event.getTarget().getBukkitEntity();
        if (boss == null || target == null || !boss.equals(target.getUniqueId())) return;
        double factor = plugin.tuning().d("common.player-skill-boss-multiplier");
        if (factor != 1.0) event.setDamage(event.getDamage() * factor);
    }
}
