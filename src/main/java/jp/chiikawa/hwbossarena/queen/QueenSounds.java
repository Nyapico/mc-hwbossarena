package jp.chiikawa.hwbossarena.queen;

import java.util.List;
import org.bukkit.entity.Player;

/** Arena cues are played at each listener, so distance to the queen never attenuates them. */
final class QueenSounds {
    private QueenSounds() {}
    static void play(List<Player> players, String skill, boolean impact) {
        String sound;
        float pitch;
        boolean danger = true;
        switch (skill) {
            case "eclipse" -> { sound = impact ? "entity.warden.sonic_boom" : "block.bell.use"; pitch = impact ? .65f : .7f; }
            case "colors" -> { sound = impact ? "entity.generic.explode" : "block.beacon.activate"; pitch = impact ? .7f : 1.2f; }
            case "stars" -> { sound = impact ? "block.anvil.land" : "entity.elder_guardian.curse"; pitch = impact ? .65f : 1.1f; }
            case "pillar" -> { sound = impact ? "entity.warden.sonic_boom" : "block.respawn_anchor.charge"; pitch = impact ? .9f : 1.4f; }
            case "moonfall" -> { sound = impact ? "entity.generic.explode" : "entity.warden.sonic_charge"; pitch = impact ? .5f : .6f; }
            case "eye" -> { sound = impact ? "entity.warden.sonic_boom" : "entity.wither.spawn"; pitch = impact ? 1.1f : 1.3f; }
            case "meteor" -> { sound = impact ? "entity.generic.explode" : "entity.ravager.roar"; pitch = impact ? .85f : .8f; }
            case "share" -> { sound = impact ? "block.anvil.land" : "block.anvil.use"; pitch = impact ? .8f : .6f; }
            case "thread" -> { sound = impact ? "block.anvil.land" : "block.end_portal.spawn"; pitch = impact ? 1.1f : 1.6f; }
            case "sand", "clock" -> { sound = impact ? "entity.generic.explode" : "block.bell.resonate"; pitch = impact ? 1.1f : 1.5f; }
            case "orb" -> { danger = false; sound = impact ? "block.amethyst_block.hit" : "entity.evoker.cast_spell"; pitch = impact ? 1.5f : 1.8f; }
            case "lance" -> { danger = false; sound = impact ? "block.glass.hit" : "entity.snowball.throw"; pitch = impact ? 1.1f : 1.4f; }
            case "dark" -> { danger = false; sound = impact ? "block.amethyst_block.hit" : "entity.endermite.ambient"; pitch = impact ? .8f : 1.5f; }
            case "rain" -> { danger = false; sound = impact ? "block.note_block.chime" : "block.amethyst_block.chime"; pitch = impact ? 1.2f : 1.7f; }
            case "ripple" -> { danger = false; sound = impact ? "entity.player.splash" : "entity.fishing_bobber.throw"; pitch = impact ? .8f : 1.2f; }
            case "staff" -> { danger = false; sound = impact ? "entity.player.attack.strong" : "entity.player.attack.sweep"; pitch = impact ? .9f : 1.4f; }
            case "shadow" -> { danger = false; sound = impact ? "entity.ender_eye.death" : "entity.enderman.ambient"; pitch = impact ? 1.2f : 1.5f; }
            case "blackhole" -> { danger = false; sound = impact ? "block.enchantment_table.use" : "block.portal.ambient"; pitch = impact ? 1.5f : 1.8f; }
            default -> throw new IllegalArgumentException("Unknown queen sound: " + skill);
        }
        for (Player player : players) player.playSound(player.getLocation(), sound, danger ? 2f : 1f, pitch);
    }
}
