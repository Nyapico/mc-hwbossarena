package jp.chiikawa.hwbossarena;

import java.util.*;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

/** API equivalents of the entity NBT commands used by the Halloween encounters. */
public final class EntityDataApi {
    private EntityDataApi() {}

    public static boolean execute(String command, VanillaExecutor.Context ctx) {
        Runnable apply;
        try {
            if (command.startsWith("data merge entity ")) {
                String rest = command.substring(18).trim();
                int split = rest.indexOf(' ');
                if (split < 0) return false;
                Map<String,Object> data = compound(new Snbt(rest.substring(split + 1)).parse());
                List<Entity> entities = ctx.select(rest.substring(0, split));
                if (entities.size() != 1) return true; // Vanilla requires a singular entity target.
                Entity entity = entities.get(0);
                List<Consumer<Entity>> actions = prepare(data, entity.getClass());
                apply = () -> actions.forEach(action -> action.accept(entity));
            } else if (command.startsWith("summon ")) {
                String[] args = command.substring(7).split("\\s+", 5);
                if (args.length == 2 || args.length == 3) return false;
                EntityType type = Registry.ENTITY_TYPE.get(key(args[0]));
                if (type == null || !type.isSpawnable() || type.getEntityClass() == null) return false;
                Location at = args.length >= 4 ? ctx.coordinates(args[1],args[2],args[3]) : ctx.location.clone();
                Map<String,Object> data = args.length == 5 ? compound(new Snbt(args[4]).parse()) : Map.of();
                List<Consumer<Entity>> actions = prepare(data, type.getEntityClass());
                // Validate the complete NBT before spawning, so unsupported fields use the quiet fallback intact.
                apply = () -> at.getWorld().spawn(at, type.getEntityClass(), org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.COMMAND, entity -> actions.forEach(action -> action.accept(entity)));
            } else return false;
        } catch (UnsupportedOperationException | IllegalArgumentException ex) {
            return false;
        }
        // API failures must never re-run a partially applied operation through vanilla.
        apply.run();
        return true;
    }

