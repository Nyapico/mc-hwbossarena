package jp.chiikawa.hwbossarena.king;

import java.util.Locale;
import java.util.Set;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.WitherSkeleton;

/** hw-kingdoom.sk 650–699. MythicMobs owns the clones and the fifteen-second wait. */
final class SplitSkill {
    private static final Set<String> IGNORED = Set.of("SUFFOCATION", "CRAMMING", "FALL", "FIRE",
            "FIRE_TICK", "LAVA", "DROWNING", "CONTACT", "HOT_FLOOR", "VOID", "KILL",
            "WORLD_BORDER", "STARVATION", "FREEZE", "SUICIDE");
    private final KingContext c;
    SplitSkill(KingContext c) { this.c = c; }

    void cast(String mode, String uuid) {
        Entity king = c.entity(uuid, EntityType.WITHER_SKELETON);
        if (king == null) return;
        if (mode.equalsIgnoreCase("start")) {
            c.fight.temporary().put("-hwks::main", uuid);
            c.fight.temporary().put("-hwks::loc", king.getLocation());
            // NBT first: data merge writes the old position back to the entity.
            c.plugin.dispatch("data merge entity " + uuid + " {NoGravity:1b,NoAI:1b,Invulnerable:1b}");
            teleport(uuid, king.getLocation().add(0, c.d("king.split.hide-height"), 0));
            c.plugin.dispatch("effect give " + uuid + " minecraft:invisibility 17 0 true");
        } else {
            Location to = null;
            for (WitherSkeleton clone : c.world().getEntitiesByClass(WitherSkeleton.class))
                if (ChatColor.stripColor(clone.getName()).contains("分身")) to = clone.getLocation();
            if (to == null) to = (Location) c.fight.temporary().get("-hwks::loc");
            restore(uuid, to);
            c.plugin.dispatch("mm m kill HW_KingClone");
            clear();
        }
    }

    void damage(double amount, String cause) {
        String main = (String) c.fight.temporary().get("-hwks::main");
        if (main == null || IGNORED.contains(cause.toUpperCase(Locale.ENGLISH))) return;
        Entity king = c.entity(main, EntityType.WITHER_SKELETON);
        if (king instanceof LivingEntity living)
            living.setHealth(Math.min(living.getAttribute(Attribute.MAX_HEALTH).getValue(),
                    Math.max(1, living.getHealth() - amount * c.d("king.split.damage-transfer"))));
    }

    private void restore(String uuid, Location to) {
        c.plugin.dispatch("data merge entity " + uuid + " {NoGravity:0b,NoAI:0b,Invulnerable:0b}");
        c.plugin.dispatch("effect clear " + uuid + " minecraft:invisibility");
        if (to != null) teleport(uuid, to);
    }
    private void teleport(String uuid, Location to) {
        c.plugin.dispatch("execute at " + uuid + " run tp " + uuid + " " + KingContext.number(to.getX()) + " "
                + KingContext.number(to.getY()) + " " + KingContext.number(to.getZ()));
    }
    private void clear() {
        c.fight.temporary().remove("-hwks::main");
        c.fight.temporary().remove("-hwks::loc");
    }
    void cleanup(boolean wipe) {
        String main = (String) c.fight.temporary().get("-hwks::main");
        if (!wipe) {
            if (main != null && c.entity(main, EntityType.WITHER_SKELETON) != null)
                restore(main, (Location) c.fight.temporary().get("-hwks::loc"));
            c.plugin.dispatch("mm m kill HW_KingClone");
        }
        clear();
    }
}
