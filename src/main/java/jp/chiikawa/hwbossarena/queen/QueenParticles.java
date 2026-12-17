package jp.chiikawa.hwbossarena.queen;

import java.util.*;
import org.bukkit.*;
import org.bukkit.util.Vector;

/** 女王の粒子。同一ブロック・tick合計60個、瞬間の衝撃波だけ120個まで。 */
final class QueenParticles {
    static final Color PURPLE=Color.fromRGB(155,65,220), GOLD=Color.fromRGB(255,200,65),
            PINK=Color.fromRGB(255,100,180), CRIMSON=Color.fromRGB(155,12,40);
    private record Cell(World world,int x,int y,int z) {}
    private static final Map<Cell,Integer> used=new HashMap<>();
    private static int budgetTick=Integer.MIN_VALUE;
    private QueenParticles() {}
    private static int reserve(Location at, int count, int limit) {
        int tick=Bukkit.getCurrentTick();
        if(tick!=budgetTick) {used.clear();budgetTick=tick;}
        Cell cell=new Cell(at.getWorld(),at.getBlockX(),at.getBlockY(),at.getBlockZ());
        count=jp.chiikawa.hwbossarena.ParticleBudget.count(count);   // 11-08 全体倍率
        int amount=Math.min(Math.max(0,limit-used.getOrDefault(cell,0)),Math.max(0,count));
        if(amount>0)used.merge(cell,amount,Integer::sum);
        return amount;
    }
    static <T> void emit(Location at, Particle particle, int count, double x, double y, double z, double speed, T data) {
        int amount=reserve(at,Math.max(1,count),60);
        if(amount>0)at.getWorld().spawnParticle(particle,at,count==0?0:amount,x,y,z,speed,data);
    }
    /** 速度を持つ粒を同一tickに等角度で水平射出。予算で減る場合も全周を保つ。 */
    static void shockwave(Location center, Particle particle, int count, double speed, double height) {
        Location at=center.clone().add(0,height,0);
        int points=reserve(at,count,120);
        for(int i=0;i<points;i++) {
            double angle=i*Math.PI*2/points;
            at.getWorld().spawnParticle(particle,at,0,Math.cos(angle),0,Math.sin(angle),speed);
        }
    }
    /** 拡大中の縁から同じ中心の外側へ射出。継続演出は通常の60個制限。 */
    static void shockwave(Location center, Particle particle, int count, double speed, double height, double radius) {
        for(int i=0;i<count;i++) {
            double angle=i*Math.PI*2/count, x=Math.cos(angle), z=Math.sin(angle);
            emit(center.clone().add(x*radius,height,z*radius),particle,0,x,0,z,speed,null);
        }
    }
    /** 色付きの衝撃波。呼び出し側の半径更新で床上を外へ広げる。 */
    static void shockwave(Location center, Color color, int count, double radius, double height) {
        for(int i=0;i<count;i++) {
            double a=i*Math.PI*2/count;
            emit(center.clone().add(Math.cos(a)*radius,height,Math.sin(a)*radius),Particle.DUST,1,0,0,0,0,new Particle.DustOptions(color,1.1f));
        }
    }
    static void dust(Location at, Color color, int count, double spread) {
        emit(at,Particle.DUST,count*2,spread,spread,spread,0,new Particle.DustOptions(color,.85f));
    }
    static void burst(Location at, Particle particle, int count, double spread) {
        if(particle==Particle.FLASH) {emit(at,particle,1,0,0,0,0,null);return;}
        if(particle==Particle.EXPLOSION || particle==Particle.SWEEP_ATTACK) {
            emit(at,particle,count,spread,spread,spread,0,null);
            particle=Particle.CRIT;
        }
        sphere(at,particle,count*2,.25+Math.min(1,spread)*.3);
    }
    /** Fibonacci球で上下を含む全方向へ。減数時も球全体を覆う。 */
    static void sphere(Location at, Particle particle, int count, double speed) {
        int points=reserve(at,count,60);
        for(int i=0;i<points;i++) {
            Vector d=sphereDirection(i,points);
            at.getWorld().spawnParticle(particle,at,0,d.getX(),d.getY(),d.getZ(),speed);
        }
    }
    private static Vector sphereDirection(int i,int count) {
        double y=1-2*(i+.5)/count, r=Math.sqrt(Math.max(0,1-y*y)), a=i*Math.PI*(3-Math.sqrt(5));
        return new Vector(Math.cos(a)*r,y,Math.sin(a)*r);
    }
    static void directed(Location at,Particle particle,Vector direction,double speed) {
        if(direction.lengthSquared()<1e-10)return;
        Vector d=direction.clone().normalize();
        emit(at,particle,0,d.getX(),d.getY(),d.getZ(),speed,null);
    }
    static void trail(Location at,Particle particle,Vector movement,int count,double speed) {
        Vector reverse=movement.clone().multiply(-1);
        for(int i=0;i<count*2;i++)directed(at,particle,reverse,speed);
    }
    static void rise(Location at,Particle particle,int count,double speed) {
        for(int i=0;i<count;i++)directed(at,particle,new Vector(0,1,0),speed);
    }
    /** +角度の接線（またはその逆）に、弱い中心向き成分を加える。 */
    static void swirl(Location at,Location center,Particle particle,double sign,double speed) {
        Vector radial=at.toVector().subtract(center.toVector());
        if(radial.lengthSquared()<1e-10)return;
        Vector tangent=new Vector(-radial.getZ()*sign,0,radial.getX()*sign);
        if(tangent.lengthSquared()>1e-10)tangent.normalize();
        directed(at,particle,tangent.add(radial.normalize().multiply(-.25)),speed);
    }
    /** 輪の縁から高さ2まで、接線方向と上向きの速度を持つ光を螺旋状に立ち上げる。 */
    static void eyeSpiral(Location center,double radius,int tick) {
        for(int i=0;i<4;i++) {
            double height=Math.floorMod(tick+i*5,20)/10.0;
            double angle=tick*.22+i*Math.PI/2+height*1.5;
            double x=Math.cos(angle),z=Math.sin(angle);
            Location at=center.clone().add(x*radius,.1+height,z*radius);
            directed(at,i%2==0?Particle.ELECTRIC_SPARK:Particle.END_ROD,new Vector(-z,.8,x),.09);
        }
    }
    /** 輪が止まる瞬間に、外側から中心へ水平に吸い込む。 */
    static void eyeInward(Location center,double radius) {
        inwardRing(center,radius+.6,32,.35,0);
    }
    /** END_RODは白く、count=0で内向きの速度を指定できる。 */
    static void inwardRing(Location center,double radius,int count,double speed,double angle) {
        for(int i=0;i<count;i++) {
            double a=angle+i*Math.PI*2/count,x=Math.cos(a),z=Math.sin(a);
            directed(center.clone().add(x*radius,.2,z*radius),Particle.END_ROD,new Vector(-x,0,-z),speed);
        }
    }
    static void flash(Location at) {burst(at,Particle.FLASH,1,0);}
    static void whiteImpact(Location at) {
        burst(at,Particle.END_ROD,12,.65);dust(at,Color.WHITE,8,.5);flash(at);
    }
    static void ring(Location center, double radius, double height, Particle particle, Color color, int count, double angle) {
        ring(center,radius,height,particle,color,count,angle,1);
    }
    static void rotatingRing(Location center,double radius,double height,Particle particle,int count,double angle,double sign) {
        ring(center,radius,height,particle,null,count,angle,sign);
    }
    private static void ring(Location center,double radius,double height,Particle particle,Color color,int count,double angle,double sign) {
        int points=Math.min(48,count*2);
        for(int i=0;i<points;i++) {
            double a=angle+i*Math.PI*2/points;
            Location at=center.clone().add(Math.cos(a)*radius,height,Math.sin(a)*radius);
            if(particle==Particle.DUST)emit(at,particle,1,.04,.2,.04,0,new Particle.DustOptions(color,.85f));
            else if(particle==Particle.FALLING_DUST)
                emit(at,particle,1,0,0,0,0,Material.SAND.createBlockData());
            Particle moving=particle==Particle.DUST?Particle.END_ROD:particle==Particle.FALLING_DUST?Particle.WAX_ON:particle;
            swirl(at,center.clone().add(0,height,0),moving,sign,.18);
        }
    }
    static void gather(Location center, Particle particle, int elapsed, int duration, int count) {
        double radius=.8+1.1*(1-Math.min(1,elapsed/(double)Math.max(1,duration)));
        gather(center,particle,count*2,radius,.14);
    }
    static void gather(Location center,Particle particle,int count,double radius,double speed) {
        for(int i=0;i<count;i++) {
            Vector outward=sphereDirection(i,count);
            Location from=center.clone().add(outward.clone().multiply(radius));
            directed(from,particle,outward.multiply(-1),speed);
        }
    }
    static Color color(String name) {
        return switch(name) {
            case "purple" -> PURPLE; case "gold" -> GOLD; case "pink" -> PINK; case "crimson" -> CRIMSON;
            case "cyan" -> Color.AQUA; case "orange" -> Color.fromRGB(255,128,0);
            case "red" -> Color.RED; case "blue" -> Color.BLUE; case "green" -> Color.LIME;
            case "yellow" -> Color.YELLOW; default -> Color.WHITE;
        };
    }
    /** 線分が通過するブロックを順に調べる。高速移動・斜め移動でも壁を飛び越さない。 */
    static Location blocking(Location from, Location to) {
        Vector delta=to.toVector().subtract(from.toVector());
        double[] origin={from.getX(),from.getY(),from.getZ()}, d={delta.getX(),delta.getY(),delta.getZ()};
        int[] cell={from.getBlockX(),from.getBlockY(),from.getBlockZ()}, sign=new int[3];
        double[] next=new double[3], increment=new double[3];
        for(int i=0;i<3;i++) {
            sign[i]=Double.compare(d[i],0);
            increment[i]=sign[i]==0?Double.POSITIVE_INFINITY:1/Math.abs(d[i]);
            next[i]=sign[i]==0?Double.POSITIVE_INFINITY:((sign[i]>0?cell[i]+1:cell[i])-origin[i])/d[i];
        }
        double along=0;
        while(along<=1) {
            if(cell[1]>=from.getWorld().getMinHeight() && cell[1]<from.getWorld().getMaxHeight()) {
                var block=from.getWorld().getBlockAt(cell[0],cell[1],cell[2]);
                if(block!=null && !block.isPassable())return from.clone().add(delta.clone().multiply(along));
            }
            double crossing=Math.min(next[0],Math.min(next[1],next[2]));
            if(!Double.isFinite(crossing) || crossing>1)break;
            for(int i=0;i<3;i++)if(next[i]<=crossing+1e-10) {cell[i]+=sign[i];next[i]+=increment[i];}
            along=crossing;
        }
        return null;
    }
}