    private static List<Consumer<Entity>> prepare(Map<String,Object> data, Class<?> type) {
        List<Consumer<Entity>> actions = new ArrayList<>();
        for (var entry : data.entrySet()) {
            String k = entry.getKey(); Object value = entry.getValue();
            switch (k) {
                case "NoGravity" -> { boolean b=bool(value); actions.add(e -> e.setGravity(!b)); }
                case "Invulnerable" -> { boolean b=bool(value); actions.add(e -> e.setInvulnerable(b)); }
                case "Silent" -> { boolean b=bool(value); actions.add(e -> e.setSilent(b)); }
                case "Glowing" -> { boolean b=bool(value); actions.add(e -> e.setGlowing(b)); }
                case "Invisible" -> { boolean b=bool(value); actions.add(e -> e.setInvisible(b)); }
                case "CustomNameVisible" -> { boolean b=bool(value); actions.add(e -> e.setCustomNameVisible(b)); }
                case "CustomName" -> { Component name=component(value); actions.add(e -> e.customName(name)); }
                case "Tags" -> {
                    List<String> tags=list(value).stream().map(EntityDataApi::string).toList();
                    actions.add(e -> { new HashSet<>(e.getScoreboardTags()).forEach(e::removeScoreboardTag); tags.forEach(e::addScoreboardTag); });
                }
                case "NoAI" -> { require(type,LivingEntity.class); boolean b=bool(value); actions.add(e -> ((LivingEntity)e).setAI(!b)); }
                case "PersistenceRequired" -> { require(type,LivingEntity.class); boolean b=bool(value); actions.add(e -> ((LivingEntity)e).setRemoveWhenFarAway(!b)); }
                case "Health" -> { require(type,LivingEntity.class); number(value); /* Applied after max_health below. */ }
                case "attributes", "Attributes" -> {
                    require(type,LivingEntity.class);
                    for (Object a : list(value)) {
                        Map<String,Object> attr=compound(a); keys(attr,"id","base","Name","Base");
                        Attribute attribute=Registry.ATTRIBUTE.get(key(string(attr.getOrDefault("id",attr.get("Name")))));
                        if(attribute==null) throw unsupported();
                        double base=number(attr.getOrDefault("base",attr.get("Base")));
                        actions.add(e -> { var instance=((LivingEntity)e).getAttribute(attribute); if(instance!=null)instance.setBaseValue(base); });
                    }
                }
                case "Motion" -> { double[] v=vector(value,3); actions.add(e -> e.setVelocity(new Vector(v[0],v[1],v[2]))); }
                case "Rotation" -> { double[] v=vector(value,2); actions.add(e -> e.setRotation((float)v[0],(float)v[1])); }
                case "Pos" -> { double[] v=vector(value,3); actions.add(e -> { Location at=e.getLocation(); at.setX(v[0]); at.setY(v[1]); at.setZ(v[2]); e.teleport(at); }); }
                case "Fire" -> { int ticks=integer(value); actions.add(e -> e.setFireTicks(ticks)); }
                case "FallDistance" -> { float f=(float)number(value); actions.add(e -> e.setFallDistance(f)); }
                case "Small", "Marker", "ShowArms", "NoBasePlate" -> {
                    require(type,ArmorStand.class); boolean b=bool(value);
                    actions.add(e -> { ArmorStand a=(ArmorStand)e; switch(k) {case "Small" -> a.setSmall(b);case "Marker" -> a.setMarker(b);case "ShowArms" -> a.setArms(b);case "NoBasePlate" -> a.setBasePlate(!b);} });
                }
                case "block_state" -> {
                    require(type,BlockDisplay.class); Map<String,Object> block=compound(value); keys(block,"Name","Properties");
                    String blockText=string(block.get("Name"));
                    if(block.containsKey("Properties")) {
                        StringJoiner props=new StringJoiner(",","[","]");
                        compound(block.get("Properties")).forEach((prop,v) -> props.add(prop+"="+string(v)));
                        blockText+=props;
                    }
                    var blockData=Bukkit.createBlockData(blockText); actions.add(e -> ((BlockDisplay)e).setBlock(blockData));
                }
                case "item" -> { require(type,ItemDisplay.class); ItemStack item=item(value); actions.add(e -> ((ItemDisplay)e).setItemStack(item)); }
                case "item_display" -> {
                    require(type,ItemDisplay.class); var transform=ItemDisplay.ItemDisplayTransform.valueOf(string(value).toUpperCase(Locale.ROOT));
                    actions.add(e -> ((ItemDisplay)e).setItemDisplayTransform(transform));
                }
                case "brightness" -> {
                    require(type,Display.class); Map<String,Object> b=compound(value); keys(b,"block","sky");
                    int block=integer(b.getOrDefault("block",0)), sky=integer(b.getOrDefault("sky",0));
                    Display.Brightness brightness=new Display.Brightness(block,sky); actions.add(e -> ((Display)e).setBrightness(brightness));
                }
                case "glow_color_override" -> { require(type,Display.class); int rgb=integer(value); Color color=rgb==-1?null:Color.fromRGB(rgb); actions.add(e -> ((Display)e).setGlowColorOverride(color)); }
                case "teleport_duration", "interpolation_duration", "start_interpolation" -> {
                    require(type,Display.class); int ticks=integer(value);
                    if(k.equals("teleport_duration")&&(ticks<0||ticks>59)) throw unsupported();
                    actions.add(e -> {Display d=(Display)e; switch(k) {case "teleport_duration" -> d.setTeleportDuration(ticks);case "interpolation_duration" -> d.setInterpolationDuration(ticks);case "start_interpolation" -> d.setInterpolationDelay(ticks);} });
                }
                case "view_range", "shadow_radius", "shadow_strength", "width", "height" -> {
                    require(type,Display.class); float f=(float)number(value);
                    actions.add(e -> {Display d=(Display)e; switch(k) {case "view_range" -> d.setViewRange(f);case "shadow_radius" -> d.setShadowRadius(f);case "shadow_strength" -> d.setShadowStrength(f);case "width" -> d.setDisplayWidth(f);case "height" -> d.setDisplayHeight(f);} });
                }
                case "billboard" -> { require(type,Display.class); Display.Billboard b=Display.Billboard.valueOf(string(value).toUpperCase(Locale.ROOT)); actions.add(e -> ((Display)e).setBillboard(b)); }
                case "transformation" -> {
                    require(type,Display.class); Map<String,Object> fields=compound(value); keys(fields,"translation","left_rotation","scale","right_rotation");
                    Map<String,double[]> values=new LinkedHashMap<>();
                    fields.forEach((field,v) -> values.put(field,vector(v,field.endsWith("rotation")?4:3)));
                    actions.add(e -> transformation((Display)e,values));
                }
                case "Radius", "RadiusOnUse", "RadiusPerTick", "Duration", "DurationOnUse", "WaitTime", "ReapplicationDelay" -> {
                    require(type,AreaEffectCloud.class); double n=number(value);
                    actions.add(e -> {AreaEffectCloud cloud=(AreaEffectCloud)e; switch(k) {
                        case "Radius" -> cloud.setRadius((float)n); case "RadiusOnUse" -> cloud.setRadiusOnUse((float)n);
                        case "RadiusPerTick" -> cloud.setRadiusPerTick((float)n); case "Duration" -> cloud.setDuration((int)n);
                        case "DurationOnUse" -> cloud.setDurationOnUse((int)n); case "WaitTime" -> cloud.setWaitTime((int)n);
                        case "ReapplicationDelay" -> cloud.setReapplicationDelay((int)n);
                    }});
                }
                case "potion_contents" -> {
                    require(type,AreaEffectCloud.class); Map<String,Object> potion=compound(value); keys(potion,"custom_effects");
                    List<PotionEffect> effects=new ArrayList<>();
                    for(Object raw:list(potion.getOrDefault("custom_effects",List.of()))) {
                        Map<String,Object> effect=compound(raw); keys(effect,"id","amplifier","duration","ambient","show_particles","show_icon");
                        PotionEffectType effectType=PotionEffectType.getByKey(key(string(effect.get("id")))); if(effectType==null)throw unsupported();
                        effects.add(new PotionEffect(effectType,integer(effect.getOrDefault("duration",0)),integer(effect.getOrDefault("amplifier",0)),bool(effect.getOrDefault("ambient",0)),bool(effect.getOrDefault("show_particles",1)),bool(effect.getOrDefault("show_icon",effect.getOrDefault("show_particles",1)))));
                    }
                    actions.add(e -> {AreaEffectCloud cloud=(AreaEffectCloud)e; cloud.clearCustomEffects();effects.forEach(p -> cloud.addCustomEffect(p,true));});
                }
                case "custom_particle" -> {
                    require(type,AreaEffectCloud.class); Map<String,Object> particle=compound(value); keys(particle,"type","color","scale");
                    if(!string(particle.get("type")).replace("minecraft:","").equals("dust"))throw unsupported();
                    double[] rgb=vector(particle.get("color"),3); Color color=Color.fromRGB((int)(rgb[0]*255),(int)(rgb[1]*255),(int)(rgb[2]*255));
                    Particle.DustOptions dust=new Particle.DustOptions(color,(float)number(particle.get("scale")));
                    actions.add(e -> ((AreaEffectCloud)e).setParticle(Particle.DUST,dust));
                }
                default -> throw unsupported();
            }
        }
        if(data.containsKey("Health")) {
            double health=number(data.get("Health"));
            actions.add(e -> { LivingEntity living=(LivingEntity)e; living.setHealth(Math.max(0,Math.min(health,living.getMaxHealth()))); });
        }
        return actions;
    }

