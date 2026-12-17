package jp.chiikawa.hwbossarena.king;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

/** hw-kingdoom.sk 2499–2556. The 10-tick timer remains active even with selfrevive off. */
final class HelpingSkill {
    private final KingContext c;
    private final GhostSkill ghosts;
    HelpingSkill(KingContext c, GhostSkill ghosts) { this.c = c; this.ghosts = ghosts; }
    void clearTags() {
        for (Player p : Bukkit.getOnlinePlayers()) p.removeScoreboardTag("hwk_helping");
    }
    void tick() {
        clearTags();
        Map<String, Object> state = c.fight.temporary();
        if (!c.fight.active()) {
            state.keySet().removeIf(k -> k.startsWith("-hwkg::ready::") || k.startsWith("-hwkg::hold::") || k.startsWith("-hwkg::t0::"));
            return;
        }
        if (c.world() == null) return;
        for (Player p : c.world().getPlayers()) {
            String id = p.getUniqueId().toString();
            Object t0 = state.get("-hwkg::t0::" + id);
            if (t0 instanceof Number t && !state.containsKey("-hwkg::ready::" + id)
                    && System.currentTimeMillis() / 1000.0 - t.doubleValue() >= c.d("common.ghost.collect-seconds")) {
                state.remove("-hwkg::t0::" + id);
                state.remove("-hwkg::n::" + id);
                c.plugin.text(p, "&7時間切れ — 魂の欠片が散った（もう一度 30 秒で 5 つ）");
                p.playSound(p.getLocation(), "block.fire.extinguish", org.bukkit.SoundCategory.MASTER, 1, 1.2f);
            }
        }
        for (Player g : c.world().getPlayers()) {
            String id = g.getUniqueId().toString();
            if (!state.containsKey("-hwkg::ready::" + id)) continue;
            if (!ghosts.isGhost(g)) {
                state.remove("-hwkg::ready::" + id); state.remove("-hwkg::hold::" + id);
                continue;
            }
            for (int y = 0; y < 8; y++) if (jp.chiikawa.hwbossarena.ParticleBudget.keep()) c.world().spawnParticle(Particle.SOUL_FIRE_FLAME,
                    g.getLocation().add(0, y - 2, 0), 2, 0.15, 0, 0.15, 0, null, true);
            List<Player> helpers = new ArrayList<>();
            for (Player p : c.fight.arenaPlayers())
                if (!ghosts.isGhost(p) && KingContext.distance(p, g) <= c.d("common.ghost.help-radius")) helpers.add(p);
            if (helpers.isEmpty()) {
                state.remove("-hwkg::hold::" + id);
                g.sendActionBar(c.plugin.component("&b&l魂が集まった — 生きている仲間を待っている &7（2 マス以内に 3 秒）"));
                continue;
            }
            double hold = ((Number) state.getOrDefault("-hwkg::hold::" + id, 0d)).doubleValue() + 0.5;
            state.put("-hwkg::hold::" + id, hold);
            for (Player p : helpers) {
                p.addScoreboardTag("hwk_helping");
                p.sendActionBar(c.plugin.component("&b&l" + g.getName() + " の手を取っている… &f"
                        + KingContext.number(hold) + "/3 秒 &7（殴れない）"));
            }
            g.sendActionBar(c.plugin.component("&b&l仲間が手を取っている… &f" + KingContext.number(hold) + "/3 秒"));
            if (hold >= c.d("common.ghost.help-seconds")) ghosts.revive(g, helpers.getFirst().getLocation());
        }
    }
    void damage(EntityDamageByEntityEvent event) {
        // Skript 2.16 ExprAttacker resolves projectile shooters; no king UUID check here.
        Entity attacker = event.getDamager();
        if (attacker instanceof Projectile projectile)
            attacker = projectile.getShooter() instanceof Entity entity ? entity : null;
        if (event.getEntity().getType() == EntityType.WITHER_SKELETON && attacker instanceof Player p
                && p.getScoreboardTags().contains("hwk_helping")) {
            event.setCancelled(true);
            p.sendActionBar(c.plugin.component("&7仲間の手を取っている間は殴れない"));
        }
    }
}
