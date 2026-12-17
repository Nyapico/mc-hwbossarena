package jp.chiikawa.hwbossarena;

import java.util.*;
import java.util.regex.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.ComponentSerializer;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.boss.*;
import org.bukkit.damage.*;
import org.bukkit.entity.*;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.*;
import org.bukkit.scoreboard.*;

/** Quiet API implementations of the vanilla command forms used by the arena. */
public final class VanillaApi {
    private VanillaApi() {}
    private static final Map<String, Integer> BAR_MAX = new HashMap<>();
    private static final Map<String, Integer> BAR_VALUE = new HashMap<>();

    public static boolean execute(String command, VanillaExecutor.Context ctx) {
        List<String> t = tokens(command);
        if (t.isEmpty()) return true;
        String cmd = t.getFirst().replaceFirst("^minecraft:", "");
        return switch (cmd) {
            case "tp", "teleport" -> teleport(t, ctx);
            case "particle" -> particle(t, ctx);
            case "playsound" -> sound(t, ctx);
            case "stopsound" -> stopSound(t, ctx);
            case "effect" -> effect(t, ctx);
            case "attribute" -> attribute(t, ctx);
            case "bossbar" -> bossbar(t, ctx);
            case "scoreboard" -> scoreboard(t, ctx);
            case "team" -> team(t, ctx);
            case "title" -> title(t, ctx);
            case "tellraw" -> tellraw(t, ctx);
            case "kill" -> kill(t, ctx);
            case "fill", "setblock", "clone", "forceload" -> blocks(t, ctx, cmd);
            case "gamemode" -> gamemode(t, ctx);
            case "tag" -> tag(t, ctx);
            case "damage" -> damage(t, ctx);
            case "item" -> item(t, ctx);
            default -> false;
        };
    }

