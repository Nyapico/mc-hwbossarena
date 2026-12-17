package jp.chiikawa.hwbossarena;

import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;

/** mob は出現/削除用の内部名、entity はarena内でのUUID照合に使う種類。 */
public record BossDef(String id, String mob, String name, String shortName,
                      EntityType entity, List<Double> center, List<String> cleanup) {
    public BossDef {
        center = List.copyOf(center);
        cleanup = List.copyOf(cleanup);
        if (center.size() != 3) throw new IllegalArgumentException("boss center は3座標必要: " + id);
        if (center.stream().anyMatch(n -> !Double.isFinite(n)))
            throw new IllegalArgumentException("boss center は有限値が必要: " + id);
    }

    public Location location(String world) {
        return new Location(Bukkit.getWorld(world), center.get(0), center.get(1), center.get(2));
    }
}
