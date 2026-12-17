package jp.chiikawa.hwbossarena.queen;

import java.util.*;
import java.util.function.Supplier;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

/** fx2-contract の原点・単位に従う表示。判定やプレイヤー状態は変更しない。 */
final class QueenDisplays {
    private final Map<String, ItemDisplay> owned = new LinkedHashMap<>();
    private final Map<String, Integer> deadlines = new HashMap<>();
    private final Map<String, Supplier<Location>> followers = new HashMap<>();
    private final Map<String, Double> spins = new HashMap<>();
    private record Residue(Location at, double radius, boolean embers) {}
    private final Map<String, Residue> residues = new HashMap<>();
    static ItemStack item(String model) {
        ItemStack item = new ItemStack(Material.PAPER);
        var meta = item.getItemMeta();
        meta.setItemModel(NamespacedKey.fromString("halloween:" + model));
        item.setItemMeta(meta); return item;
    }
    static void model(ItemDisplay display, String model) {
        var item = display.getItemStack();
        var key = NamespacedKey.fromString("halloween:" + model);
        if (item == null || item.getType() != Material.PAPER || !key.equals(item.getItemMeta().getItemModel()))
            display.setItemStack(item(model));
    }
    ItemDisplay get(String key) { ItemDisplay d = owned.get(key); return d != null && d.isValid() ? d : null; }
    /**
     * 11-09 クライアントの ItemDisplay 描画は中身を必ず Y 軸 180 度回してから描く（1.21.8 の DisplayRenderer$ItemDisplayRenderer、
     * 逆アセンブルで YP.rotation(PI) を確認）。向きが判定と結びつく片側だけの模様（色の扇・時計の針）はこの分を足して置く。
     */
    static final double ITEM_DISPLAY_FLIP = Math.PI;
    ItemDisplay put(String key, String model, Location at, double x, double y, double z, double angle) {
        ItemDisplay display = owned.get(key);
        if (display == null || !display.isValid()) {
            display = at.getWorld().spawn(flat(at), ItemDisplay.class);
            display.addScoreboardTag("hwq_fx"); display.setPersistent(false);
            display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            display.setBrightness(new Display.Brightness(15, 15));
            display.setInterpolationDuration(1); display.setInterpolationDelay(0);
            // Bedrockでは補間を前提にしない。位置・回転を呼び出し側が毎tick更新する。
            display.setTeleportDuration(1); display.setShadowRadius(0); display.setViewRange(2);
            owned.put(key, display);
        }
        model(display, model);
        display.teleport(flat(at));
        pose(display, x, y, z, 0, Math.sin(-angle / 2), 0, Math.cos(-angle / 2));
        return display;
    }
    private static Location flat(Location at) { Location result = at.clone(); result.setYaw(0); result.setPitch(0); return result; }
    static void pose(ItemDisplay display, double x, double y, double z, double qx, double qy, double qz, double qw) {
        var transform = display.getTransformation();
        try {
            Object scale = transform.getClass().getMethod("getScale").invoke(transform);
            scale.getClass().getMethod("set", float.class, float.class, float.class).invoke(scale, (float)x, (float)y, (float)z);
            Object rotation = transform.getClass().getMethod("getLeftRotation").invoke(transform);
            rotation.getClass().getMethod("set", float.class, float.class, float.class, float.class)
                    .invoke(rotation, (float)qx, (float)qy, (float)qz, (float)qw);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException("queen display transformation", e); }
        display.setInterpolationDelay(0); display.setTransformation(transform);
    }
    /** 入力位置から8ブロック下までの最も近い固体上面。段差・ハーフブロックにも合わせる。 */
    static Location ground(Location at) {
        Location result=at.clone();
        World world=at.getWorld(); if(world==null)return result;
        int top=at.getBlockY(), bottom=(int)Math.ceil(at.getY()-8)-1;
        for(int y=top;y>=Math.max(world.getMinHeight(),bottom);y--) {
            var block=world.getBlockAt(at.getBlockX(),y,at.getBlockZ());
            if(block==null || !block.getType().isSolid())continue;
            double surface=block.getBoundingBox().getMaxY();
            if(surface<=at.getY()+.001 && surface>=at.getY()-8) {result.setY(surface);return result;}
        }
        return result;
    }
    ItemDisplay ring(String key, String color, Location at, double radius) {
        return put(key, "hwq_ring_" + color, ground(at).add(0,.12,0), radius * 2, 1, radius * 2, 0);
    }
    ItemDisplay beam(String key, Location from, Location to, double thickness) {
        Vector delta = to.toVector().subtract(from.toVector()); double length = delta.length();
        ItemDisplay d = put(key, "hwq_beam", from, Math.max(.001,length), thickness, thickness, 0);
        if (length < .00001) return d;
        delta.multiply(1 / length);
        // +Xを目標ベクトルへ向ける最短回転。真後ろだけはY軸180度。
        double w = 1 + delta.getX(), qy = -delta.getZ(), qz = delta.getY();
        double norm = Math.sqrt(w*w + qy*qy + qz*qz);
        if (norm < .00001) pose(d,length,thickness,thickness,0,1,0,0);
        else pose(d,length,thickness,thickness,0,qy/norm,qz/norm,w/norm);
        return d;
    }
    void timedRing(String key, Location at, double radius, int deadline, Supplier<Location> follow) {
        timedRing(key,"orange",at,radius,deadline,follow);
    }
    void timedRing(String key, String color, Location at, double radius, int deadline, Supplier<Location> follow) {
        ring(key,color,at,radius); deadlines.put(key,deadline);
        if (follow != null) followers.put(key, () -> { Location p=follow.get(); return p==null?null:ground(p).add(0,.12,0); });
    }
    void timedDisc(String key, Location at, double radius, int deadline) {
        // 旧呼び出しとの互換入口。塗りつぶしモデルは使用しない。
        timedCursedFloor(key,at,radius,deadline);
    }
    void timedCursedFloor(String key, Location at, double radius, int deadline) {
        Location floor=ground(at);
        // 薄い輪のモデルを等倍の厚みで使用し、半径と判定範囲を保つ。
        put(key,"hwq_ring_pink",floor.clone().add(0,.1,0),radius*2,1,radius*2,0);
        residue(key,floor,radius,deadline,false);
    }
    void timedEmbers(String key, Location at, double radius, int deadline) {
        residue(key,ground(at),radius,deadline,true);
    }
    private void residue(String key, Location at, double radius, int deadline, boolean embers) {
        Residue residue=new Residue(at.clone(),radius,embers);
        residues.put(key,residue);deadlines.put(key,deadline);emitResidue(residue);
    }
    private static Location residuePoint(Residue residue) {
        var random=java.util.concurrent.ThreadLocalRandom.current();
        double angle=random.nextDouble()*Math.PI*2, radius=residue.radius*Math.sqrt(random.nextDouble());
        return ground(residue.at.clone().add(Math.cos(angle)*radius,0,Math.sin(angle)*radius)).add(0,.08,0);
    }
    private static void emitResidue(Residue residue) {
        if(residue.embers) {
            for(int i=0;i<3;i++)QueenParticles.rise(residuePoint(residue),Particle.SMALL_FLAME,1,.025);
            QueenParticles.emit(residuePoint(residue),Particle.LAVA,1,0,0,0,0,null);
            for(int i=0;i<3;i++)QueenParticles.rise(residuePoint(residue),Particle.SMOKE,1,.035);
        } else {
            var dust=new Particle.DustOptions(Color.fromRGB(0x3A1A5A),.8f);
            for(int i=0;i<10;i++)QueenParticles.emit(residuePoint(residue),Particle.DUST,1,0,.015,0,0,dust);
            for(int i=0;i<4;i++)QueenParticles.rise(residuePoint(residue),i%2==0?Particle.SOUL:Particle.REVERSE_PORTAL,1,.025);
        }
    }
    void timedModel(String key, String model, Location at, double scale, int deadline, Supplier<Location> follow) {
        put(key,model,at,scale,scale,scale,0);deadlines.put(key,deadline);
        if(follow!=null)followers.put(key,follow);
    }
    void spin(String key, double degreesPerTick) { spins.put(key,degreesPerTick); }
    void tick(int tick) {
        for (String key : new ArrayList<>(deadlines.keySet())) if (tick >= deadlines.get(key)) remove(key);
        for (var follow : new ArrayList<>(followers.entrySet())) {
            Location at=follow.getValue().get();
            if(at==null) remove(follow.getKey()); else owned.get(follow.getKey()).teleport(flat(at));
        }
        if(tick%5==0)for(Residue residue:residues.values())emitResidue(residue);
        for(var spin:spins.entrySet()) {
            ItemDisplay display=owned.get(spin.getKey());
            display.setRotation((float)(tick*spin.getValue()),0);
            if(tick%5==0)QueenParticles.rotatingRing(display.getLocation(),.7,0,Particle.END_ROD,3,
                    Math.toRadians(tick*spin.getValue()),Math.signum(spin.getValue()));
        }
    }
    void release(String key) { owned.remove(key); residues.remove(key); deadlines.remove(key); followers.remove(key); spins.remove(key); }
    void remove(String key) {
        ItemDisplay display=owned.remove(key); if(display!=null) display.remove();
        residues.remove(key);deadlines.remove(key);followers.remove(key);spins.remove(key);
    }
    void clear(String prefix) {
        Set<String> keys=new HashSet<>(owned.keySet());keys.addAll(residues.keySet());
        for(String key:keys)if(key.startsWith(prefix))remove(key);
    }
    void cleanup() { clear(""); }
}
