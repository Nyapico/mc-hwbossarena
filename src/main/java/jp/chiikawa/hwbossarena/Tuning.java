package jp.chiikawa.hwbossarena;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;

/** Validated, deeply immutable configuration. Construct completely before publishing. */
public final class Tuning {
    // Integer requirements follow the i() consumers, independent of YAML literal types.
    private static final Set<String> INTEGER_KEYS = Set.of(
            "common.fight.release-timeout-ms",
            "common.fight.wipe-delay-ticks",
            "common.fight.wipe-grace-ms",
            "common.ghost.extra-fragments",
            "common.ghost.max-fragments",
            "common.ghost.placement-attempts",
            "common.ghost.required-fragments",
            "common.ghost.resistance-amplifier",
            "common.ghost.resistance-ticks",
            "common.ghost.weakness-amplifier",
            "common.ghost.weakness-ticks",
            "common.revive.frame-ticks",
            "common.revive.frames",
            "common.revive.max-per-player",
            "common.revive.placement-attempts",
            "common.revive.players-tier2",
            "common.revive.players-tier3",
            "common.revive.players-tier4",
            "common.revive.required-stay-frames",
            "common.revive.resistance-amplifier",
            "common.revive.resistance-ticks",
            "config-version",
            "countdown.gui-timeout-ticks",
            "countdown.party-request-ticks",
            "countdown.seconds",
            "king.blast.charge-frames",
            "king.blast.frame-ticks",
            "king.chain.duration-ticks",
            "king.chain.frame-ticks",
            "king.chain.frames",
            "king.chain.hit-cooldown-frames",
            "king.chain.status-ms",
            "king.chainhit.cooldown-ms",
            "king.chainhit.jump-ticks",
            "king.chainhit.max-jumps",
            "king.drain.frame-ticks",
            "king.drain.frames",
            "king.drain.hit-interval-frames",
            "king.fissure.frame-ticks",
            "king.fissure.lines",
            "king.fissure.warning-frames",
            "king.ghostfire.frame-ticks",
            "king.ghostfire.frames",
            "king.ghostfire.glow-ticks",
            "king.ghostfire.pass-cooldown-frames",
            "king.ghostfire.return-cooldown-frames",
            "king.grab.frame-ticks",
            "king.grab.hold-frames",
            "king.laser.cycles",
            "king.laser.frame-ticks",
            "king.laser.frames",
            "king.laser.hit-cooldown-ms",
            "king.laser.line-attempts",
            "king.laser.lines",
            "king.laser.point-attempts",
            "king.laser.points",
            "king.laser.warning-frames",
            "king.lifefield.circles",
            "king.lifefield.floor-timeout-ms",
            "king.lifefield.frame-ticks",
            "king.lifefield.large-party-players",
            "king.lifefield.placement-attempts",
            "king.lifefield.warning-frames",
            "king.mark.frame-ticks",
            "king.mark.glow-ticks",
            "king.mark.player-divisor",
            "king.mark.status-ms",
            "king.mark.warning-frames",
            "king.meteor.count",
            "king.meteor.fall-frame-ticks",
            "king.meteor.fall-frames",
            "king.meteor.floor-search-min-y",
            "king.meteor.jump-amplifier",
            "king.meteor.jump-ticks",
            "king.meteor.placement-attempts",
            "king.meteor.spawn-height",
            "king.meteor.spawn-interval-ticks",
            "king.meteor.wave-interval-ticks",
            "king.meteor.wave-radius",
            "king.midnight.aftermath-darkness-ticks",
            "king.midnight.capacity",
            "king.midnight.darkness-ticks",
            "king.midnight.frame-ticks",
            "king.midnight.players-per-light",
            "king.midnight.scan-frames",
            "king.midnight.warning-ticks",
            "king.share.frame-ticks",
            "king.share.frames",
            "king.shelter.burn.hits",
            "king.shelter.burn.interval-ticks",
            "king.shelter.wall.edge-max",
            "king.shelter.wall.edge-min",
            "king.shelter.wall.fallback-edge",
            "king.shelter.wall.height",
            "king.shelter.walls",
            "king.shield.frame-ticks",
            "king.shield.frames",
            "king.souls.flying-count",
            "king.souls.frame-ticks",
            "king.souls.frames",
            "king.souls.ground-count",
            "king.souls.placement-attempts",
            "king.swap.count",
            "king.swap.interval-ticks",
            "king.turret.aim-tag-ticks",
            "king.turret.max-count",
            "king.turret.per-cast",
            "king.turret.placement-attempts",
            "king.uplift.explode-delay-ticks",
            "king.uplift.launch-delay-ticks",
            "king.uplift.nofall-ticks",
            "bosses.queen.gimmicks.moon.orb.count",
            "bosses.queen.gimmicks.moon.orb.max-alive",
            "bosses.queen.gimmicks.moon.lance.count",
            "bosses.queen.gimmicks.moon.lance.launch-gap-ticks",
            "bosses.queen.gimmicks.moon.lance.slow-amplifier",
            "bosses.queen.gimmicks.moon.lance.slow-refresh-ticks",
            "bosses.queen.gimmicks.moon.meteor.count",
            "bosses.queen.gimmicks.moon.blackhole.max-alive",
            "bosses.queen.gimmicks.curse.max-stacks",
            "bosses.queen.gimmicks.moonfall.beam-hit-interval-ticks",
            "bosses.queen.gimmicks.moonfall.cube-hit-cooldown-ticks",
            "bosses.queen.gimmicks.moonfall.beam-count",
            "bosses.queen.gimmicks.moonfall.cube-count",
            "bosses.queen.gimmicks.moonfall.spiral.burst-ticks",
            "bosses.queen.gimmicks.moonfall.spiral.shot-interval-ticks",
            "bosses.queen.gimmicks.moonfall.spiral.arms",
            "bosses.queen.gimmicks.moonfall.spiral.rest-ticks",
            "bosses.queen.gimmicks.pillar.count",
            "bosses.queen.gimmicks.pillar.hit-interval-ticks",
            "bosses.queen.gimmicks.shadow.count",
            "bosses.queen.gimmicks.thread.hit-interval-ticks",
            "queen.cast.ticks"
    );
    private static boolean integerKey(String key) {
        return INTEGER_KEYS.contains(key) || key.startsWith("king.autopick.wait-ticks.")
                || key.matches("bosses\\.queen\\.gimmicks\\.moon\\.(rain|dark)\\.max-targets");
    }
    private final Map<String,Object> values;
    private final Map<String,BossDef> bosses;
    private final List<String> warnings;
    private Tuning(Map<String,Object> values, Map<String,BossDef> bosses, List<String> warnings) {
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        this.bosses = Map.copyOf(bosses); this.warnings = List.copyOf(warnings);
    }
    public static Tuning load(File file, InputStream defaults) throws Exception {
        return parse(Files.readString(file.toPath()), new String(defaults.readAllBytes(), StandardCharsets.UTF_8));
    }
    public static Tuning parse(String text, String defaults) throws Exception {
        YamlConfiguration base = new YamlConfiguration(), user = new YamlConfiguration();
        base.loadFromString(defaults); user.loadFromString(text);
        // Backwards-compatible spelling from 0.1.0. New spelling wins if both exist.
        if (user.contains("countdown-seconds") && !user.contains("countdown.seconds")) user.set("countdown.seconds",user.get("countdown-seconds"));
        if (user.contains("king.shelter-walls") && !user.contains("king.shelter.walls")) user.set("king.shelter.walls",user.get("king.shelter-walls"));
        List<String> warnings = new ArrayList<>();
        Map<String,Object> values = new LinkedHashMap<>();
        for (String key : user.getKeys(true)) {
            if (key.equals("countdown-seconds") || key.equals("king.shelter-walls")) continue;
            if (key.startsWith("bosses.queen.gimmicks.erosion.sources.")) continue;
            if (!base.contains(key)) warnings.add("未知のキー: " + key + " (行 " + line(text,key) + ")");
            else if (base.isConfigurationSection(key) && !user.isConfigurationSection(key)) fail(text,key,"節（mapping）が必要です");
        }
        for (String key : base.getKeys(true)) {
            if (key.startsWith("bosses.queen.gimmicks.erosion.sources.")) continue;
            Object expected = base.get(key);
            if (expected instanceof ConfigurationSection) continue;
            Object value = user.contains(key) ? user.get(key) : expected;
            if (expected instanceof Number) {
                if (!(value instanceof Number v) || !Double.isFinite(v.doubleValue())) fail(text,key,"有限の数値が必要です");
                double d = ((Number)value).doubleValue();
                if (d < 0 || d > 100_000_000) fail(text,key,"0〜100000000の範囲が必要です");
                if ((key.endsWith("moon.hp-ratio") && (d <= 0 || d > 1))
                        || (key.endsWith("moon.respawn-seconds") && (d < 5 || d > 86400)))
                    fail(text,key,"月の体力比は0超〜1、復活秒数は5〜86400が必要です");
                if (integerKey(key)) {
                    if (d != Math.rint(d) || d > Integer.MAX_VALUE) fail(text,key,"整数が必要です");
                    value = (int)d;
                } else value = d;
                if ((key.contains("interval") || key.endsWith("period-seconds") || key.endsWith("step") || key.endsWith("points")
                        || key.endsWith("count") || key.endsWith("beams") || key.endsWith("show-repeats") || key.endsWith("render-interval-ticks")
                        || key.endsWith("divisor") || key.endsWith("frames") || key.endsWith("cycles")) && d <= 0) fail(text,key,"0より大きい値が必要です");
            } else if (expected instanceof Boolean) {
                if (!(value instanceof Boolean)) fail(text,key,"true/falseが必要です");
            } else if (expected instanceof String) {
                if (!(value instanceof String s) || s.isBlank()) fail(text,key,"空でない文字列が必要です");
            } else if (expected instanceof List<?> list) {
                if (!(value instanceof List<?>)) fail(text,key,"リストが必要です");
                List<?> supplied = (List<?>)value;
                if (!list.isEmpty() && list.getFirst() instanceof Number) {
                    List<Double> nums = new ArrayList<>();
                    for (Object e : supplied) {
                        if (!(e instanceof Number v) || !Double.isFinite(v.doubleValue())) fail(text,key,"有限の数値のリストが必要です");
                        nums.add(((Number)e).doubleValue());
                    }
                    value = List.copyOf(nums);
                } else {
                    if (supplied.stream().anyMatch(e -> !(e instanceof String))) fail(text,key,"文字列のリストが必要です");
                    value = List.copyOf(supplied);
                }
            }
            values.put(key,value);
        }
        // sources is a complete allowlist; omitted entries must not merge back from defaults.
        String sourcesKey = "bosses.queen.gimmicks.erosion.sources";
        var sources = (user.contains(sourcesKey) ? user : base).getConfigurationSection(sourcesKey);
        if (sources == null) fail(text, sourcesKey, "節（mapping）が必要です");
        Set<String> sourceNames = Set.of("eye", "moonfall-crystal", "orb-white", "orb-red", "orb-cyan",
                "orb-yellow", "orb-purple", "sand-orb", "lance", "meteor", "dark", "rain", "staff", "lance-crawler");
        for (String source : sources.getKeys(false)) {
            String key = sourcesKey + "." + source;
            if (!sourceNames.contains(source)) fail(text, key, "未対応の攻撃名です");
            Object value = sources.get(source);
            if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())
                    || number.doubleValue() < 0 || number.doubleValue() > 100_000_000
                    || number.doubleValue() != Math.rint(number.doubleValue()))
                fail(text, key, "0〜100000000の整数が必要です");
            values.put(key, ((Number)value).intValue());
        }
        String rangesKey = "bosses.queen.gimmicks.thread.ranges";
        List<?> ranges = (List<?>)values.get(rangesKey);
        if (ranges == null || ranges.isEmpty()) fail(text,rangesKey,"空でない距離幅の配列が必要です");
        for (Object range : ranges) {
            String[] pair = range.toString().split("-", -1);
            try {
                if (pair.length != 2) throw new IllegalArgumentException();
                double min = Double.parseDouble(pair[0]), max = Double.parseDouble(pair[1]);
                if (!Double.isFinite(min) || !Double.isFinite(max) || min < 0 || max <= min || max > 100000000) throw new IllegalArgumentException();
            } catch (IllegalArgumentException ex) { fail(text,rangesKey,"各幅は 8-15 のような有限の最小値-最大値が必要です"); }
        }
        if (!Objects.equals(values.get("config-version"),1)) fail(text,"config-version","対応する版は1です");
        for (String id : List.of("king","queen")) {
            for (String suffix : List.of("phases", "shelter.thresholds")) {
                String key=id+"."+suffix;
                if (!values.containsKey(key)) continue;
                List<Double> numbers = doubles(values,key);
                if (suffix.equals("phases") && numbers.size()!=2) fail(text,key,"第2・第3段階の2値が必要です");
                double previous=1;
                for(double d:numbers) {if(d<=0 || d>=previous) fail(text,key,"0〜1の間を降順で指定してください"); previous=d;}
            }
            String key=id+".hp.by-players";
            List<Double> hp=doubles(values,key);
            if(hp.isEmpty() || hp.stream().anyMatch(d -> d<=0 || d>1_000_000)) fail(text,key,"空でない正の体力表（上限1000000）が必要です");
        }
        if (((Number)values.get("arena.radius")).doubleValue()<=0) fail(text,"arena.radius","正の値が必要です");
        int walls=((Number)values.get("king.shelter.walls")).intValue();
        if(walls<1 || walls>2) fail(text,"king.shelter.walls","1または2です");
        for(String key:values.keySet()) {
            if(key.endsWith(".min-radius")) {
                String max=key.substring(0,key.length()-10)+"max-radius";
                if(values.containsKey(max) && ((Number)values.get(key)).doubleValue()>=((Number)values.get(max)).doubleValue()) fail(text,key,"max-radiusより小さい値が必要です");
            }
        }
        for(var entry:values.entrySet()) {
            if(!(entry.getValue() instanceof Number n))continue;
            String key=entry.getKey();double d=n.doubleValue();
            boolean positive=key.endsWith("-seconds") || key.endsWith("-ticks") || key.endsWith(".ticks")
                    || key.endsWith(".capacity") || key.endsWith(".lines") || key.endsWith(".beams")
                    || key.endsWith(".max-stacks") || key.endsWith(".max-targets") || key.endsWith(".players-per-light") || key.endsWith(".radius")
                    || key.endsWith(".orbit-radius-min") || key.endsWith(".orbit-radius-max") || key.endsWith(".spawn-radius") || key.endsWith(".slow-radius") || key.endsWith(".stuck-hp") || key.endsWith(".turn-rate")
                    || key.endsWith(".pull-radius") || key.endsWith(".absorb-radius") || key.endsWith(".hp") || key.endsWith(".max-alive") || key.endsWith(".band")
                    || key.endsWith(".speed-per-tick") || key.endsWith(".model-length") || key.endsWith(".length") || key.endsWith(".diameter") || key.endsWith(".scale") || key.endsWith(".speed") || key.endsWith(".max-distance") || key.endsWith(".ghost-speedup-ratio");
            if(positive && d<=0 && !key.equals("common.revive.ghost-speedup-ratio") && !key.equals("bosses.queen.gimmicks.moonfall.spiral.rest-ticks"))fail(text,key,"0より大きい値が必要です");
            if((key.endsWith("-ratio") || key.endsWith(".turn-rate") || key.endsWith(".bend") || key.startsWith("common.true-damage-reduction.")) && d>1)fail(text,key,"割合は0〜1です");
            if(key.endsWith(".half-angle") && d>180)fail(text,key,"角度は0〜180度です");
            if((key.endsWith(".count") || key.endsWith("-count") || key.endsWith(".lines") || key.endsWith(".beams") || key.endsWith("-points")) && d>4096)fail(text,key,"個数は4096以下です");
        }
        double spiralArms=((Number)values.get("bosses.queen.gimmicks.moonfall.spiral.arms")).doubleValue();
        if(spiralArms<1 || spiralArms>4096)fail(text,"bosses.queen.gimmicks.moonfall.spiral.arms","1〜4096が必要です");
        for(String suffix:List.of("threshold","beam-length","beam-hit-radius","beam-height","beam-thickness","cube-speed","cube-max-distance","cube-scale")) {
            String key="bosses.queen.gimmicks.moonfall."+suffix;
            double value=((Number)values.get(key)).doubleValue();
            if(value<=0 || (suffix.equals("threshold") && value>=1))fail(text,key,"正の値（thresholdは1未満）が必要です");
        }
        if(((Number)values.get("common.revive.ghost-speedup-ratio")).doubleValue()>=1)fail(text,"common.revive.ghost-speedup-ratio","1未満が必要です");
        ordered(text,values,"king.shelter.wall.edge-min","king.shelter.wall.edge-max");
        ordered(text,values,"king.shelter.wall.second-angle-min","king.shelter.wall.second-angle-max");
        ordered(text,values,"bosses.queen.gimmicks.moon.orb.orbit-radius-min","bosses.queen.gimmicks.moon.orb.orbit-radius-max");
        ordered(text,values,"bosses.queen.gimmicks.moon.orb.release-min-seconds","bosses.queen.gimmicks.moon.orb.release-max-seconds");
        String orbPrefix="bosses.queen.gimmicks.moon.orb.";
        if(((Number)values.get(orbPrefix+"max-alive")).intValue()<1 || ((Number)values.get(orbPrefix+"max-alive")).intValue()>4096)
            fail(text,orbPrefix+"max-alive","1〜4096が必要です");
        for(String skill:List.of("orb","lance"))if(((Number)values.get("bosses.queen.gimmicks.moon."+skill+".count")).intValue()<1)
            fail(text,"bosses.queen.gimmicks.moon."+skill+".count","1以上が必要です");
        if(((Number)values.get(orbPrefix+"release-min-seconds")).doubleValue()<((Number)values.get(orbPrefix+"appear-seconds")).doubleValue())
            fail(text,orbPrefix+"release-min-seconds","出現が完了してから離脱する値が必要です");
        ordered(text,values,"bosses.queen.gimmicks.moon.blackhole.height-min","bosses.queen.gimmicks.moon.blackhole.height-max");
        ordered(text,values,"king.laser.min-height","king.laser.max-height");
        ordered(text,values,"king.laser.min-length","king.laser.max-length");
        if(((Number)values.get("king.shelter.wall.edge-offset")).doubleValue()>=((Number)values.get("king.shelter.wall.edge-min")).doubleValue())fail(text,"king.shelter.wall.edge-offset","edge-minより小さい値が必要です");
        double sum=values.entrySet().stream().filter(e->e.getKey().startsWith("king.autopick.weights.")).mapToDouble(e->((Number)e.getValue()).doubleValue()).sum();
        if(sum<=0) fail(text,"king.autopick.weights","少なくとも1つの重みを正にしてください");
        Map<String,BossDef> bosses=new LinkedHashMap<>();
        for(String id:base.getConfigurationSection("bosses").getKeys(false)) {
            String p="bosses."+id+".";
            try {
                String mob=(String)values.get(p+"mob");
                @SuppressWarnings("unchecked") List<String> cleanup=(List<String>)values.get(p+"cleanup");
                if(!mob.matches("[A-Za-z0-9_-]+") || cleanup.stream().anyMatch(s->!s.matches("[A-Za-z0-9_-]+\\*?"))) fail(text,p+"mob","mobまたはcleanupの名前が不正です");
                bosses.put(id,new BossDef(id,mob,(String)values.get(p+"name"),(String)values.get(p+"short"),EntityType.valueOf((String)values.get(p+"entity")),doubles(values,p+"center"),cleanup));
            } catch(IllegalArgumentException e) {fail(text,p+"center",e.getMessage());}
        }
        return new Tuning(values,bosses,warnings);
    }
    private static void ordered(String text,Map<String,Object> values,String min,String max) {
        if(((Number)values.get(min)).doubleValue()>((Number)values.get(max)).doubleValue())fail(text,min,max+"以下が必要です");
    }
    @SuppressWarnings("unchecked") private static List<Double> doubles(Map<String,Object> m,String p) {return (List<Double>)m.get(p);}
    private static void fail(String text,String path,String message) {throw new IllegalArgumentException(path+" (行 "+line(text,path)+"): "+message);}
    private static int line(String text,String path) {
        Deque<String> names=new ArrayDeque<>(); Deque<Integer> indents=new ArrayDeque<>();
        String[] lines=text.split("\n"); int nearest=1;
        for(int i=0;i<lines.length;i++) {
            var m=java.util.regex.Pattern.compile("^( *)([\\w-]+):.*").matcher(lines[i]); if(!m.matches()) continue;
            int indent=m.group(1).length();
            while(!indents.isEmpty() && indents.peekLast()>=indent) {indents.removeLast();names.removeLast();}
            names.addLast(m.group(2));indents.addLast(indent);
            String found=String.join(".",names);
            if(path.equals(found)) return i+1;
            if(path.startsWith(found+".")) nearest=i+1;
        }
        return nearest;
    }
    public Object get(String path) {
        if(values.containsKey(path)) return values.get(path);
        Map<String,Object> m=map(path);return m.isEmpty()?null:m;
    }
    public double d(String path) {return ((Number)Objects.requireNonNull(values.get(path),path)).doubleValue();}
    public int i(String path) {return ((Number)Objects.requireNonNull(values.get(path),path)).intValue();}
    public String s(String path) {return (String)values.get(path);}
    public List<Double> dl(String path) {return doubles(values,path);}
    public Map<String,Object> map(String path) {
        Map<String,Object> m=new LinkedHashMap<>();String prefix=path+".";
        values.forEach((k,v)->{if(k.startsWith(prefix))m.put(k.substring(prefix.length()),v);});return Collections.unmodifiableMap(m);
    }
    public Map<String,BossDef> bosses() {return bosses;}
    public List<String> warnings() {return warnings;}
    public Tuning retainBosses(Tuning old) {
        Map<String,Object> kept = new LinkedHashMap<>(values);
        Map<String,BossDef> definitions = new LinkedHashMap<>(bosses);
        boolean changed = false;
        for (String id : bosses.keySet()) {
            for (String field : List.of("mob", "entity", "cleanup", "center")) {
                String key = "bosses." + id + "." + field;
                changed |= !Objects.equals(values.get(key), old.values.get(key));
                kept.put(key, old.values.get(key));
            }
            BossDef next = bosses.get(id), previous = old.bosses.get(id);
            definitions.put(id, new BossDef(id, previous.mob(), next.name(), next.shortName(), previous.entity(), previous.center(), previous.cleanup()));
        }
        List<String> notices = new ArrayList<>(warnings);
        if (changed) notices.add("戦闘中のため bosses は据え置き");
        return new Tuning(kept, definitions, notices);
    }
    public static String display(Object value) {
        if (value instanceof Number n) return java.math.BigDecimal.valueOf(n.doubleValue()).stripTrailingZeros().toPlainString();
        if (value instanceof List<?> list) return list.stream().map(Tuning::display).collect(java.util.stream.Collectors.joining(", ", "[", "]"));
        if (value instanceof Map<?,?> map) return map.entrySet().stream().map(e -> e.getKey()+"="+display(e.getValue())).collect(java.util.stream.Collectors.joining(", ", "{", "}"));
        return String.valueOf(value);
    }
    public int changes(Tuning old) {return (int)values.keySet().stream().filter(k->!Objects.equals(values.get(k),old.values.get(k))).count();}
}
