package jp.chiikawa.hwbossarena.king;

import java.util.List;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

/** hw-kingdoom.sk 499–529: reselect a participant for each of ten swaps. */
final class SwapSkill {
    private final KingContext c;
    SwapSkill(KingContext c) { this.c = c; }
    void cast(String uuid) {
        Entity king = c.entity(uuid, EntityType.WITHER_SKELETON);
        if (king != null) tick(king, uuid, 0);
    }
    private void tick(Entity king, String uuid, int i) {
        if (i >= c.i("king.swap.count") || king.isDead()) return;
        List<Player> players = c.fight.arenaPlayers();
        if (players.isEmpty()) return;
        Player p = KingContext.random(players);
        Location lk = king.getLocation(), lp = p.getLocation();
        lk.setYaw(lp.getYaw()); lk.setPitch(lp.getPitch());
        lp.setYaw(king.getLocation().getYaw());
        p.teleport(lk);
        c.plugin.dispatch("execute at " + uuid + " run tp " + uuid + " " + KingContext.number(lp.getX()) + " " + KingContext.number(lp.getY()) + " " + KingContext.number(lp.getZ()));
        KingContext.sound(lk, "entity.enderman.teleport", 0.6f, 1.4f);
        c.later(c.i("king.swap.interval-ticks"), () -> tick(king, uuid, i + 1));
    }
}
