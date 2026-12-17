package jp.chiikawa.hwbossarena;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * 11-07 DomCore の無い台（hwboss）で、胸当ての特殊効果「守護天使」を DomCore 1.9.7 と同じ判定で再現する。
 * 胸当ての domcore:weapon_stats（最後の欄が特殊効果を ; でつないだもの）に GUARDIAN_ANGEL があれば、
 * 致死ダメージを HP1 で耐えて無敵にする。最後の発動時刻はプレイヤーの domcore:guardian_angel_last_used（DomCore と共通）。
 */
public final class GuardianAngelCompat implements Listener {
    private static final NamespacedKey STATS = new NamespacedKey("domcore", "weapon_stats");
    private static final NamespacedKey LAST_USED = new NamespacedKey("domcore", "guardian_angel_last_used");
    private final HwBossArena plugin;
    private final Map<UUID, Long> invulnerableUntil = new HashMap<>();

    GuardianAngelCompat(HwBossArena plugin) { this.plugin = plugin; }

    private static boolean bypasses(DamageCause cause) {
        return cause == DamageCause.VOID || cause == DamageCause.KILL || cause == DamageCause.SUICIDE;
    }

    static boolean hasGuardianAngel(ItemStack chestplate) {
        if (chestplate == null || !chestplate.hasItemMeta()) return false;
        String stats = chestplate.getItemMeta().getPersistentDataContainer().get(STATS, PersistentDataType.STRING);
        if (stats == null) return false;
        String[] fields = stats.split(",", -1);
        if (fields.length < 5) return false;
        for (String effect : fields[fields.length - 1].split(";")) if (effect.equals("GUARDIAN_ANGEL")) return true;
        return false;
    }

    public boolean invulnerable(Player player) {
        Long until = invulnerableUntil.get(player.getUniqueId());
        if (until == null) return false;
        if (System.currentTimeMillis() < until) return true;
        invulnerableUntil.remove(player.getUniqueId());
        return false;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInvulnerable(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && !bypasses(event.getCause()) && invulnerable(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLethal(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!bypasses(event.getCause()) && invulnerable(player)) { event.setCancelled(true); return; }
        if (bypasses(event.getCause()) || player.getHealth() - event.getFinalDamage() > 0) return;
        if (!hasGuardianAngel(player.getInventory().getChestplate())) return;
        long now = System.currentTimeMillis();
        long cooldown = (long) (plugin.tuning().d("common.guardian-angel.cooldown-seconds") * 1000);
        Long last = player.getPersistentDataContainer().get(LAST_USED, PersistentDataType.LONG);
        if (last != null && last > 0 && last <= now && now - last < cooldown) {
            player.sendMessage("§7守護天使は再発動まであと " + ((cooldown - (now - last) + 999) / 1000) + " 秒です");
            return;
        }
        event.setCancelled(true);
        player.setHealth(1.0);
        player.setFireTicks(0);
        player.getPersistentDataContainer().set(LAST_USED, PersistentDataType.LONG, now);
        long invulnerable = (long) (plugin.tuning().d("common.guardian-angel.invulnerable-seconds") * 1000);
        if (invulnerable > 0) {
            invulnerableUntil.put(player.getUniqueId(), now + invulnerable);
            player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, (int) Math.max(1, (invulnerable + 49) / 50), 4, false, false, true));
        }
        player.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, player.getLocation(), 30, 0.5, 0.5, 0.5, 0.1);
        player.getWorld().playSound(player.getLocation(), Sound.ITEM_TOTEM_USE, 1.0f, 1.0f);
        player.sendMessage("§e§l[!] 守護天使があなたを致命傷から救いました！");
        ConsoleLog.emit("HWCAST|GuardianAngel@-|player=" + player.getName() + "|cause=" + event.getCause());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) { invulnerableUntil.remove(event.getPlayer().getUniqueId()); }
}
