package jp.chiikawa.hwbossarena.queen;

import jp.chiikawa.hwbossarena.HwBossArena;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.potion.*;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Vector3f;
import org.joml.Quaternionf;

/** tickと接触位置を制御し、実装の状態遷移/失敗/回収を検査。ネット接続・サーバー起動なし。 */
public final class QueenGimmickChecks {
    static HwBossArena plugin;
    private static Runnable nextTick;
    static QueenGimmicks run;
    static final Map<String,Integer> vars = new HashMap<>();
    static final List<Player> players = new ArrayList<>();
    static final List<Fx> effects = new ArrayList<>();
    static World world;
    static Location bossAt;
    private static double hp;
    private static boolean ai, invulnerable;
    private static int checks;
    static final class Fx {
        org.bukkit.inventory.ItemStack item;
        net.kyori.adventure.text.Component text;
        double entityHealth=90;
        Location at; boolean removed; int transforms; final UUID id = UUID.randomUUID();
        final Set<String> tags = new HashSet<>(); final Entity entity;
        Transformation transform = new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(1), new Quaternionf());
        Fx(Location loc, Class<?> type) {
            at = loc.clone();
            entity = (Entity) proxy(type, (name, args) -> switch (name) {
                case "text" -> {if(args!=null && args.length>0){text=(net.kyori.adventure.text.Component)args[0];yield null;}yield text;}
                case "getHealth" -> entityHealth;
                case "setHealth" -> {entityHealth=(double)args[0];yield null;}
                case "getAttribute" -> proxy(org.bukkit.attribute.AttributeInstance.class,(n,a)->(n.equals("getValue")||n.equals("getBaseValue"))?90d:null);
                case "getUniqueId" -> id;
                case "getWorld" -> world;
                case "getLocation" -> at.clone();
                case "getTransformation" -> transform;
                case "setTransformation" -> {transform=(Transformation)args[0];transforms++;yield null;}
                case "getItemStack" -> item;
                case "setItemStack" -> {item=(org.bukkit.inventory.ItemStack)args[0];yield null;}
                case "getScoreboardTags" -> tags;
                case "addScoreboardTag" -> tags.add((String) args[0]);
                case "isValid" -> !removed;
                case "teleport" -> { at = ((Location) args[0]).clone(); yield true; }
                case "remove" -> { removed = true; yield null; }
                default -> null;
            });
            effects.add(this);
        }
    }
    static final class Person {
        final UUID id = UUID.randomUUID(); final Player p;
        Location at; double baseHealth = 500, health = 500; GameMode mode = GameMode.SURVIVAL;
        boolean online = true, dead; Entity damageSource; Vector velocity; DoubleUnaryOperator damageTransform; final List<Double> hits = new ArrayList<>();
        final Map<PotionEffectType,PotionEffect> potions = new HashMap<>();
        final Map<NamespacedKey,org.bukkit.attribute.AttributeModifier> modifiers = new HashMap<>();
        final org.bukkit.attribute.AttributeInstance maxHealth = (org.bukkit.attribute.AttributeInstance) proxy(org.bukkit.attribute.AttributeInstance.class,(n,args)->switch(n) {
            case "getValue" -> baseHealth * modifiers.values().stream().mapToDouble(m->1+m.getAmount()).reduce(1d,(a,b)->a*b);
            case "getBaseValue" -> baseHealth;
            case "getModifier" -> modifiers.get(args[0]);
            case "removeModifier" -> modifiers.remove(args[0]);
            case "addTransientModifier" -> {var m=(org.bukkit.attribute.AttributeModifier)args[0];modifiers.put(m.getKey(),m);yield null;}
            case "addModifier" -> throw new AssertionError("erosion must be transient");
            default -> null;
        });
        Person(double x, double z) {
            at = new Location(world,x,65,z);
            p = (Player) proxy(Player.class,(name,args)->switch(name) {
                case "getUniqueId" -> id;
                case "getName" -> "GimmickTester";
                case "getWorld" -> world;
                case "getLocation" -> at.clone();
                case "getEyeLocation" -> at.clone().add(0,1.6,0);
                case "getBoundingBox" -> new BoundingBox(at.getX()-.3,at.getY(),at.getZ()-.3,at.getX()+.3,at.getY()+1.8,at.getZ()+.3);
                case "getX" -> at.getX(); case "getY" -> at.getY(); case "getZ" -> at.getZ();
                case "getHealth" -> health;
                case "getAttribute" -> maxHealth;
                case "setHealth" -> {health=(double)args[0];yield null;}
                case "getGameMode" -> mode;
                case "isOnline" -> online; case "isDead" -> dead;
                case "setVelocity" -> {velocity=((Vector)args[0]).clone();yield null;}
                case "getScoreboardTags" -> Set.of();
                case "damage" -> {damageSource=args.length>1?(Entity)args[1]:null;double amount=(double)args[0];hits.add(damageTransform==null?amount:damageTransform.applyAsDouble(amount));yield null;}
                case "getPotionEffect" -> potions.get(args[0]);
                case "removePotionEffect" -> {potions.remove(args[0]);yield null;}
                case "addPotionEffect" -> {var effect=(PotionEffect)args[0];potions.put(effect.getType(),effect);yield true;}
                default -> null;
            }); players.add(p);
        }
    }
    public static void run(HwBossArena owner, Runnable advance) throws Exception {
        plugin=owner;nextTick=advance;
        rules();
        world=(World)proxy(World.class,(name,args)->switch(name) {
            case "getName" -> "arena"; case "getPlayers" -> players;
            case "spawn" -> new Fx((Location)args[0],(Class<?>)args[1]).entity;
            default -> null;
        });
        QueenDisplayChecks.run((World)proxy(World.class,(name,args)->name.equals("spawn")?QueenDisplayChecks.spawn((Location)args[0],(Class<?>)args[1]):null));
        bossAt=new Location(world,.5,65,-85.5);
        UUID id=UUID.randomUUID(); hp=900;ai=true;
        var attribute=proxy(org.bukkit.attribute.AttributeInstance.class,(name,args)->name.equals("getValue")?1000d:null);
        Mob boss=(Mob)proxy(Mob.class,(name,args)->switch(name) {
            case "getUniqueId" -> id; case "getWorld" -> world; case "getLocation" -> bossAt.clone();
            case "getBoundingBox" -> new BoundingBox(bossAt.getX()-.3,bossAt.getY(),bossAt.getZ()-.3,bossAt.getX()+.3,bossAt.getY()+1.8,bossAt.getZ()+.3);
            case "getHealth" -> hp; case "setHealth" -> {hp=(double)args[0];yield null;}
            case "getAttribute" -> attribute; case "isValid" -> true;
            case "hasAI" -> ai;case "setAI" -> {ai=(boolean)args[0];yield null;}
            case "isInvulnerable" -> invulnerable;case "setInvulnerable" -> {invulnerable=(boolean)args[0];yield null;}
            case "teleport" -> {bossAt=((Location)args[0]).clone();yield true;}
            default -> null;
        });
        plugin.controller().selectBoss(plugin.boss("queen"));plugin.fight().start(id);
        reset(boss);
        check(live("hwq_moon_sphere_full")==1,"moon display appears at fight start");
        Person a=new Person(.5,-75.5), b=new Person(10.5,-85.5);
        int erosionAt=now();
        run.erosion.add(a.p, 4);
        check(a.maxHealth.getValue()==496 && a.health==496 && run.erosion.originalMax(a.p)==500,"erosion four levels = -4 max HP/clamp/original maximum");
        advance(100);int secondAt=now();run.erosion.add(a.p, 3);check(a.maxHealth.getValue()==493,"second hit adds its own levels");
        run.erosion.tick(erosionAt+299);check(a.maxHealth.getValue()==493,"first hit lasts fifteen seconds");
        run.erosion.tick(erosionAt+300);check(a.maxHealth.getValue()==497,"first hit expires alone");
        run.erosion.tick(secondAt+299);check(a.maxHealth.getValue()==497,"second hit keeps its own timer");
        run.erosion.tick(secondAt+300);check(a.maxHealth.getValue()==500 && a.modifiers.isEmpty(),"last hit expiry removes modifier");
        run.erosion.add(a.p, 1000);check(a.maxHealth.getValue()==400,"erosion caps at max-stacks levels");
        run.erosion.clearAll();check(a.maxHealth.getValue()==500 && a.health==400,"clearing restores max without healing");
        for(double base : new double[]{10,20,25}) {
            a.baseHealth=base;a.health=base;run.erosion.add(a.p,100);
            check(Math.abs(a.maxHealth.getValue()-Math.min(base,20))<1e-9,"erosion health floor and original health below floor");run.erosion.clearAll();
        }
        a.baseHealth=500;a.health=500;
        advance(20);check(hp==900,"full moon heal is 0 by default (11-06)");
        run.command("moon",boss);check(run.multiplier(true)==1.5&&run.multiplier(false)==1,"new moon multipliers");
        double before=hp;advance(20);check(live("hwq_moon_sphere_new")==1&&live("hwq_moon_sphere_full")==0,"moon swaps sphere model every tick");check(hp==before,"new moon does not heal");
        advance(580);check(run.multiplier(false)==.75,"moon switches after 600 ticks");
        reset(boss);run.command("phase3",boss);run.command("phase3",boss);
        check(((Deque<?>)get("pending")).size()==2,"phase skip queues each shield exactly once");
        check((int)get("colorAt")-(int)get("starAt")==700,"star and color deadlines offset 35 seconds");
        reset(boss);run.command("sand",boss);check(run.big(),"sand owns big lock");
        // 輪から離脱した人は足止めされず、観戦も数えない。
        a.at.add(20,0,0);b.mode=GameMode.SPECTATOR;advance(60);
        check(live("hwq_ring_white")==0,"sand warnings disappear at impact");
        check(((Map<?,?>)get("frozen")).isEmpty()&&!run.big(),"sand escape and spectator exclusion");
        b.mode=GameMode.SURVIVAL;a.at=new Location(world,.5,65,-75.5);
        run.command("sand",boss);call("tickSand",new Class<?>[]{int.class},now()+60);
        check(((Map<?,?>)get("frozen")).size()==2,"sand freezes each victim only once");
        var move=new org.bukkit.event.player.PlayerMoveEvent(a.p,a.at,a.at.clone().add(1,1,1));
        run.onMove(move);check(move.getTo().distanceSquared(a.at)==0,"sand prevents movement and jump");
        run.cleanup();check(a.potions.isEmpty()&&b.potions.isEmpty(),"sand restores owned slow on cleanup");
        // 中心は欠片の出現範囲外。待機者によるランダムな先取りを防ぐ。
        reset(boss);a.at=bossAt.clone();b.at=bossAt.clone();run.command("shard",boss);
        check(live("hwq_shard")==3&&live("hwq_barrier")==1,"custom shards and barrier appear");
        check(invulnerable&&run.shielded()&&!ai,"shard enters invulnerable rooted shield");
        @SuppressWarnings("unchecked") List<Object> shards=(List<Object>)get("shards");
        for(int i=0;i<shards.size();i++) {
            Location at=(Location)shardField(shards.get(i),"floor");
            check(inAnnulus(at,20,50),"shard radius 20..50");
            for(int j=i+1;j<shards.size();j++)check(at.distance((Location)shardField(shards.get(j),"floor"))>=15,"shard spacing >=15");
        }
        for(Object shard:new ArrayList<>(shards)) {
            Field f=shard.getClass().getDeclaredField("floor");f.setAccessible(true);
            a.at=((Location)f.get(shard)).clone().subtract(0,.6,0);advance(1);
            check(shardField(shard,"carrier")==a.p&&hasShardSlow(a),"shard carrier slowness II: a="+a.at+", b="+b.at+", carriers="+shardCarriers(shards,a,b));
            a.at=bossAt.clone();advance(1);
        }
        check(!run.shielded()&&!invulnerable&&!ai&&Math.abs(run.multiplier(false)-.975)<.00001,"three deliveries grant multiplicative vulnerability and stun");
        advance(100);check(ai&&vars.getOrDefault("hw_stun",0)==0,"shard stun ends after five seconds");
        advance(60);check(run.multiplier(false)==.75,"vulnerability ends after eight seconds");
        reset(boss);run.command("shard",boss);double playerBefore=a.health;before=hp;
        call("finishShards",new Class<?>[]{boolean.class},false);
        check(a.health==playerBefore-125&&hp==before+10&&ai&&!invulnerable,"shield failure true damage and maxHP heal");
        reset(boss);run.command("shard",boss);Object shard=((List<?>)get("shards")).get(0);
        Field floor=shard.getClass().getDeclaredField("floor");floor.setAccessible(true);
        a.at=((Location)floor.get(shard)).clone().subtract(0,.6,0);advance(1);a.mode=GameMode.SPECTATOR;advance(1);
        Field carrier=shard.getClass().getDeclaredField("carrier");carrier.setAccessible(true);
        check(carrier.get(shard)==null&&a.potions.isEmpty(),"spectator drops carried shard and removes slow");a.mode=GameMode.SURVIVAL;
        // 先取り・競合・同tickでの持ち替えを、配置の乱数に頼らず再現する。
        reset(boss);a.at=bossAt.clone();b.at=bossAt.clone();run.command("shard",boss);
        List<?> contested=(List<?>)get("shards");shard=contested.get(0);
        b.at=((Location)shardField(shard,"floor")).clone().subtract(0,.6,0);advance(1);
        check(shardField(shard,"carrier")==b.p&&hasShardSlow(b)&&a.potions.isEmpty(),"first player owns shard and slowness");
        a.at=b.at.clone();advance(1);
        check(shardField(shard,"carrier")==b.p&&hasShardSlow(b)&&a.potions.isEmpty(),"occupied shard cannot be stolen");
        b.mode=GameMode.SPECTATOR;advance(1);
        check(shardField(shard,"carrier")==a.p&&hasShardSlow(a)&&b.potions.isEmpty(),"same-tick drop and pickup transfers slowness to new carrier");
        a.at=((Location)shardField(contested.get(1),"floor")).clone().subtract(0,.6,0);advance(1);
        check(shardField(contested.get(1),"carrier")==null&&hasShardSlow(a),"one shard per player");
        run.cleanup();check(a.potions.isEmpty()&&b.potions.isEmpty(),"contested shard cleanup restores both players");
        b.mode=GameMode.SURVIVAL;b.at=bossAt.clone();
        reset(boss);a.at=bossAt.clone().add(10,0,0);run.command("clock",boss);
        advance(1);check(live("hwq_beam")==3,"clock creates three displays");
        int updates=effects.stream().mapToInt(f->f.transforms).sum();advance(1);
        check(effects.stream().mapToInt(f->f.transforms).sum()-updates>=3,"clock transforms update every tick");
        set("clockAngle",0d);set("clockDirection",1d);a.hits.clear();advance(37);
        check(a.hits.isEmpty()&&!run.big(),"clock warning harmless and normal skills allowed");advance(1);
        check(a.hits.equals(List.of(9.6d*1.8)),"clock activates after exactly two seconds");
        run.command("color",boss);check((int)get("colorEnd")==0,"clock excludes other major gimmicks");
        advance(240);check(vars.getOrDefault("hw_clock",0)==0,"clock ends after twelve seconds");
        reset(boss);a.at=bossAt.clone();b.at=bossAt.clone();run.command("star",boss);
        @SuppressWarnings("unchecked") List<ItemDisplay> stars=(List<ItemDisplay>)get("stars");
        for(ItemDisplay star:stars)check(inAnnulus(star.getLocation(),15,45),"star radius 15..45");
        for(int i=0;i<stars.size();i++)for(int j=i+1;j<stars.size();j++)check(stars.get(i).getLocation().distance(stars.get(j).getLocation())>=12,"star spacing >=12");
        // 200tick目は既に判定対象。履歴は予告前に消し、同じ星の上で保持する。
        a.at=stars.get(1).getLocation().subtract(0,.6,0);a.hits.clear();advance(199);
        check(live("hwq_star_gold")==1&&live("hwq_star")==4&&live("hwq_ring_gold")==1&&live("hwq_ring_white")==4,"one highlighted star and matching floor ring; previous stars reset white");
        check((int)get("starProgress")==0&&a.hits.isEmpty(),"star shows sequence twice before accepting steps");
        advance(1);check(a.hits.equals(List.of(12d*1.8)),"wrong star hurts on first active tick exactly at 200");
        advance(1);advance(1);
        check(a.hits.equals(List.of(12d*1.8)),"wrong star hurts once until reentry: hits="+a.hits+", progress="+get("starProgress")+", inside="+get("starInside")+", a="+a.at+", b="+b.at+", stars="+stars.stream().map(Entity::getLocation).toList());
        a.at=bossAt.clone();advance(1);a.at=stars.get(1).getLocation().subtract(0,.6,0);advance(1);
        check(a.hits.equals(List.of(12d*1.8,12d*1.8))&&(int)get("starProgress")==0,"wrong star hurts again only after reentry");
        for(ItemDisplay star:new ArrayList<>(stars)) {a.at=star.getLocation().subtract(0,.6,0);advance(1);}
        check((int)get("starEnd")==0&&!run.big()&&!ai,"star success grants stun and clears displays");
        reset(boss);a.at=bossAt.clone();b.at=bossAt.clone();run.command("star",boss);playerBefore=a.health;advance(500);
        check(a.health==playerBefore-150,"star timeout true damage");
        reset(boss);run.command("color",boss);
        advance(1);
        check(live("hwq_beam")==4&&live("hwq_sector_red")==1&&live("hwq_sector_blue")==1&&live("hwq_sector_green")==1&&live("hwq_sector_yellow")==1,"four sectors and four boundaries");
        @SuppressWarnings("unchecked") Map<UUID,Integer> assigned=(Map<UUID,Integer>)get("colors");
        check(!Objects.equals(assigned.get(a.id),assigned.get(b.id)),"two players receive distinct colors");
        double angle=(double)get("colorRotation")+(assigned.get(a.id)+.5)*Math.PI/2;
        a.at=bossAt.clone().add(10*Math.cos(angle),0,10*Math.sin(angle));b.at=bossAt.clone();
        playerBefore=a.health;double bBefore=b.health;advance(159);
        check(a.health==playerBefore&&b.health==bBefore-175&&ai,"color safe sector succeeds and center fails after eight seconds");
        reset(boss);a.at=bossAt.clone().add(1,0,0);
        Fx display=new Fx(bossAt.clone().add(0,2,0),ItemDisplay.class), hitbox=new Fx(display.at,Interaction.class);
        Class<?> orbType=Class.forName(QueenGimmicks.class.getName()+"$ReturnOrb");Constructor<?> ctor=orbType.getDeclaredConstructors()[0];ctor.setAccessible(true);
        Object orb=ctor.newInstance(a.p,display.entity,hitbox.entity,now()+160,new Vector(1,0,0));set("returning",orb);
        var attack=new io.papermc.paper.event.player.PrePlayerAttackEntityEvent(a.p,hitbox.entity,false);run.onAttack(attack);
        check(live("hwq_orb_gold")==1,"reflected orb changes to gold model");
        Field reflected=orbType.getDeclaredField("reflected");reflected.setAccessible(true);check(reflected.getBoolean(orb),"Interaction attack reflects even willAttack=false");
        before=hp;advance(1);check(hp==before-30&&!ai&&display.removed&&hitbox.removed,"returned orb bypasses multipliers, deals maxHP 3 percent and stuns");
        advance(60);check(ai,"return stun lasts three seconds");
        reset(boss);run.command("color",boss);run.cleanup();
        check(ai&&!run.big()&&!run.shielded()&&effects.stream().allMatch(f->f.removed),"cleanup restores AI and removes all owned entities");
        reloadChecks(boss,a,b);
        QueenCounterChecks.run(plugin,boss,()->reset(boss),QueenGimmickChecks::advance,()->run,a,b,vars,QueenGimmickChecks::live);
        QueenMoonChecks.run(plugin,boss,a,b);
        QueenMoonHealthChecks.run(plugin,boss,a,b);
        QueenMoonFireChecks.run(plugin,boss,a,b);
        run.cleanup();
        plugin.fight().release();plugin.controller().reset();players.clear();
        System.out.println("PASS: queen gimmicks "+checks+" checks (moon/sand/shard/clock/return/star/color/phase/cleanup)");
    }
    @SuppressWarnings("unchecked")
    private static void reloadChecks(Mob boss,Person a,Person b) throws Exception {
        Field f=HwBossArena.class.getDeclaredField("tuning");f.setAccessible(true);
        var ref=(java.util.concurrent.atomic.AtomicReference<jp.chiikawa.hwbossarena.Tuning>)f.get(plugin);
        var saved=ref.get();
        String defaults=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/config.yml"));
        var changed=jp.chiikawa.hwbossarena.Tuning.parse("bosses:\n  queen:\n    gimmicks:\n      clock:\n        damage: 19.2\n      curse:\n        damage-per-stack: 0.06\n      counter-ring:\n        damage: 28.0\n",defaults).retainBosses(saved);
        try {
            reset(boss);a.at=bossAt.clone().add(10,0,0);b.at=bossAt.clone().add(50,0,0);a.hits.clear();
            run.command("clock",boss);set("clockAngle",0d);set("clockDirection",1d);
            ref.set(changed);advance(40);
            check(a.hits.equals(List.of(9.6d*1.8)),"clock in flight keeps old damage after reload");
            reset(boss);a.at=bossAt.clone().add(10,0,0);a.hits.clear();
            run.command("clock",boss);set("clockAngle",0d);set("clockDirection",1d);advance(40);
            check(a.hits.equals(List.of(19.2d*1.8)),"next clock uses reloaded damage");
            reset(boss);run.curse(a.p,false);
            check(Math.abs(run.incoming(a.p,10)-16)<1e-9,"existing curse scales with reloaded per-stack multiplier");
            ref.set(saved);
            check(Math.abs(run.incoming(a.p,10)-13)<1e-9,"curse multiplier changes without resetting stacks");
            reset(boss);a.at=bossAt.clone().add(2,0,0);a.hits.clear();run.command("ring",boss);
            ref.set(changed);advance(16);
            check(a.hits.equals(List.of(14d*1.8)),"counter warning keeps old impact damage across reload");
        } finally {run.cleanup();ref.set(saved);reset(boss);a.hits.clear();b.hits.clear();}
    }
    static long live(String model) {return effects.stream().filter(f->!f.removed&&f.item!=null&&NamespacedKey.fromString("halloween:"+model).equals(f.item.getItemMeta().getItemModel())).count();}
    private static boolean hasShardSlow(Person person) {PotionEffect effect=person.potions.get(PotionEffectType.SLOWNESS);return effect!=null&&effect.getAmplifier()==1;}
    private static boolean inAnnulus(Location at,double min,double max) {double radius=Math.hypot(at.getX()-bossAt.getX(),at.getZ()-bossAt.getZ());return radius>=min&&radius<=max;}
    private static Object shardField(Object shard,String name)throws Exception {Field f=shard.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(shard);}
    private static String shardCarriers(List<Object> shards,Person a,Person b)throws Exception {
        List<String> result=new ArrayList<>();
        for(Object shard:shards){Object p=shardField(shard,"carrier");result.add(p==a.p?"a":p==b.p?"b":"none");}
        return result.toString();
    }
    static void reset(Mob boss) {if(run!=null){run.cleanup();run.moonFire.shutdown();}for(Player player:players)player.setHealth(500);vars.clear();run=new QueenGimmicks(plugin,key->vars.getOrDefault(key,0),vars::put);run.start(boss);
        // 個々の技のHP検査から新しい常時灼けだけを隔離する。実機では通常どおり動く。
        try {Field f=QueenPressure.class.getDeclaredField("scorchAt");f.setAccessible(true);f.setInt(run.pressure,Integer.MAX_VALUE);}
        catch(ReflectiveOperationException e){throw new RuntimeException(e);}
    }
    static int now(){return Bukkit.getCurrentTick();}
    private static void advance(int ticks){for(int i=0;i<ticks;i++){try{set("moonMagicAt",Integer.MAX_VALUE);}catch(Exception e){throw new RuntimeException(e);}rawAdvance(1);}}
    static void rawAdvance(int ticks){for(int i=0;i<ticks;i++){nextTick.run();run.tick();}}
    static Object get(String name)throws Exception{Field f=QueenGimmicks.class.getDeclaredField(name);f.setAccessible(true);return f.get(run);}
    static void set(String name,Object value)throws Exception{Field f=QueenGimmicks.class.getDeclaredField(name);f.setAccessible(true);f.set(run,value);}
    static Object call(String name,Class<?>[] types,Object... args)throws Exception{Method m=QueenGimmicks.class.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(run,args);}
    private static void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    private static void rules(){
        check(QueenGimmickRules.inside(3,0,3)&&!QueenGimmickRules.inside(3.001,0,3),"inclusive sand radius");
        check(QueenGimmickRules.remaining(1,20)==1&&QueenGimmickRules.remaining(20,20)==0,"deadline seconds round up");
        check(QueenGimmickRules.beamDistance(-1,0,0,30)==1&&QueenGimmickRules.beamDistance(31,0,0,30)==1,"clock finite segment endpoints");
        check(QueenGimmickRules.colorSafe(4,0,0,0,4,30)&&QueenGimmickRules.colorSafe(30,0,0,0,4,30)&&!QueenGimmickRules.colorSafe(3.999,0,0,0,4,30),"color annulus boundaries");
        check(QueenGimmickRules.sector(0,-1,0)==3&&QueenGimmickRules.sector(1,0,Math.PI/2)==3,"rotated sectors wrap correctly");
        check(QueenGimmickRules.nextPeriod(70,70,211)==280,"late scheduler preserves periodic offset");
    }
    private static Object proxy(Class<?> type,BiFunction<String,Object[],Object> call){return Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(p,m,args)->{
        if(m.getName().equals("equals"))return p==args[0];if(m.getName().equals("hashCode"))return System.identityHashCode(p);
        if(m.getName().equals("toString"))return "gimmick-fake-"+type.getSimpleName();
        Object value=call.apply(m.getName(),args);if(value!=null||!m.getReturnType().isPrimitive())return value;
        if(m.getReturnType()==boolean.class)return false;if(m.getReturnType()==double.class)return 0d;if(m.getReturnType()==float.class)return 0f;if(m.getReturnType()==long.class)return 0L;return 0;
    });}
}
