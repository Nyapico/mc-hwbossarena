package jp.chiikawa.hwbossarena.queen;

import java.util.*;
import jp.chiikawa.hwbossarena.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.util.Vector;

/** 月落としの予兆・落下・攻撃・帰還を単一の戦闘tickに所有させる。 */
final class QueenMoonfall implements org.bukkit.event.Listener {
    private static final String PREFIX="bosses.queen.gimmicks.moonfall.";
    private final HwBossArena plugin;
    private final QueenGimmicks owner;
    private final QueenDisplays fx=new QueenDisplays();
    private final List<Cube> cubes=new ArrayList<>();
    private final List<Star> stars=new ArrayList<>();
    private final Map<UUID,Integer> beamHitAt=new HashMap<>();
    private final Map<UUID,Integer> cubeHitAt=new HashMap<>();
    /** 11-08 結晶ごとの次に位置を送る年齢（作った tick は送らない。次の tick から sync ごと）。 */
    private final Map<String,Integer> cubeSyncAt=new HashMap<>();
    private Tuning tuning;
    private boolean used, active, landed, returning;
    private int started, fallAt, landAt, returnAt, endAt, cubeAt, volley, starAt, pulseAt, starId, spiralStart, spiralAt, spiralShot, spiralId;
    private double angle, direction, spiralAngle;
    private Location sky, floor, ground, attack, origin;
    /** 11-07 落ちた月の体力（女王の最大体力 × core-hp-ratio）。削り切ると帰る。時間では帰らない。 */
    private double coreMax, coreHp;
    private LivingEntity core;
    private org.bukkit.boss.BossBar coreBar;
    private record Star(String key, Location target, Location source, int launch, int impact) {}
    private record Cube(String key, Location start, Vector velocity, int born) {}
    QueenMoonfall(HwBossArena plugin,QueenGimmicks owner) {this.plugin=plugin;this.owner=owner;}
    boolean active() {return active;}
    int startedTick() {return started;}
    Location origin() {return active && origin!=null?origin.clone():null;}
    private double n(String key) {return tuning.d(PREFIX+key);}
    private int ticks(String key) {return Math.max(1,(int)Math.round(n(key)*20));}
    boolean threshold(double health) {
        return !used && health>0 && health<owner.queen().getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue()
                *plugin.tuning().d(PREFIX+"threshold");
    }
    void start(int now) {
        if(used || active)return;
        used=true;tuning=plugin.tuning();
        sky=owner.moonOrigin();ground=owner.arenaFloor();
        attack=ground.clone().add(0,1.0,0);
        floor=ground.clone().add(0,tuning.d("bosses.queen.gimmicks.moon.diameter")/2+n("floor-clearance"),0);
        origin=sky.clone();started=now;fallAt=now+ticks("warning-seconds");landAt=fallAt+ticks("fall-seconds");
        returnAt=Integer.MAX_VALUE;endAt=Integer.MAX_VALUE;   // 11-07 落ちた月を削り切るまで帰らない
        starAt=landAt+(int)n("star-rain.interval-ticks");pulseAt=landAt+(int)n("pulse.interval-ticks");starId=0;
        spiralStart=spiralAt=landAt;spiralShot=spiralId=0;spiralAngle=Math.random()*Math.PI*2;
        cubeAt=landAt+ticks("cube-interval-seconds");volley=0;angle=Math.random()*Math.PI*2;direction=Math.random()<.5?-1:1;
        owner.interruptForMoonfall();
        active=true;
        if(!owner.moon.up())owner.moon.restoreForMoonfall();
        owner.fireVariable("hw_moonfall",1);owner.fireVariable("hw_gimmick",1);owner.fireVariable("hw_big",1);
        owner.fireVariable("hw_stun",1);
        owner.queen().setAI(false);owner.queen().setTarget(null);
        for(Player p:owner.areaPlayers()) {
            p.sendTitle("§5§l月が落ちる！","",5,ticks("warning-seconds"),5);
            p.playSound(sky,Sound.ENTITY_ENDER_DRAGON_GROWL,3,.6f);
        }
        owner.sound("moonfall", false);
        owner.fireLog("Moonfall","start|tick="+now+"|landTick="+landAt+"|returnTick="+returnAt+"|endTick="+endAt);
    }
    void tick(int now) {
        if(active)plugin.withTuning(tuning,()->{tickRun(now);return null;});
    }
    private void tickRun(int now) {
        if(!active)return;
        // MMの古い解除タイマーより毎tickの専用ロックを優先する。
        owner.fireVariable("hw_stun",1);owner.fireVariable("hw_big",1);owner.fireVariable("hw_gimmick",1);
        owner.queen().setAI(false);owner.queen().setTarget(null);
        fx.tick(now);
        if(now>=endAt) {
            active=false;removeCore();coreMax=coreHp=0;fx.cleanup();cubes.clear();stars.clear();beamHitAt.clear();cubeHitAt.clear();cubeSyncAt.clear();origin=null;
            owner.resumeAfterMoonfall(now-started,ticks("stun-seconds"));
            owner.fireLog("MoonfallResult","returned|tick="+now+"|skyY="+sky.getY());
            return;
        }
        if(now<fallAt) {
            origin=sky.clone();
            if(now%4==0) {
                QueenParticles.dust(origin,QueenParticles.PURPLE,12,4);
                QueenParticles.gather(origin,Particle.SOUL_FIRE_FLAME,24,5,.3);
            }
        } else if(now<landAt) {
            double progress=(now-fallAt)/(double)(landAt-fallAt);
            origin=lerp(sky,floor,progress*progress);
            QueenParticles.trail(origin,Particle.SOUL_FIRE_FLAME,floor.toVector().subtract(sky.toVector()),4,.35);
        } else if(now<returnAt) {
            origin=floor.clone();
            if(!landed) {
                landed=true;
                owner.sound("moonfall", true);
                QueenParticles.shockwave(ground,Particle.DRAGON_BREATH,120,.95,.2);
                QueenParticles.shockwave(ground,Particle.END_ROD,120,.95,1.3);
                ground.getWorld().playSound(ground,Sound.ENTITY_GENERIC_EXPLODE,4,.5f);
                owner.fireLog("MoonfallImpact","tick="+now+"|centerY="+floor.getY()+"|attackY="+attack.getY());
                spawnCore(now);
            }
            // 11-07 何もしなくても core-decay-seconds で壊れるよう、毎秒 最大体力/秒数 ずつ減らす
            if(coreMax>0 && coreHp>0 && (now-landAt)%20==0 && now>landAt) {
                coreHp=Math.max(0,coreHp-coreMax/Math.max(1,n("core-decay-seconds")));
                if(coreBar!=null) {
                    coreBar.setProgress(Math.max(0,Math.min(1,coreHp/coreMax)));
                    int pct=(int)Math.round(coreShield(now)*100);
                    coreBar.setTitle(pct>0?"☾ 落ちた月（守り "+pct+"%）":"☾ 落ちた月");
                }
            }
            if(coreHp<=0 && coreMax>0) {
                returnAt=now;endAt=now+ticks("return-seconds");
                owner.fireLog("MoonfallCoreBroken","tick="+now+"|max="+coreMax);
                removeCore();
                for(Player p:owner.areaPlayers())p.sendTitle("§d月が砕けた！","§7月が空へ帰っていく",5,30,10);
            }
            if(core!=null && !core.isDead() && core.getLocation().distanceSquared(coreAt())>.01)core.teleport(coreAt());
            beams(now);
            if(now>=starAt) {spawnStars(now);starAt=now+Math.max(1,(int)n("star-rain.interval-ticks"));}
            tickStars(now);
            if(now>=pulseAt) {pulse(now);pulseAt=now+Math.max(1,(int)n("pulse.interval-ticks"));}
            if(now>=cubeAt) {spawnCubes(now);cubeAt=now+ticks("cube-interval-seconds");}
            spiral(now);
            tickCubes(now);
        } else {
            if(!returning) {
                returning=true;fx.cleanup();cubes.clear();stars.clear();beamHitAt.clear();cubeHitAt.clear();cubeSyncAt.clear();
                owner.fireLog("MoonfallReturn","tick="+now);
            }
            origin=lerp(floor,sky,(now-returnAt)/(double)(endAt-returnAt));
            QueenParticles.trail(origin,Particle.END_ROD,sky.toVector().subtract(floor.toVector()),4,.3);
        }
        owner.renderMoonfall(origin,now<fallAt && (now-started)/4%2==0,now>=landAt,
                now>=landAt?Math.toRadians(n("spin-deg-per-sec"))*(Math.min(now,returnAt)-landAt)/20:0);
    }
    private static Location lerp(Location a,Location b,double p) {
        return a.clone().add(b.toVector().subtract(a.toVector()).multiply(Math.clamp(p,0,1)));
    }
    /** モデルの長軸+X、根元が原点。8本とも一つの角度と方向を共有する。 */
    private void beams(int now) {
        double base=angle+direction*Math.toRadians(n("beam-deg-per-sec"))*(now-landAt)/20;
        int count=(int)n("beam-count");double length=n("beam-length");
        Location beamOrigin=ground.clone().add(0,.5,0);
        for(int i=0;i<count;i++) {
            double a=base+i*Math.PI*2/count;
            // 11-08 見た目は 2 tick ごと（補間 2 tick で滑らかに）。当たり判定は毎 tick のまま
            if((now-landAt)%4==0 || fx.get("beam/"+i)==null) {   // 11-08 4 tick ごと（補間 4）
                ItemDisplay bd=fx.put("beam/"+i,"hwq_beam_black",beamOrigin,length,n("beam-thickness"),n("beam-thickness"),a);
                if(bd!=null && bd.getInterpolationDuration()!=4)bd.setInterpolationDuration(4);
            }
        }
        double previous=angle+direction*Math.toRadians(n("beam-deg-per-sec"))*Math.max(0,now-landAt-1)/20;
        for(Player p:owner.areaPlayers()) {
            // 11-07 床の近くはジャンプで避けられる（床＋0.9 以上なら外す）。床＋beam-hit-above 以上の高い所（壁の出っ張り）は高さに関係なく当てる
            double rise=p.getY()-ground.getY();boolean high=rise>=n("beam-hit-above");
            if((rise>=.9 && !high) || now<beamHitAt.getOrDefault(p.getUniqueId(),Integer.MIN_VALUE))continue;
            double vertical=high?n("beam-hit-vertical"):n("beam-height")/2;
            for(int i=0;i<count;i++) {
                double offset=i*Math.PI*2/count;
                if(QueenCollisions.beam(p,beamOrigin,previous+offset,base+offset,length,n("beam-hit-radius"),vertical)) {
                    beamHitAt.put(p.getUniqueId(),now+(int)n("beam-hit-interval-ticks"));
                    owner.damageWithBonus(p,n("beam-damage"),"moonfall.beam.true-bonus",1);break;
                }
            }
        }
    }
    private void spawnCubes(int now) {
        int count=(int)n("cube-count");double base=Math.toRadians(volley*n("cube-angle-step"));
        for(int i=0;i<count;i++) {
            double a=base+i*Math.PI*2/count;
            String key="cube/"+volley+"/"+i;
            cubes.add(new Cube(key,attack.clone(),new Vector(Math.cos(a),0,Math.sin(a)).multiply(n("cube-speed")/20),now));
        }
        volley++;
    }
    /** 一回ごとに乱数角へ戻す。弾の移動・命中待ちは一斉撃ちと共有する。 */
    private void spiral(int now) {
        int burst=Math.max(1,(int)n("spiral.burst-ticks"));
        int rest=Math.max(0,(int)n("spiral.rest-ticks"));
        if(now>=spiralStart+burst) {
            spiralStart+=burst+rest;spiralAt=spiralStart;spiralShot=0;
            spiralAngle=Math.random()*Math.PI*2;
        }
        if(now<spiralAt || now<spiralStart || now>=spiralStart+burst)return;
        int arms=Math.max(1,(int)n("spiral.arms"));
        double base=spiralAngle+Math.toRadians(n("spiral.step-degrees"))*spiralShot;
        for(int i=0;i<arms;i++) {
            double a=base+i*Math.PI*2/arms;
            cubes.add(new Cube("spiral/"+(spiralId++),attack.clone(),
                    new Vector(Math.cos(a),0,Math.sin(a)).multiply(n("cube-speed")/20),now));
        }
        if(spiralShot==0)owner.fireLog("MoonfallSpiral","tick="+now+"|angle="+Math.toDegrees(spiralAngle)+"|arms="+arms);
        attack.getWorld().playSound(attack,Sound.BLOCK_AMETHYST_BLOCK_HIT,.25f,1.6f);
        spiralShot++;spiralAt=now+Math.max(1,(int)n("spiral.shot-interval-ticks"));
    }
    private void tickCubes(int now) {
        for(Iterator<Cube> it=cubes.iterator();it.hasNext();) {
            Cube c=it.next();int age=now-c.born;
            Location from=c.start.clone().add(c.velocity.clone().multiply(Math.max(0,age-1)));
            Location to=c.start.clone().add(c.velocity.clone().multiply(age));
            double max=n("cube-max-distance");
            if(age*c.velocity.length()>max)to=c.start.clone().add(c.velocity.clone().normalize().multiply(max));
            Location blocked=QueenParticles.blocking(from,to);
            QueenCollisions.Hit hit=QueenCollisions.first(from,blocked==null?to:blocked,owner.areaPlayers(),n("cube-hit-radius"));
            if(hit!=null) {
                UUID player=hit.player().getUniqueId();
                if(now>=cubeHitAt.getOrDefault(player,Integer.MIN_VALUE)) {
                    cubeHitAt.put(player,now+(int)n("cube-hit-cooldown-ticks"));
                    owner.erosionDamage(hit.player(),n("cube-damage"),"moonfall-crystal");
                }
                to=hit.at();
            }
            boolean remove=hit!=null || blocked!=null || age*c.velocity.length()>=max;
            if(remove) {fx.remove(c.key);cubeSyncAt.remove(c.key);it.remove();continue;}   // 11-08 消えるときの粒もやめた（重い）
            double scale=n("cube-scale");
            // 11-08 位置は毎 tick 送らない。sync tick ごとに「sync tick 後の位置」へ送り、間はクライアントが補間する（結晶は一直線に進む）。
            // 当たり判定は上の from/to で毎 tick サーバーが計算するので、見た目の送り方とは関係ない
            int sync=Math.max(1,(int)n("cube-sync-ticks"));
            ItemDisplay d=fx.get(c.key);
            if(d==null) {
                d=fx.put(c.key,"hwq_crystal_dark",to,scale,scale,scale,0);
                if(d!=null){d.setTeleportDuration(Math.min(59,sync));d.setGlowing(true);d.setGlowColorOverride(Color.fromRGB(160,80,255));}
                cubeSyncAt.put(c.key,age+1);
            } else if(age>=cubeSyncAt.getOrDefault(c.key,0)) {
                cubeSyncAt.put(c.key,age+sync);
                double speed=c.velocity.length(), maxAge=speed>0?max/speed:age;
                Location target=c.start.clone().add(c.velocity.clone().multiply(Math.min(age+sync,maxAge)));
                fx.put(c.key,"hwq_crystal_dark",target,scale,scale,scale,0);
            }
        }
    }
    private void spawnStars(int now) {
        var random=java.util.concurrent.ThreadLocalRandom.current();
        List<Player> players=owner.areaPlayers();
        int min=Math.max(1,(int)n("star-rain.count-min")),max=Math.max(min,(int)n("star-rain.count-max"));
        int count=random.nextInt(min,max+1);
        double inner=n("star-rain.distance-min"),outer=n("star-rain.distance-max");
        for(int i=0;i<count;i++) {
            double a=random.nextDouble()*Math.PI*2,r=Math.sqrt(inner*inner+random.nextDouble()*(outer*outer-inner*inner));
            Location target=ground.clone().add(Math.cos(a)*r,0,Math.sin(a)*r);
            if(i<count/2 && !players.isEmpty())for(int attempt=0;attempt<24;attempt++) {
                Player p=players.get(random.nextInt(players.size()));
                double pa=random.nextDouble()*Math.PI*2,pr=6*Math.sqrt(random.nextDouble());
                Location near=p.getLocation().add(Math.cos(pa)*pr,0,Math.sin(pa)*pr);
                double distance=Math.hypot(near.getX()-ground.getX(),near.getZ()-ground.getZ());
                if(distance>=inner && distance<=outer) {target=near;break;}
            }
            target=QueenDisplays.ground(target.clone().add(0,2,0));
            String key="star/"+(starId++);
            int launch=now+Math.max(1,(int)n("star-rain.warning-ticks"));
            stars.add(new Star(key,target,origin.clone(),launch,launch+10));
            fx.ring(key+"/ring","gold",target,n("star-rain.radius"));
        }
        owner.fireLog("MoonfallStarRain","tick="+now+"|count="+count);
    }
    private void tickStars(int now) {
        for(Iterator<Star> it=stars.iterator();it.hasNext();) {
            Star star=it.next();
            if(now<star.launch)continue;
            if(now>=star.impact) {
                for(Player p:owner.areaPlayers())if(Math.abs(p.getY()-star.target.getY())<=3
                        && Math.hypot(p.getX()-star.target.getX(),p.getZ()-star.target.getZ())<=n("star-rain.radius"))
                    owner.damage(p,n("star-rain.damage"));
                QueenParticles.sphere(star.target,Particle.WAX_ON,40,.5);
                QueenParticles.dust(star.target,QueenParticles.GOLD,8,.5);
                star.target.getWorld().playSound(star.target,Sound.ENTITY_FIREWORK_ROCKET_BLAST,1,1.2f);
                fx.clear(star.key+"/");it.remove();continue;
            }
            Vector velocity=star.target.toVector().subtract(star.source.toVector());
            Location at=lerp(star.source,star.target,(now-star.launch)/(double)(star.impact-star.launch));
            double scale=.8;
            ItemDisplay display=fx.put(star.key+"/model","hwq_star_gold",at,scale,scale,scale,0);
            if(velocity.lengthSquared()>1e-10) {
                Vector d=velocity.clone().normalize();double w=1+d.getX(),qy=-d.getZ(),qz=d.getY();
                double norm=Math.sqrt(w*w+qy*qy+qz*qz);
                if(norm<1e-5)QueenDisplays.pose(display,scale,scale,scale,0,1,0,0);
                else QueenDisplays.pose(display,scale,scale,scale,0,qy/norm,qz/norm,w/norm);
            }
            QueenParticles.trail(at,Particle.WAX_ON,velocity,2,.3);
            QueenParticles.dust(at,QueenParticles.GOLD,1,.1);
        }
    }
    private void pulse(int now) {
        QueenParticles.shockwave(origin,Particle.DRAGON_BREATH,120,1.1,0);
        QueenParticles.shockwave(origin,Particle.END_ROD,120,1.1,1.05);
        origin.getWorld().playSound(origin,Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE,4,.5f);
        double radius=n("pulse.radius");
        for(Player p:owner.areaPlayers())if(p.getLocation().distanceSquared(origin)<=radius*radius) {
            Vector away=p.getLocation().toVector().subtract(origin.toVector()).setY(0);
            if(away.lengthSquared()<1e-10)away=new Vector(1,0,0);
            away.normalize().multiply(n("pulse.knockback")).setY(n("pulse.knockback-y"));
            owner.damage(p,n("pulse.damage"));p.setVelocity(away);
        }
        owner.fireLog("MoonfallPulse","tick="+now);
    }
    /** XYZそれぞれのEuler角を同じ量進め、毎tick transformationを送る。 */
    static void spin(ItemDisplay d,double scale,double angle) {
        double s=Math.sin(angle/2),c=Math.cos(angle/2);
        QueenDisplays.pose(d,scale,scale,scale,s*c*c+c*s*s,c*s*c-s*c*s,c*c*s+s*s*c,c*c*c-s*s*s);
    }
    // 11-07 見た目（直径 8）に合わせて size=15（幅・高さ 7.8）。足元を下げて当たり判定の中心を落ちた月の中心へ。
    private Location coreAt() {return floor.clone().subtract(0,3.9,0);}
    private void spawnCore(int now) {
        double queenMax=owner.queen().getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
        coreMax=coreHp=queenMax*n("core-hp-ratio");
        if(!owner.simulatedFire()) {
            // MythicMob にしておくと、プレイヤーの杖の技（ismythicmob 条件）も当たる
            Slime slime;
            try {slime=(Slime)io.lumine.mythic.bukkit.MythicBukkit.inst().getAPIHelper().spawnMythicMob("HW_QueenMoon",coreAt());}
            catch(Exception e) {slime=ground.getWorld().spawn(coreAt(),Slime.class);}
            slime.setSize(15);
            slime.setAI(false);slime.setGravity(false);slime.setSilent(true);slime.setCollidable(false);slime.setPersistent(false);
            slime.setInvisible(true);slime.customName(null);slime.setRemoveWhenFarAway(false);slime.setMaximumNoDamageTicks(0);
            slime.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).setBaseValue(1024);slime.setHealth(1024);
            slime.addScoreboardTag("hwq_fx");slime.addScoreboardTag("hwq_moonfall_core");
            core=slime;
            coreBar=Bukkit.createBossBar("☾ 落ちた月",org.bukkit.boss.BarColor.PURPLE,org.bukkit.boss.BarStyle.SEGMENTED_10);
            for(Player p:owner.areaPlayers())coreBar.addPlayer(p);
            coreBar.setProgress(1);
        }
        owner.fireLog("MoonfallCore","max="+coreMax+"|tick="+now);
    }
    /** 0〜1。落ちた瞬間 1、core-shield-seconds で 0。 */
    private double coreShield(int now) {
        double span=Math.max(1,n("core-shield-seconds")*20);
        return Math.max(0,Math.min(1,1-(now-landAt)/span));
    }
    private void removeCore() {
        if(core!=null){core.remove();core=null;}
        if(coreBar!=null){coreBar.removeAll();coreBar=null;}
    }
    /** 落ちた月へのプレイヤーの攻撃を体力へ数える（実体のスライムは減らさない）。 */
    @org.bukkit.event.EventHandler(priority=org.bukkit.event.EventPriority.HIGH,ignoreCancelled=true)
    public void onCoreDamage(org.bukkit.event.entity.EntityDamageEvent event) {
        if(core==null || !event.getEntity().getUniqueId().equals(core.getUniqueId()))return;
        Player p=QueenMoonHealth.attacker(event);
        double dealt=event.getFinalDamage();
        event.setCancelled(true);
        if(p==null || !active || coreHp<=0 || !(dealt>0) || !Double.isFinite(dealt))return;
        // 11-07 落ちた直後は軽減 100%、core-shield-seconds かけて 0% までなだらかに下がる
        double shield=coreShield(Bukkit.getCurrentTick());
        double applied=Math.min(coreHp,dealt*(1-shield));
        if(!(applied>0))return;
        coreHp-=applied;
        if(coreBar!=null)coreBar.setProgress(Math.max(0,Math.min(1,coreHp/coreMax)));
        core.getWorld().playSound(core.getLocation().add(0,4,0),Sound.BLOCK_AMETHYST_BLOCK_HIT,1.5f,.7f);
        owner.fireLog("MoonfallCoreDamage","player="+p.getName()+"|damage="+applied+"|shield="+shield+"|health="+coreHp+"|max="+coreMax);
    }
    void cleanup() {removeCore();coreMax=coreHp=0;fx.cleanup();cubes.clear();stars.clear();beamHitAt.clear();cubeHitAt.clear();cubeSyncAt.clear();active=used=landed=returning=false;origin=null;tuning=null;}
}