    /** Keep SNBT/JSON arguments intact; their whitespace is not a command separator. */
    public static List<String> tokens(String text) {
        List<String> out = new ArrayList<>();
        int start = -1, depth = 0; char quote = 0; boolean escape = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (start < 0) { if (Character.isWhitespace(ch)) continue; start = i; }
            if (escape) { escape = false; continue; }
            if (quote != 0) { if (ch == '\\') escape = true; else if (ch == quote) quote = 0; continue; }
            if (ch == '"' || ch == '\'') { quote = ch; continue; }
            if (ch == '{' || ch == '[') depth++;
            else if (ch == '}' || ch == ']') depth--;
            else if (depth == 0 && Character.isWhitespace(ch)) { out.add(text.substring(start, i)); start = -1; }
        }
        if (start >= 0) out.add(text.substring(start));
        return out;
    }

    private static boolean teleport(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 3) return false;
        List<Entity> targets = c.select(t.get(1));
        if (t.size() == 3) {
            List<Entity> destination = c.select(t.get(2));
            if (!destination.isEmpty()) for (Entity e : targets) e.teleport(destination.getFirst(), PlayerTeleportEvent.TeleportCause.COMMAND);
            return true;
        }
        if (t.size() < 5) return false;
        for (Entity e : targets) {
            Location destination = c.coordinates(t.get(2), t.get(3), t.get(4));
            // A teleport without a rotation preserves the target's existing rotation.
            destination.setYaw(e.getLocation().getYaw()); destination.setPitch(e.getLocation().getPitch());
            if (t.size() >= 7 && !t.get(5).equals("facing")) {
                Location rotation = c.coordinates(t.get(2), t.get(3), t.get(4), t.get(5), t.get(6));
                destination.setYaw(rotation.getYaw()); destination.setPitch(rotation.getPitch());
            } else if (t.size() >= 7 && t.get(5).equals("facing")) {
                Location facing;
                if (t.get(6).equals("entity")) {
                    List<Entity> entities = c.select(t.get(7));
                    if (entities.isEmpty()) continue;
                    Entity target = entities.getFirst();
                    facing = t.size() > 8 && t.get(8).equals("eyes") && target instanceof LivingEntity living ? living.getEyeLocation() : target.getLocation();
                } else {
                    if (t.size() < 9) return false;
                    facing = c.coordinates(t.get(6), t.get(7), t.get(8));
                }
                destination.setDirection(facing.toVector().subtract(destination.toVector()));
            }
            e.teleport(destination, PlayerTeleportEvent.TeleportCause.COMMAND);
        }
        return true;
    }

    private static boolean particle(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 10) return false;
        String spec = t.get(1), name = spec.split("\\{", 2)[0];
        Particle p = Registry.PARTICLE_TYPE.get(key(name));
        if (p == null) return false;
        Object data = null;
        if (p == Particle.DUST) data = new Particle.DustOptions(color(spec, "color"), (float) numberField(spec, "scale", 1));
        else if (p == Particle.DUST_COLOR_TRANSITION) data = new Particle.DustTransition(color(spec, "from_color"), color(spec, "to_color"), (float) numberField(spec, "scale", 1));
        else if (p.getDataType() == BlockData.class) {
            Matcher m = Pattern.compile("block_state:\\{Name:[\"']?([^,}\\\"']+)").matcher(spec);
            if (!m.find()) return false;
            data = Bukkit.createBlockData(m.group(1));
        } else if (p.getDataType() == Float.class) data = (float) numberField(spec, "value", 0);
        else if (p.getDataType() != Void.class) return false;
        Location at = c.coordinates(t.get(2), t.get(3), t.get(4));
        double dx = d(t,5), dy = d(t,6), dz = d(t,7), speed = d(t,8);
        int count = Integer.parseInt(t.get(9)); boolean force = t.size() > 10 && t.get(10).equals("force");
        // 11-08 全体倍率。count 0（向き付きの 1 個）は確率で間引く
        if (count == 0) { if (!ParticleBudget.keep()) return true; } else { count = ParticleBudget.count(count); if (count <= 0) return true; }
        if (t.size() > 11) {
            for (Entity e : c.select(t.get(11))) if (e instanceof Player player && player.getWorld().equals(at.getWorld()))
                player.spawnParticle(p, at, count, dx, dy, dz, speed, data, force);
        } else at.getWorld().spawnParticle(p, at, count, dx, dy, dz, speed, data, force);   // count は呼び出し前に倍率済み
        return true;
    }

    private static boolean sound(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 4) return false;
        SoundCategory category = soundCategory(t.get(2));
        Location at = t.size() >= 7 ? c.coordinates(t.get(4),t.get(5),t.get(6)) : c.location.clone();
        float volume = t.size() > 7 ? (float)d(t,7) : 1, pitch = t.size() > 8 ? (float)d(t,8) : 1;
        float minimum = t.size() > 9 ? (float)d(t,9) : 0;
        double range = Math.max(16, volume * 16);
        for (Entity e : c.select(t.get(3))) if (e instanceof Player player && player.getWorld().equals(at.getWorld())) {
            Location soundAt = at; float soundVolume = volume;
            if (player.getLocation().distanceSquared(at) > range * range) {
                if (minimum <= 0) continue;
                soundAt = player.getLocation().add(at.toVector().subtract(player.getLocation().toVector()).normalize().multiply(2));
                soundVolume = minimum;
            }
            player.playSound(soundAt, t.get(1), category, soundVolume, pitch);
        }
        return true;
    }

    private static boolean stopSound(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 2) return false;
        for (Entity e : c.select(t.get(1))) if (e instanceof Player p) {
            if (t.size() < 3 || t.get(2).equals("*")) { if (t.size() > 3) p.stopSound(t.get(3)); else p.stopAllSounds(); }
            else if (t.size() > 3) p.stopSound(t.get(3), soundCategory(t.get(2)));
            else p.stopSound(soundCategory(t.get(2)));
        }
        return true;
    }

    private static boolean effect(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 3) return false;
        boolean clear = t.get(1).equals("clear");
        PotionEffectType type = t.size() > 3 ? Registry.MOB_EFFECT.get(key(t.get(3))) : null;
        if (!clear && type == null) return false;
        for (Entity e : c.select(t.get(2))) if (e instanceof LivingEntity living) {
            if (clear) {
                if (type == null) for (PotionEffect effect : living.getActivePotionEffects()) living.removePotionEffect(effect.getType());
                else living.removePotionEffect(type);
            } else {
                int duration = t.size() > 4 ? (t.get(4).equals("infinite") ? PotionEffect.INFINITE_DURATION : (int)(d(t,4) * (type.isInstant() ? 1 : 20))) : (type.isInstant() ? 1 : 600);
                int amplifier = t.size() > 5 ? Integer.parseInt(t.get(5)) : 0;
                boolean hidden = t.size() > 6 && Boolean.parseBoolean(t.get(6));
                living.addPotionEffect(new PotionEffect(type, duration, amplifier, false, !hidden, !hidden));
            }
        }
        return true;
    }

    private static boolean attribute(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 6) return false;
        Attribute attr = Registry.ATTRIBUTE.get(key(t.get(2)));
        if (attr == null) return false;
        if (!t.get(3).equals("base") && !t.get(3).equals("modifier")) return false;
        for (Entity e : c.select(t.get(1))) if (e instanceof LivingEntity living) {
            AttributeInstance instance = living.getAttribute(attr); if (instance == null) continue;
            if (t.get(3).equals("base") && t.get(4).equals("set")) instance.setBaseValue(d(t,5));
            else if (t.get(3).equals("modifier")) {
                NamespacedKey modifier = key(t.get(5));
                if (t.get(4).equals("remove")) instance.removeModifier(modifier);
                else if (t.get(4).equals("add") && t.size() > 7) {
                    if (instance.getModifier(modifier) != null) continue;
                    AttributeModifier.Operation operation = switch (t.get(7)) {
                        case "add_value" -> AttributeModifier.Operation.ADD_NUMBER;
                        case "add_multiplied_base" -> AttributeModifier.Operation.ADD_SCALAR;
                        case "add_multiplied_total" -> AttributeModifier.Operation.MULTIPLY_SCALAR_1;
                        default -> null;
                    };
                    if (operation == null) return false;
                    instance.addModifier(new AttributeModifier(modifier, d(t,6), operation));
                } else return false;
            } else return false;
        }
        return true;
    }

    private static boolean bossbar(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 3) return false;
        String id = t.get(2); NamespacedKey key = key(id); KeyedBossBar bar = Bukkit.getBossBar(key);
        switch (t.get(1)) {
            case "remove" -> { if (bar != null) { bar.removeAll(); Bukkit.removeBossBar(key); } BAR_MAX.remove(id); BAR_VALUE.remove(id); }
            case "add" -> { if (bar == null && t.size() > 3) Bukkit.createBossBar(key, legacy(component(join(t,3))), BarColor.WHITE, BarStyle.SOLID).setProgress(0); }
            case "set" -> {
                if (bar == null || t.size() < 5) return true;
                switch (t.get(3)) {
                    case "name" -> bar.setTitle(legacy(component(join(t,4))));
                    case "color" -> bar.setColor(BarColor.valueOf(t.get(4).toUpperCase(Locale.ROOT)));
                    case "style" -> bar.setStyle(switch (t.get(4)) { case "notched_6" -> BarStyle.SEGMENTED_6; case "notched_10" -> BarStyle.SEGMENTED_10; case "notched_12" -> BarStyle.SEGMENTED_12; case "notched_20" -> BarStyle.SEGMENTED_20; default -> BarStyle.SOLID; });
                    case "visible" -> bar.setVisible(Boolean.parseBoolean(t.get(4)));
                    case "max", "value" -> {
                        if (t.get(3).equals("max")) BAR_MAX.put(id, Integer.parseInt(t.get(4))); else BAR_VALUE.put(id, Integer.parseInt(t.get(4)));
                        bar.setProgress(Math.max(0, Math.min(1, (double)BAR_VALUE.getOrDefault(id,0) / Math.max(1,BAR_MAX.getOrDefault(id,100)))));
                    }
                    case "players" -> { bar.removeAll(); for (Entity e : c.select(t.get(4))) if (e instanceof Player p) bar.addPlayer(p); }
                    default -> { return false; }
                }
            }
            default -> { return false; }
        }
        return true;
    }

    private static boolean scoreboard(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 4) return false;
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        if (t.get(1).equals("objectives")) {
            Objective objective = board.getObjective(t.get(3));
            if (t.get(2).equals("add") && t.size() > 4) { if (objective == null) board.registerNewObjective(t.get(3), t.get(4), t.size() > 5 ? component(join(t,5)) : Component.text(t.get(3))); }
            else if (t.get(2).equals("remove")) { if (objective != null) objective.unregister(); }
            else return false;
            return true;
        }
        if (!t.get(1).equals("players")) return false;
        String op = t.get(2), target = t.get(3);
        List<String> entries = entries(target, c);
        if (op.equals("reset")) {
            for (String entry : entries) if (t.size() > 4) { Objective o = board.getObjective(t.get(4)); if (o != null) o.getScore(entry).resetScore(); } else board.resetScores(entry);
            return true;
        }
        if (t.size() < 6) return false;
        Objective o = board.getObjective(t.get(4)); if (o == null) return true;
        if (!Set.of("set","add","remove").contains(op)) return false;
        int value = Integer.parseInt(t.get(5));
        for (String entry : entries) { Score score = o.getScore(entry); score.setScore(op.equals("set") ? value : score.getScore() + (op.equals("remove") ? -value : value)); }
        return true;
    }

    private static boolean team(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 3) return false;
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        Team team = board.getTeam(t.get(2));
        switch (t.get(1)) {
            case "remove" -> { if (team != null) team.unregister(); }
            case "add" -> { if (team == null) board.registerNewTeam(t.get(2)); }
            case "empty" -> { if (team != null) for (String e : Set.copyOf(team.getEntries())) team.removeEntry(e); }
            case "join" -> { if (team != null && t.size() > 3) for (String entry : entries(t.get(3),c)) team.addEntry(entry); }
            case "leave" -> { for (String entry : entries(t.get(2),c)) { Team found = board.getEntryTeam(entry); if (found != null) found.removeEntry(entry); } }
            case "modify" -> {
                if (team == null || t.size() < 5) return true;
                switch (t.get(3)) {
                    case "color" -> team.color(NamedTextColor.NAMES.value(t.get(4)));
                    case "friendlyFire" -> team.setAllowFriendlyFire(Boolean.parseBoolean(t.get(4)));
                    case "seeFriendlyInvisibles" -> team.setCanSeeFriendlyInvisibles(Boolean.parseBoolean(t.get(4)));
                    case "collisionRule" -> team.setOption(Team.Option.COLLISION_RULE, option(t.get(4)));
                    case "nametagVisibility" -> team.setOption(Team.Option.NAME_TAG_VISIBILITY, option(t.get(4)));
                    default -> { return false; }
                }
            }
            default -> { return false; }
        }
        return true;
    }

    private static Team.OptionStatus option(String s) { return switch (s) { case "never" -> Team.OptionStatus.NEVER; case "pushOtherTeams", "hideForOtherTeams" -> Team.OptionStatus.FOR_OWN_TEAM; case "pushOwnTeam", "hideForOwnTeam" -> Team.OptionStatus.FOR_OTHER_TEAMS; default -> Team.OptionStatus.ALWAYS; }; }

    private static boolean title(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 3) return false;
        for (Entity e : c.select(t.get(1))) if (e instanceof Player p) {
            switch (t.get(2)) {
                case "clear" -> p.clearTitle();
                case "reset" -> p.resetTitle();
                case "times" -> { if (t.size() < 6) return false; p.setTitleTimes(Integer.parseInt(t.get(3)), Integer.parseInt(t.get(4)), Integer.parseInt(t.get(5))); }
                case "title" -> p.sendTitlePart(net.kyori.adventure.title.TitlePart.TITLE, component(join(t,3)));
                case "subtitle" -> p.sendTitlePart(net.kyori.adventure.title.TitlePart.SUBTITLE, component(join(t,3)));
                case "actionbar" -> p.sendActionBar(component(join(t,3)));
                default -> { return false; }
            }
        }
        return true;
    }

    private static boolean tellraw(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 3) return false;
        Component message = component(join(t,2));
        for (Entity e : c.select(t.get(1))) if (e instanceof Player p) p.sendMessage(message);
        return true;
    }

    private static boolean kill(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 2) return false;
        for (Entity e : c.select(t.get(1))) {
            // setHealth(0) retains death events and MythicMobs' death skills.
            if (e instanceof LivingEntity living) living.setHealth(0); else e.remove();
        }
        return true;
    }

    private static boolean blocks(List<String> t, VanillaExecutor.Context c, String cmd) {
        if (cmd.equals("forceload")) {
            if (t.size() != 4 && t.size() != 6) return false;
            if (!Set.of("add","remove").contains(t.get(1))) return false;
            Location a = c.coordinates(t.get(2), "~", t.get(3));
            Location b = t.size() == 6 ? c.coordinates(t.get(4), "~", t.get(5)) : a;
            for (int x = Math.min(a.getBlockX(),b.getBlockX()) >> 4; x <= (Math.max(a.getBlockX(),b.getBlockX()) >> 4); x++)
                for (int z = Math.min(a.getBlockZ(),b.getBlockZ()) >> 4; z <= (Math.max(a.getBlockZ(),b.getBlockZ()) >> 4); z++) c.world().setChunkForceLoaded(x,z,t.get(1).equals("add"));
            return true;
        }
        if (cmd.equals("setblock")) {
            if (t.size() < 5) return false;
            Location at = c.coordinates(t.get(1),t.get(2),t.get(3));
            if (t.size() > 5 && !Set.of("replace","keep","destroy").contains(t.get(5))) return false;
            if (t.size() > 5 && t.get(5).equals("keep") && !at.getBlock().isEmpty()) return true;
            if (t.size() > 5 && t.get(5).equals("destroy")) at.getBlock().breakNaturally();
            at.getBlock().setBlockData(Bukkit.createBlockData(t.get(4)),true); return true;
        }
        if (t.size() < 8) return false;
        Location a = c.coordinates(t.get(1),t.get(2),t.get(3)), b = c.coordinates(t.get(4),t.get(5),t.get(6));
        int minX=Math.min(a.getBlockX(),b.getBlockX()), maxX=Math.max(a.getBlockX(),b.getBlockX());
        int minY=Math.min(a.getBlockY(),b.getBlockY()), maxY=Math.max(a.getBlockY(),b.getBlockY());
        int minZ=Math.min(a.getBlockZ(),b.getBlockZ()), maxZ=Math.max(a.getBlockZ(),b.getBlockZ());
        if (cmd.equals("clone")) {
            if (t.size() != 10) return false;
            Location dest = c.coordinates(t.get(7),t.get(8),t.get(9));
            List<BlockState> copies = new ArrayList<>();
            for (int x=minX;x<=maxX;x++) for(int y=minY;y<=maxY;y++) for(int z=minZ;z<=maxZ;z++)
                copies.add(c.world().getBlockAt(x,y,z).getState().copy(dest.clone().add(x-minX,y-minY,z-minZ)));
            for (BlockState copy : copies) copy.update(true,false);
            return true;
        }
        BlockData data = Bukkit.createBlockData(t.get(7));
        String mode = t.size() > 8 ? t.get(8) : "replace";
        if (!Set.of("replace","keep","destroy","outline","hollow").contains(mode)) return false;
        BlockData filter = mode.equals("replace") && t.size() > 9 ? Bukkit.createBlockData(t.get(9)) : null;
        for (int x=minX;x<=maxX;x++) for(int y=minY;y<=maxY;y++) for(int z=minZ;z<=maxZ;z++) {
            org.bukkit.block.Block block = c.world().getBlockAt(x,y,z);
            boolean edge = x==minX||x==maxX||y==minY||y==maxY||z==minZ||z==maxZ;
            if ((mode.equals("outline") && !edge) || (mode.equals("keep") && !block.isEmpty()) || (filter != null && !block.getBlockData().matches(filter))) continue;
            if (mode.equals("destroy")) block.breakNaturally();
            block.setBlockData(mode.equals("hollow") && !edge ? Material.AIR.createBlockData() : data,true);
        }
        return true;
    }

    private static boolean gamemode(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 3) return false;
        GameMode mode = GameMode.valueOf(t.get(1).toUpperCase(Locale.ROOT));
        for (Entity e : c.select(t.get(2))) if (e instanceof Player p) p.setGameMode(mode);
        return true;
    }

    private static boolean tag(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 4 || !Set.of("add","remove").contains(t.get(2))) return false;
        for (Entity e : c.select(t.get(1))) if (t.get(2).equals("add")) e.addScoreboardTag(t.get(3)); else e.removeScoreboardTag(t.get(3));
        return true;
    }

    private static boolean damage(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 3) return false;
        DamageType type = Registry.DAMAGE_TYPE.get(key(t.size() > 3 ? t.get(3) : "generic"));
        if (type == null) return false;
        DamageSource.Builder source = DamageSource.builder(type);
        if (t.size() > 4) {
            if (t.get(4).equals("at") && t.size() >= 8) source.withDamageLocation(c.coordinates(t.get(5),t.get(6),t.get(7)));
            else if (t.get(4).equals("by") && t.size() >= 6) {
                List<Entity> direct = c.select(t.get(5)); if (!direct.isEmpty()) source.withDirectEntity(direct.getFirst()).withCausingEntity(direct.getFirst());
                if (t.size() > 7 && t.get(6).equals("from")) { List<Entity> from = c.select(t.get(7)); if (!from.isEmpty()) source.withCausingEntity(from.getFirst()); }
            } else return false;
        }
        DamageSource built = source.build();
        for (Entity e : c.select(t.get(1))) if (e instanceof LivingEntity living) living.damage(d(t,2),built);
        return true;
    }

    private static boolean item(List<String> t, VanillaExecutor.Context c) {
        if (t.size() < 7 || !t.get(1).equals("replace") || !t.get(2).equals("entity")) return false;
        EquipmentSlot slot = slot(t.get(4)); if (slot == null) return false;
        ItemStack stack;
        if (t.get(5).equals("from") && t.size() >= 9 && t.get(6).equals("entity")) {
            EquipmentSlot sourceSlot = slot(t.get(8)); if (sourceSlot == null) return false;
            List<Entity> source = c.select(t.get(7)); if (source.isEmpty() || !(source.getFirst() instanceof LivingEntity living) || living.getEquipment() == null) return true;
            stack = living.getEquipment().getItem(sourceSlot).clone();
        } else if (t.get(5).equals("with")) {
            String spec = t.get(6);
            if (spec.startsWith("minecraft:player_head[profile=")) {
                Matcher m = Pattern.compile("profile=['\"]([^'\"]+)['\"]").matcher(spec); if (!m.find()) return false;
                stack = new ItemStack(Material.PLAYER_HEAD); SkullMeta meta = (SkullMeta)stack.getItemMeta();
                meta.setOwningPlayer(Bukkit.getOfflinePlayer(m.group(1))); stack.setItemMeta(meta);
            } else { if (spec.contains("[")) return false; Material material = Material.matchMaterial(spec); if (material == null) return false; stack = new ItemStack(material, t.size()>7 ? Integer.parseInt(t.get(7)) : 1); }
        } else return false;
        for (Entity e : c.select(t.get(3))) if (e instanceof LivingEntity living && living.getEquipment() != null) living.getEquipment().setItem(slot,stack.clone());
        return true;
    }

    private static EquipmentSlot slot(String s) { return switch(s) { case "armor.head" -> EquipmentSlot.HEAD; case "armor.chest" -> EquipmentSlot.CHEST; case "armor.legs" -> EquipmentSlot.LEGS; case "armor.feet" -> EquipmentSlot.FEET; case "weapon.mainhand" -> EquipmentSlot.HAND; case "weapon.offhand" -> EquipmentSlot.OFF_HAND; default -> null; }; }
    private static List<String> entries(String target, VanillaExecutor.Context c) {
        if (!target.startsWith("@")) return List.of(target);
        List<String> out = new ArrayList<>(); for (Entity e : c.select(target)) out.add(e instanceof Player p ? p.getName() : e.getUniqueId().toString()); return out;
    }
    private static SoundCategory soundCategory(String value) { return SoundCategory.valueOf(switch(value) { case "record" -> "RECORDS"; case "block" -> "BLOCKS"; case "player" -> "PLAYERS"; default -> value.toUpperCase(Locale.ROOT); }); }
    private static double d(List<String> t, int i) { return Double.parseDouble(t.get(i)); }
    private static NamespacedKey key(String s) { return NamespacedKey.fromString(s.contains(":") ? s : "minecraft:"+s); }
    private static String join(List<String> t,int from) { return String.join(" ",t.subList(from,t.size())); }
    private static String legacy(Component c) { return LegacyComponentSerializer.legacySection().serialize(c); }
    private static Component component(String json) {
        try {
            Class<?> type = Class.forName("net.kyori.adventure.text.serializer.gson.GsonComponentSerializer");
            Object serializer = type.getMethod("gson").invoke(null);
            return ((ComponentSerializer<?, ? extends Component, String>)serializer).deserialize(json);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalArgumentException("Cannot parse vanilla text component",ex);
        }
    }
    private static double numberField(String spec,String name,double defaultValue) {
        Matcher m=Pattern.compile("(?:[\\\"']?"+Pattern.quote(name)+"[\\\"']?)\\s*:\\s*([-+0-9.eE]+)").matcher(spec);
        return m.find()?Double.parseDouble(m.group(1)):defaultValue;
    }
    private static Color color(String spec,String name) {
        Matcher m=Pattern.compile("(?:[\\\"']?"+Pattern.quote(name)+"[\\\"']?)\\s*:\\s*\\[([^]]+)\\]").matcher(spec);
        if (!m.find()) return Color.WHITE;
        String[] values=m.group(1).split(",");
        return Color.fromRGB(channel(values[0]),channel(values[1]),channel(values[2]));
    }
    private static int channel(String n) { return Math.max(0,Math.min(255,(int)(Double.parseDouble(n.trim())*255))); }
}
