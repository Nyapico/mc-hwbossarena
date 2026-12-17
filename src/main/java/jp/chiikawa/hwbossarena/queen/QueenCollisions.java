package jp.chiikawa.hwbossarena.queen;

import java.util.Collection;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/** 毎tickの移動線分と、回転で掃いた扇形を実際の当たり箱で調べる。 */
final class QueenCollisions {
    private QueenCollisions() {}
    record Hit(Player player, Location at) {}
    static Location intersection(Location from, Location to, Entity target, double radius) {
        if (!from.getWorld().equals(target.getWorld())) return null;
        return intersection(from, to, box(target).expand(radius));
    }
    private static Location intersection(Location from, Location to, BoundingBox box) {
        Vector start=from.toVector(), delta=to.toVector().subtract(start);
        if (box.contains(start)) return from.clone();
        double length=delta.length();
        if (length<1e-10) return null;
        var hit=box.rayTrace(start,delta,length);
        return hit==null?null:hit.getHitPosition().toLocation(from.getWorld());
    }
    static Hit first(Location from, Location to, Collection<Player> players, double radius) {
        Hit best=null;double distance=Double.POSITIVE_INFINITY;
        for (Player player:players) {
            Location at=intersection(from,to,player,radius);
            if (at!=null && from.distanceSquared(at)<distance) {
                best=new Hit(player,at);distance=from.distanceSquared(at);
            }
        }
        return best;
    }
    static boolean beam(Player player, Location center, double previous, double current,
                        double length, double radius, double halfHeight) {
        if (!center.getWorld().equals(player.getWorld())) return false;
        // 先端の移動を0.1ブロック以下に分割。半刻み分の拡張で刻み間も覆う。
        int steps=Math.max(1,(int)Math.ceil(Math.abs(current-previous)*length/.1));
        BoundingBox box=box(player).expand(radius+.05,halfHeight,radius+.05);
        for (int i=0;i<=steps;i++) {
            double angle=previous+(current-previous)*i/steps;
            Location end=center.clone().add(Math.cos(angle)*length,0,Math.sin(angle)*length);
            if (intersection(center,end,box)!=null) return true;
        }
        return false;
    }

    /** 当たり箱。取れないとき（試験の作り物など）は足元から幅 0.6・高さ 1.8 の箱。 */
    static BoundingBox box(org.bukkit.entity.Entity e) {
        BoundingBox b = e.getBoundingBox();
        if (b != null) return b.clone();
        org.bukkit.Location l = e.getLocation();
        return new BoundingBox(l.getX() - .3, l.getY(), l.getZ() - .3, l.getX() + .3, l.getY() + 1.8, l.getZ() + .3);
    }
}