    private static void transformation(Display display,Map<String,double[]> fields) {
        var transform=display.getTransformation();
        try {
            for(var entry:fields.entrySet()) {
                String getter=switch(entry.getKey()){case "translation"->"getTranslation";case "scale"->"getScale";case "left_rotation"->"getLeftRotation";default->"getRightRotation";};
                Object vector=transform.getClass().getMethod(getter).invoke(transform); double[] v=entry.getValue();
                if(v.length==3)vector.getClass().getMethod("set",float.class,float.class,float.class).invoke(vector,(float)v[0],(float)v[1],(float)v[2]);
                else vector.getClass().getMethod("set",float.class,float.class,float.class,float.class).invoke(vector,(float)v[0],(float)v[1],(float)v[2],(float)v[3]);
            }
            display.setTransformation(transform);
        } catch(ReflectiveOperationException ex) {throw new IllegalStateException("display transformation API",ex);}
    }

    private static ItemStack item(Object value) {
        Map<String,Object> item=compound(value); keys(item,"id","count","components");
        Material material=Material.matchMaterial(string(item.get("id"))); if(material==null)throw unsupported();
        ItemStack stack=new ItemStack(material,integer(item.getOrDefault("count",1)));
        if(item.containsKey("components")) {
            Map<String,Object> components=compound(item.get("components")); keys(components,"minecraft:item_model","item_model");
            if(!components.isEmpty()) {
                var meta=stack.getItemMeta(); meta.setItemModel(key(string(components.values().iterator().next()))); stack.setItemMeta(meta);
            }
        }
        return stack;
    }

    private static Component component(Object value) {
        if(value instanceof String text) {
            if(text.startsWith("{")||text.startsWith("["))return component(new Snbt(text).parse());
            return Component.text(text);
        }
        if(value instanceof List<?> parts) {Component result=Component.empty(); for(Object part:parts)result=result.append(component(part));return result;}
        Map<String,Object> map=compound(value); keys(map,"text","color","bold","italic","underlined","strikethrough","obfuscated","extra");
        Component result=Component.text(string(map.getOrDefault("text","")));
        if(map.containsKey("color")) {
            String name=string(map.get("color")); TextColor color=name.startsWith("#")?TextColor.fromHexString(name):NamedTextColor.NAMES.value(name);
            if(color!=null)result=result.color(color);
        }
        for(String name:List.of("bold","italic","underlined","strikethrough","obfuscated"))
            if(map.containsKey(name))result=result.decoration(TextDecoration.NAMES.value(name),bool(map.get(name)));
        if(map.containsKey("extra"))for(Object child:list(map.get("extra")))result=result.append(component(child));
        return result;
    }

