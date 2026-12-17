package jp.chiikawa.hwbossarena.queen;

import java.lang.reflect.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Vector3f;
import org.joml.Quaternionf;

/** JOML変換とモデル情報を保持するItemMetaで表示を検査。 */
public final class QueenDisplayChecks {
    private static final List<Entity> spawned = new ArrayList<>();
    public static Entity spawn(Location loc, Class<?> kind) {
        final Location[] at={loc.clone()}; final boolean[] removed={false}; final Set<String> tags=new HashSet<>();
        final ItemStack[] item={null}; final UUID id=UUID.randomUUID();
        final Transformation[] transform={new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(1),new Quaternionf())};
        final int[] interpolation={0},updates={0};
        Entity entity=(Entity)Proxy.newProxyInstance(kind.getClassLoader(),new Class<?>[]{kind},(p,m,a)->{
            Object result=switch(m.getName()) {
                case "getUniqueId" -> id;
                case "getWorld" -> loc.getWorld(); case "getLocation" -> at[0].clone();
                case "getTransformation" -> transform[0];
                case "setTransformation" -> {transform[0]=(Transformation)a[0];updates[0]++;yield null;}
                case "setInterpolationDuration" -> {interpolation[0]=(int)a[0];yield null;}
                case "getInterpolationDuration" -> interpolation[0];
                case "getItemStack" -> item[0]; case "setItemStack" -> {item[0]=(ItemStack)a[0];yield null;}
                case "getScoreboardTags" -> tags; case "addScoreboardTag" -> tags.add((String)a[0]);
                case "isValid" -> !removed[0]; case "isDead" -> removed[0];
                case "teleport" -> {at[0]=((Location)a[0]).clone();yield true;}
                case "remove" -> {removed[0]=true;yield null;}
                case "equals" -> p==a[0]; case "hashCode" -> System.identityHashCode(p);case "toString" -> "fake-display";
                default -> null;
            };
            if(result!=null||!m.getReturnType().isPrimitive())return result;
            if(m.getReturnType()==boolean.class)return false;if(m.getReturnType()==float.class)return 0f;
            if(m.getReturnType()==double.class)return 0d;if(m.getReturnType()==long.class)return 0L;return 0;
        });
        spawned.add(entity);return entity;
    }
    static void run(World world) {
        QueenDisplays fx=new QueenDisplays();Location at=new Location(world,1,65,2);int checks=0;
        ItemDisplay ring=fx.ring("warning","orange",at,4);
        require(ring.getScoreboardTags().contains("hwq_fx")&&ring.getItemStack().getType()==Material.PAPER,"paper/tag");checks++;
        require(ring.getItemStack().getItemMeta().getItemModel().toString().equals("halloween:hwq_ring_orange"),"model name");checks++;
        require(ring.getTransformation().getScale().equals(new Vector3f(8,1,8)),"ring radius to diameter");checks++;
        fx.put("beam","hwq_beam",at,30,1,1,Math.PI/2);
        ItemDisplay beam=fx.put("beam","hwq_beam",at,30,1,1,Math.PI/2);
        Vector3f end=beam.getTransformation().getLeftRotation().transform(new Vector3f(30,0,0));
        require(Math.abs(end.x)<.0001&&Math.abs(end.z-30)<.0001,"clock positive X toward positive Z");checks++;
        Location[] moving={at.clone()};fx.timedRing("follow",moving[0],1,5,()->moving[0].clone());
        Entity follower=spawned.getLast();
        fx.tick(1);moving[0].add(2,0,0);fx.tick(2);
        require(follower.getLocation().distanceSquared(moving[0].clone().add(0,.12,0))<.00001,"follows on each tick");checks++;
        fx.tick(4);require(follower.isValid(),"visible until deadline");checks++;
        fx.tick(5);require(!follower.isValid(),"expires exactly at deadline");checks++;
        fx.timedRing("refresh",at,1,10,null);Entity refresh=spawned.getLast();
        fx.timedRing("refresh",at,1,15,null);fx.tick(10);
        require(refresh.isValid()&&spawned.getLast()==refresh,"refresh reuses entity and replaces deadline");checks++;
        fx.tick(15);require(!refresh.isValid(),"refreshed deadline removes entity");checks++;
        fx.timedDisc("floor",at,4,100);Entity floor=spawned.getLast();
        require(((ItemDisplay)floor).getTransformation().getScale().equals(new Vector3f(8,1,8)),"floor radius four");checks++;
        // 同一キーを保った更新と期限。単体の所有者から全回収できることも確認。
        fx.tick(5);fx.clear("beam");fx.cleanup();
        require(!ring.isValid()&&!beam.isValid()&&!floor.isValid(),"normal end and cleanup remove owned displays");checks++;
        require(beam.getInterpolationDuration()==1,"Java interpolation is one tick");checks++;
        System.out.println("PASS: queen display transforms/lifetime/cleanup "+checks+" checks");
    }
    private static void require(boolean ok,String label){if(!ok)throw new AssertionError(label);}
}
