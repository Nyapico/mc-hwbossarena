package jp.chiikawa.hwbossarena;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.lang.reflect.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import jp.chiikawa.hwbossarena.king.AutoPick;

/** Real parsing/reload and real KingContext waits, using the deterministic scheduler fixture. */
public final class TuningChecks {
    private static int checks;
    private static String defaults;
    private static void check(boolean ok,String why) {checks++;if(!ok)throw new AssertionError(why);}
    private static void reject(String text,String path) throws Exception {
        try {Tuning.parse(text,defaults);throw new AssertionError("accepted "+path);}
        catch(IllegalArgumentException e) {check(e.getMessage().contains(path) && e.getMessage().contains("行"),"path and line: "+path);}
    }
    public static void run(HwBossArena plugin) throws Exception {
        defaults=Files.readString(Path.of("src/main/resources/config.yml"));
        Tuning base=Tuning.parse("",defaults);
        check(Boolean.TRUE.equals(base.get("bosses.king.selectable")) && Boolean.TRUE.equals(base.get("bosses.queen.selectable")),"bell selectable defaults");
        check(Boolean.FALSE.equals(Tuning.parse("bosses:\n  queen:\n    selectable: false\n",defaults).get("bosses.queen.selectable")),"bell selectable false");
        reject("bosses:\n  king:\n    selectable: invalid\n","bosses.king.selectable");
        String erosion="bosses.queen.gimmicks.erosion.";
        check(base.i(erosion+"max-stacks")==100 && base.map(erosion+"sources").equals(Map.of("eye",3,"meteor",3,"rain",2,"staff",2,"moonfall-crystal",2,"orb-purple",3,"lance-crawler",3)),"erosion defaults: six default sources");
        String sourcesYaml="bosses:\n  queen:\n    gimmicks:\n      erosion:\n        sources: ";
        check(Tuning.parse(sourcesYaml+"{orb-white: 2}\n",defaults).map(erosion+"sources").equals(Map.of("orb-white",2)),"sources replaces defaults and accepts opt-in count");
        check(Tuning.parse(sourcesYaml+"{}\n",defaults).map(erosion+"sources").isEmpty(),"empty sources disables erosion");
        reject(sourcesYaml+"{eye: -1}\n",erosion+"sources.eye");
        reject(sourcesYaml+"{eye: 1.5}\n",erosion+"sources.eye");
        for(String key:List.of("king.shelter.charge-seconds","arena.radius","king.shelter.wall.edge-offset","king.shelter.wall.second-angle-min","king.shelter.wall.second-angle-max","bosses.queen.gimmicks.counter-ring.damage","bosses.queen.gimmicks.counter-ring.radius","bosses.queen.gimmicks.curse.decay-delay-seconds")) {
            YamlConfiguration yaml=new YamlConfiguration();yaml.set(key,base.d(key)+.125);
            check(Tuning.parse(yaml.saveToString(),defaults).d(key)==base.d(key)+.125,"fraction accepted for double consumer "+key);
        }
        for(String key:List.of("king.shelter.burn.interval-ticks","king.shelter.burn.hits","king.shelter.walls","king.blast.charge-frames","common.fight.wipe-grace-ms","countdown.seconds","king.autopick.wait-ticks.Blast","bosses.queen.gimmicks.moon.rain.max-targets")) {
            YamlConfiguration yaml=new YamlConfiguration();yaml.set(key,base.d(key)+.125);reject(yaml.saveToString(),key);
        }
        check(Tuning.display(List.of(9d,1.25,120d,.002)).equals("[9, 1.25, 120, 0.002]"),"numeric lists display whole numbers without decimals");
        check(base.dl("king.hp.by-players").size()==60 && base.dl("king.hp.by-players").subList(0,2).equals(List.of(7566d,9672d)),"live HP table (1.2x +3000 then 1.3x, 11-09)");
        // 11-09 両方 1.3 倍（四捨五入）。元の関係 queen = round((king - 1000) x 0.96) を 1.3 倍前の値で確かめる
        check(base.dl("queen.hp.by-players").size()==60 && base.dl("queen.hp.by-players").subList(0,2).equals(List.of(7218d,9644d)), "queen HP table x1.3 then x1.2 (11-09)");
        // 11-12 熟練補正：上位半分（切り上げ）の平均と既定値
        check(Math.abs(Veteran.topHalfAverage(List.of(17,17,16,16,15,13))-50/3.0)<1e-9, "veteran top-half average of six");
        check(Veteran.topHalfAverage(List.of(5))==5 && Veteran.topHalfAverage(List.of(0,0,0,20))==10 && Veteran.topHalfAverage(List.of())==0, "veteran top-half edge cases");
        check(base.d("queen.veteran.neutral-kills")==5 && base.d("queen.veteran.hp-max")==.18 && base.d("queen.veteran.damage-max")==.09 && base.d("queen.veteran.true-max")==.6 && base.d("queen.veteran.summon-max")==1 && base.d("queen.veteran.weak-hp-max")==.25 && base.d("queen.veteran.weak-damage-max")==.15 && base.d("queen.veteran.weak-summon-below")==2.5 && base.d("queen.veteran.weak-summon")==1, "veteran defaults (11-13)");
        check(base.i("king.shelter.walls")==1 && base.i("king.shelter.charge-seconds")==9 && base.dl("king.shelter.thresholds").equals(List.of(.7,.4,.1)),"live shelter defaults");
        check(base.d("bosses.queen.gimmicks.clock.damage")==9.6 && base.d("bosses.queen.gimmicks.curse.damage-per-stack")==.03,"queen A defaults");
        check(base.d("bosses.queen.gimmicks.moon.height")==18 && base.d("bosses.queen.gimmicks.moon.diameter")==8 && base.d("bosses.queen.gimmicks.moon.rotation-seconds")==60,"moon display defaults");
        check(base.d("bosses.queen.gimmicks.moon.rain.interval-seconds")==4 && base.i("bosses.queen.gimmicks.moon.rain.max-targets")==2 && base.d("bosses.queen.gimmicks.moon.rain.damage")==9.6,"moon rain defaults");
        check(base.d("bosses.queen.gimmicks.moon.rain.warning-seconds")==1.2 && base.d("bosses.queen.gimmicks.moon.rain.radius")==2 && base.d("bosses.queen.gimmicks.moon.rain.beam-seconds")==.4,"moon rain timing and geometry");
        check(base.d("bosses.queen.gimmicks.moon.dark.interval-seconds")==3 && base.i("bosses.queen.gimmicks.moon.dark.max-targets")==1 && base.d("bosses.queen.gimmicks.moon.dark.damage")==9.4,"moon dark defaults");
        check(base.d("bosses.queen.gimmicks.moon.dark.speed")==12 && base.d("bosses.queen.gimmicks.moon.dark.scale")==.6 && base.d("bosses.queen.gimmicks.moon.dark.lifetime-seconds")==6 && base.d("bosses.queen.gimmicks.moon.dark.turn-ratio")==.08 && base.d("bosses.queen.gimmicks.moon.dark.hit-radius")==.6,"moon dark flight defaults");
        try {base.dl("king.phases").set(0,.9);throw new AssertionError("mutable list");}catch(UnsupportedOperationException expected){checks++;}
        try {base.map("king.autopick.weights").put("Share",999);throw new AssertionError("mutable map");}catch(UnsupportedOperationException expected){checks++;}
        check(!Tuning.parse("king:\n  sheltr: 1\n",defaults).warnings().isEmpty(),"unknown keys warn");
        reject("king:\n  shelter:\n    charge-seconds: nope\n","king.shelter.charge-seconds");
        reject("king:\n  phases: [0.3, 0.7]\n","king.phases");
        reject("king:\n  hp:\n    by-players: []\n","king.hp.by-players");
        reject("king:\n  shelter:\n    walls: 0\n","king.shelter.walls");
        reject("bosses:\n  queen:\n    gimmicks:\n      clock:\n        hit-interval-seconds: 0\n","bosses.queen.gimmicks.clock.hit-interval-seconds");
        reject("bosses:\n  queen:\n    gimmicks:\n      moon:\n        rain:\n          interval-seconds: 0\n","bosses.queen.gimmicks.moon.rain.interval-seconds");
        reject("bosses:\n  queen:\n    gimmicks:\n      moon:\n        dark:\n          max-targets: 0\n","bosses.queen.gimmicks.moon.dark.max-targets");
        reject("bosses:\n  queen:\n    gimmicks:\n      moon:\n        rain:\n          damage: invalid\n","bosses.queen.gimmicks.moon.rain.damage");
        YamlConfiguration zero=new YamlConfiguration();base.map("king.autopick.weights").keySet().forEach(k->zero.set("king.autopick.weights."+k,0));
        reject(zero.saveToString(),"king.autopick.weights");
        reject("queen:\n  mark: []\n","queen.mark");
        var single=new LinkedHashMap<String,Object>();single.put("Share",0);single.put("Blast",1);single.put("Mark",0);
        for(double p:List.of(0d,.1,.5,.999999))check("Blast".equals(AutoPick.choose(single,p)),"single positive weight");
        Tuning alias=Tuning.parse("countdown-seconds: 12\nking:\n  shelter-walls: 2\n",defaults);
        check(alias.i("countdown.seconds")==12 && alias.i("king.shelter.walls")==2,"legacy aliases");
        @SuppressWarnings("unchecked") AtomicReference<Tuning> ref=(AtomicReference<Tuning>)field(HwBossArena.class,plugin,"tuning");
        Tuning saved=ref.get();Object folder=field(JavaPlugin.class,plugin,"dataFolder");
        Path temp=Files.createTempDirectory("hwboss-tuning-check-");
        Object arenaState=field(ArenaController.class,plugin.controller(),"state");
        try {
            write(ArenaController.class,plugin.controller(),"state",ArenaState.IDLE);
            write(JavaPlugin.class,plugin,"dataFolder",temp.toFile());
            Files.writeString(temp.resolve("config.yml"),"king:\n  shelter:\n    charge-seconds: 3\n    thresholds: [0.95]\nbosses:\n  queen:\n    name: 再読込の女王\n    center: [1, 65, 2]\n    cleanup: [HW_NightQueen]\n    gimmicks:\n      curse:\n        damage-per-stack: 0.06\n      clock:\n        damage: 12.0\n      moon:\n        height: 22\n        rain:\n          interval-seconds: 2\n          damage: 15\n        dark:\n          interval-seconds: 1.5\n          damage: 17\n");
            check(plugin.reloadTuning()>0,"real reload returns changed count");
            Tuning before=plugin.tuning();
            check(before.i("king.shelter.charge-seconds")==3 && before.dl("king.shelter.thresholds").equals(List.of(.95)),"real reload applies shelter");
            check(plugin.boss("queen").name().equals("再読込の女王") && plugin.boss("queen").center().equals(List.of(1d,65d,2d)),"boss definitions republished with tuning");
            check(before.d("bosses.queen.gimmicks.clock.damage")==12 && before.d("bosses.queen.gimmicks.curse.damage-per-stack")==.06,"queen reload applies both settings");
            check(before.d("bosses.queen.gimmicks.moon.height")==22 && before.d("bosses.queen.gimmicks.moon.rain.interval-seconds")==2 && before.d("bosses.queen.gimmicks.moon.rain.damage")==15 && before.d("bosses.queen.gimmicks.moon.dark.interval-seconds")==1.5 && before.d("bosses.queen.gimmicks.moon.dark.damage")==17,"real reload publishes moon display and both magic settings");
            check(plugin.reloadTuning()==0,"unchanged reload count zero");
            String initial=Files.readString(temp.resolve("config.yml"));
            for(ArenaState state:List.of(ArenaState.FIGHT,ArenaState.COUNTDOWN)) {
                write(ArenaController.class,plugin.controller(),"state",state);
                Files.writeString(temp.resolve("config.yml"),"bosses:\n  queen:\n    mob: HW_Changed\n    entity: ZOMBIE\n    center: [9, 70, 9]\n    cleanup: [HW_Changed]\n    gimmicks:\n      clock:\n        damage: 13.25\nking:\n  shelter:\n    charge-seconds: 2.25\n");
                check(plugin.reloadTuning()>=0,"partial reload accepted during "+state);
                check(plugin.boss("queen").mob().equals(before.bosses().get("queen").mob()) && plugin.boss("queen").entity()==before.bosses().get("queen").entity() && plugin.boss("queen").center().equals(before.bosses().get("queen").center()) && plugin.boss("queen").cleanup().equals(before.bosses().get("queen").cleanup()),"lifecycle fields held during "+state);
                check(plugin.tuning().d("bosses.queen.gimmicks.clock.damage")==13.25 && plugin.tuning().d("king.shelter.charge-seconds")==2.25,"other values applied during "+state);
                check(plugin.tuning().warnings().contains("戦闘中のため bosses は据え置き"),"partial reload notice "+state);
            }
            write(ArenaController.class,plugin.controller(),"state",ArenaState.IDLE);
            Files.writeString(temp.resolve("config.yml"),initial);plugin.reloadTuning();
            // A scheduled skill keeps both the immediate and recursively scheduled reads.
            Class<?> type=Class.forName("jp.chiikawa.hwbossarena.king.KingContext");
            Constructor<?> ctor=type.getDeclaredConstructor(HwBossArena.class);ctor.setAccessible(true);Object context=ctor.newInstance(plugin);
            Method during=type.getDeclaredMethod("during",Supplier.class),later=type.getDeclaredMethod("later",long.class,Runnable.class);
            during.setAccessible(true);later.setAccessible(true);List<Double> observed=new ArrayList<>();
            during.invoke(context,(Supplier<Object>)()-> {
                try {later.invoke(context,1L,(Runnable)()-> {
                    observed.add(plugin.tuning().d("king.shelter.charge-seconds"));
                    try {later.invoke(context,1L,(Runnable)()->observed.add(plugin.tuning().d("king.shelter.charge-seconds")));}
                    catch(Exception e){throw new RuntimeException(e);}
                });}catch(Exception e){throw new RuntimeException(e);}return null;
            });
            Files.writeString(temp.resolve("config.yml"),"king:\n  shelter:\n    charge-seconds: 1\n");plugin.reloadTuning();
            Method advance=CompatibilityChecks.class.getDeclaredMethod("advance",long.class);advance.setAccessible(true);advance.invoke(null,2L);
            check(observed.equals(List.of(3d,3d)) && plugin.tuning().i("king.shelter.charge-seconds")==1,"in-flight recursive skill holds snapshot across reload");
            Tuning good=plugin.tuning();
            Files.writeString(temp.resolve("config.yml"),"king:\n  shelter:\n    charge-seconds: bad\n");
            try {plugin.reloadTuning();throw new AssertionError("bad reload accepted");}
            catch(IllegalArgumentException e){check(e.getMessage().contains("行 3"),"bad type reports exact line");}
            check(ref.get()==good,"failed reload preserves whole published snapshot");
            Files.writeString(temp.resolve("config.yml"),"king: [\n");
            try {plugin.reloadTuning();throw new AssertionError("invalid yaml accepted");}
            catch(org.bukkit.configuration.InvalidConfigurationException e){check(e.getMessage().contains("line"),"YAML syntax reports location");}
            check(ref.get()==good,"syntax failure preserves snapshot");
            var admin=new jp.chiikawa.hwbossarena.commands.AdminCommands(plugin);
            List<String> messages=new ArrayList<>();
            org.bukkit.command.CommandSender sender=(org.bukkit.command.CommandSender)Proxy.newProxyInstance(TuningChecks.class.getClassLoader(),new Class[]{org.bukkit.command.CommandSender.class},(p,m,args)-> {
                if(m.getName().equals("hasPermission"))return true;
                if(m.getName().equals("sendMessage")) {messages.add(Arrays.toString(args));return null;}
                if(m.getReturnType()==boolean.class)return false;return null;
            });
            check(admin.onCommand(sender,null,"hwbossarena",new String[]{"get","king.shelter.charge-seconds"}) && !messages.isEmpty(),"admin get exposes published value");
            admin.onCommand(sender,null,"hwbossarena",new String[]{"reload"});
            check(ref.get()==good && messages.getLast().contains("以前の設定を継続"),"admin reload rejects invalid file without swapping");
        } finally {write(ArenaController.class,plugin.controller(),"state",arenaState);ref.set(saved);write(JavaPlugin.class,plugin,"dataFolder",folder);Files.deleteIfExists(temp.resolve("config.yml"));Files.deleteIfExists(temp);}
        System.out.println("PASS: Tuning/reload/validation/old snapshot/HP/weighted selection "+checks+" checks");
    }
    private static Object field(Class<?> type,Object owner,String name)throws Exception {Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    private static void write(Class<?> type,Object owner,String name,Object value)throws Exception {Field f=type.getDeclaredField(name);f.setAccessible(true);f.set(owner,value);}
}