    private static void require(Class<?> actual,Class<?> required) {if(!required.isAssignableFrom(actual))throw unsupported();}
    private static UnsupportedOperationException unsupported(){return new UnsupportedOperationException("NBT field requires quiet vanilla fallback");}
    private static void keys(Map<String,Object> map,String... allowed) {Set<String> set=Set.of(allowed);if(!set.containsAll(map.keySet()))throw unsupported();}
    @SuppressWarnings("unchecked") private static Map<String,Object> compound(Object value){if(!(value instanceof Map<?,?>))throw unsupported();return (Map<String,Object>)value;}
    @SuppressWarnings("unchecked") private static List<Object> list(Object value){if(!(value instanceof List<?>))throw unsupported();return (List<Object>)value;}
    private static String string(Object value){if(!(value instanceof String))throw unsupported();return (String)value;}
    private static double number(Object value){if(!(value instanceof Number))throw unsupported();return ((Number)value).doubleValue();}
    private static int integer(Object value){return (int)number(value);}
    private static boolean bool(Object value){if(value instanceof Boolean b)return b;return number(value)!=0;}
    private static NamespacedKey key(String value){NamespacedKey key=NamespacedKey.fromString(value);if(key==null)throw unsupported();return key;}
    private static double[] vector(Object value,int size){List<Object> list=list(value);if(list.size()!=size)throw unsupported();double[] out=new double[size];for(int i=0;i<size;i++)out[i]=number(list.get(i));return out;}

    /** Small strict SNBT reader; quotes and nested lists/compounds are parsed without string replacement. */
    static final class Snbt {
        private final String text; private int pos;
        Snbt(String text){this.text=text;}
        Object parse(){Object value=value();space();if(pos!=text.length())throw unsupported();return value;}
        private Object value() {
            space();if(pos>=text.length())throw unsupported();char c=text.charAt(pos);
            if(c=='{') {
                pos++;Map<String,Object> map=new LinkedHashMap<>();space();if(take('}'))return map;
                do {space();String key=(peek('\'')||peek('"'))?quoted():token(true);space();expect(':');map.put(key,value());space();if(take('}'))return map;expect(',');}while(true);
            }
            if(c=='[') {
                pos++;List<Object> list=new ArrayList<>();space();if(take(']'))return list;
                // Typed numeric arrays have the same element semantics for these API fields.
                if(pos+1<text.length()&&"BILbil".indexOf(text.charAt(pos))>=0&&text.charAt(pos+1)==';')pos+=2;
                do {list.add(value());space();if(take(']'))return list;expect(',');}while(true);
            }
            if(c=='\''||c=='"')return quoted();
            String token=token(false);
            if(token.equals("true"))return true;if(token.equals("false"))return false;
            if(token.matches("[-+]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][-+]?\\d+)?[bBsSlLfFdD]?")) {
                String raw=token.replaceFirst("[bBsSlLfFdD]$","");try{return Double.parseDouble(raw);}catch(NumberFormatException ex){throw unsupported();}
            }
            return token;
        }
        private String quoted(){char quote=text.charAt(pos++);StringBuilder out=new StringBuilder();while(pos<text.length()){char c=text.charAt(pos++);if(c==quote)return out.toString();if(c=='\\'){if(pos>=text.length())throw unsupported();c=text.charAt(pos++);switch(c){case 'n'->out.append('\n');case 'r'->out.append('\r');case 't'->out.append('\t');case 'b'->out.append('\b');case 'f'->out.append('\f');case 'u'->{if(pos+4>text.length())throw unsupported();try{out.append((char)Integer.parseInt(text.substring(pos,pos+4),16));}catch(NumberFormatException ex){throw unsupported();}pos+=4;}case '\\','\'','"','/'->out.append(c);default->throw unsupported();}}else out.append(c);}throw unsupported();}
        private String token(boolean key){int start=pos;while(pos<text.length()){char c=text.charAt(pos);if(Character.isWhitespace(c)||c==','||c=='}'||c==']'||(key&&c==':'))break;pos++;}if(start==pos)throw unsupported();return text.substring(start,pos);}
        private void space(){while(pos<text.length()&&Character.isWhitespace(text.charAt(pos)))pos++;}
        private boolean peek(char c){return pos<text.length()&&text.charAt(pos)==c;}
        private boolean take(char c){if(peek(c)){pos++;return true;}return false;}
        private void expect(char c){space();if(!take(c))throw unsupported();}
    }
}
