package jp.chiikawa.hwbossarena;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Comparator;
import java.util.Collections;
import java.util.function.Predicate;
import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.Registry;
import org.bukkit.util.Vector;

/** Executes the arena's vanilla commands through Paper APIs without command feedback. */
public final class VanillaExecutor {
    private final HwBossArena plugin;
    private final CommandSender quiet;
    private final Map<String, Integer> fallbacks = new LinkedHashMap<>();

    public VanillaExecutor(HwBossArena plugin) {
        this.plugin = plugin;
        this.quiet = QuietCommandSender.create();
    }

    public void execute(String input) {
        String command = input.startsWith("/") ? input.substring(1) : input;
        Location origin = Bukkit.getWorlds().getFirst().getSpawnLocation();
        origin.setYaw(0); origin.setPitch(0);
        Context context = new Context(plugin, null, origin, quiet);
        // Parsing an unsupported execute branch must not apply part of its action twice.
        Plan plan;
        try { plan = plan(command, List.of(context)); }
        catch (IllegalArgumentException | IndexOutOfBoundsException ignored) { plan = null; }
        if (plan == null) {
            fallback(command, command);
            return;
        }
        for (Context c : plan.contexts) {
            String terminal = stripNamespace(plan.command);
            if (!EntityDataApi.execute(terminal, c) && !VanillaApi.execute(terminal, c)) {
                // Reconstruct only this branch, so successful earlier branches are never repeated.
                String nativeCommand = command.equals(plan.command) ? command : c.commandPrefix() + terminal;
                fallback(nativeCommand, terminal);
            }
        }
    }

    public Map<String, Integer> fallbackCounts() { return Map.copyOf(fallbacks); }

    private void fallback(String command, String terminal) {
        String family = terminal.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        fallbacks.merge(family, 1, Integer::sum);
        Bukkit.dispatchCommand(quiet, command);
    }

    private record Plan(String command, List<Context> contexts) {}

    private Plan plan(String command, List<Context> initial) {
        List<String> t = tokens(command);
        if (t.isEmpty()) return new Plan(command, List.of());
        if (!stripNamespace(t.getFirst()).equals("execute")) return new Plan(command, initial);
        List<Context> contexts = initial;
        int i = 1;
        while (i < t.size()) {
            String clause = t.get(i++);
            List<Context> next = new ArrayList<>();
            switch (clause) {
                case "run" -> { return plan(join(t, i), contexts); }
                case "as", "at" -> {
                    String selector = t.get(i++);
                    for (Context c : contexts) for (Entity e : c.select(selector))
                        next.add(clause.equals("as") ? c.with(e, c.location) : c.with(c.entity, e.getLocation()));
                }
                case "in" -> {
                    String key = t.get(i++);
                    World world = Bukkit.getWorld(NamespacedKey.fromString(key.contains(":") ? key : "minecraft:" + key));
                    if (world == null) throw new IllegalArgumentException("Unknown world");
                    for (Context c : contexts) {
                        Location at = c.location.clone();
                        // Vanilla dimensions scale only horizontal execute coordinates.
                        double scale = dimensionScale(c.world()) / dimensionScale(world);
                        at.setX(at.getX() * scale); at.setZ(at.getZ() * scale); at.setWorld(world);
                        next.add(c.with(c.entity, at).scoped());
                    }
                }
                case "positioned" -> {
                    if (t.get(i).equals("as")) {
                        String selector = t.get(++i); i++;
                        for (Context c : contexts) for (Entity e : c.select(selector)) {
                            Location at = e.getLocation(); at.setYaw(c.location.getYaw()); at.setPitch(c.location.getPitch());
                            next.add(c.with(c.entity, at));
                        }
                    } else {
                        String x = t.get(i++), y = t.get(i++), z = t.get(i++);
                        for (Context c : contexts) next.add(c.with(c.entity, c.coordinates(x, y, z)));
                    }
                }
                case "rotated" -> {
                    if (t.get(i).equals("as")) {
                        String selector = t.get(++i); i++;
                        for (Context c : contexts) for (Entity e : c.select(selector)) {
                            Location at = c.location.clone(); at.setYaw(e.getLocation().getYaw()); at.setPitch(e.getLocation().getPitch());
                            next.add(c.with(c.entity, at));
                        }
                    } else {
                        String yaw = t.get(i++), pitch = t.get(i++);
                        for (Context c : contexts) {
                            Location at = c.location.clone();
                            at.setYaw((float) coordinate(yaw, at.getYaw(), false));
                            at.setPitch((float) coordinate(pitch, at.getPitch(), false));
                            next.add(c.with(c.entity, at));
                        }
                    }
                }
                case "facing" -> {
                    if (t.get(i).equals("entity")) {
                        String selector = t.get(++i), anchor = t.get(++i); i++;
                        for (Context c : contexts) for (Entity e : c.select(selector)) {
                            Location target = anchor.equals("eyes") && e instanceof LivingEntity l ? l.getEyeLocation() : e.getLocation();
                            next.add(c.face(target));
                        }
                    } else {
                        String x = t.get(i++), y = t.get(i++), z = t.get(i++);
                        for (Context c : contexts) next.add(c.face(c.coordinates(x, y, z)));
                    }
                }
                case "if", "unless" -> {
                    boolean positive = clause.equals("if");
                    String condition = t.get(i++);
                    if (!condition.equals("entity")) return null;
                    String selector = t.get(i++);
                    for (Context c : contexts) if ((!c.select(selector).isEmpty()) == positive) next.add(c);
                }
                default -> { return null; }
            }
            contexts = next;
        }
        return null;
    }

    private static double dimensionScale(World world) {
        return world.getEnvironment() == World.Environment.NETHER ? 8 : 1;
    }
    static String stripNamespace(String token) {
        return token.startsWith("minecraft:") ? token.substring(10) : token;
    }
    private static String join(List<String> t, int start) { return String.join(" ", t.subList(start, t.size())); }

    /** Splits command arguments while preserving quoted JSON/SNBT values. */
    public static List<String> tokens(String text) {
        List<String> result = new ArrayList<>();
        StringBuilder part = new StringBuilder();
        int depth = 0; char quote = 0; boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                part.append(c);
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == quote) quote = 0;
            } else if (c == '\'' || c == '"') { quote = c; part.append(c); }
            else if (c == '{' || c == '[') { depth++; part.append(c); }
            else if (c == '}' || c == ']') { depth--; part.append(c); }
            else if (Character.isWhitespace(c) && depth == 0) {
                if (!part.isEmpty()) { result.add(part.toString()); part.setLength(0); }
            } else part.append(c);
        }
        if (!part.isEmpty()) result.add(part.toString());
        return result;
    }

    public static final class Context {
        public final HwBossArena plugin;
        public final Entity entity;
        public final Location location;
        private final CommandSender quiet;
        private boolean worldScoped;
        private Context(HwBossArena plugin, Entity entity, Location location, CommandSender quiet) {
            this.plugin = plugin; this.entity = entity; this.location = location.clone(); this.quiet = quiet;
        }
        public World world() { return Objects.requireNonNull(location.getWorld()); }
        private Context with(Entity e, Location at) {
            Context next = new Context(plugin, e, at, quiet);
            next.worldScoped = worldScoped;
            return next;
        }
        private Context scoped() { worldScoped = true; return this; }
        private String commandPrefix() {
            return "execute in " + world().getKey() + " positioned " + decimal(location.getX()) + " "
                    + decimal(location.getY()) + " " + decimal(location.getZ()) + " rotated "
                    + location.getYaw() + " " + location.getPitch()
                    + (entity == null ? "" : " as " + entity.getUniqueId()) + " run ";
        }
        private static String decimal(double value) { return Double.toString(value); }
        private Context face(Location target) {
            Location at = location.clone(); at.setDirection(target.toVector().subtract(at.toVector()));
            return with(entity, at);
        }
        public List<Entity> select(String selector) {
            if (selector.equals("@s")) return entity == null ? List.of() : List.of(entity);
            if (!selector.startsWith("@")) return Bukkit.selectEntities(quiet, selector);
            if (selector.length() < 2) throw new IllegalArgumentException("Invalid selector");
            char kind = selector.charAt(1);
            if ("aepsr".indexOf(kind) < 0) throw new IllegalArgumentException("Unsupported selector");
            List<Predicate<Entity>> filters = new ArrayList<>();
            Location origin = location.clone();
            int limit = kind == 'p' || kind == 'r' || kind == 's' ? 1 : Integer.MAX_VALUE;
            String sort = kind == 'p' ? "nearest" : kind == 'r' ? "random" : "arbitrary";
            boolean spatial = worldScoped || kind == 'p';
            Double distanceMin = null, distanceMax = null, dx = null, dy = null, dz = null;
            if (selector.length() > 2) {
                if (selector.charAt(2) != '[' || !selector.endsWith("]")) throw new IllegalArgumentException("Invalid selector");
                String options = selector.substring(3, selector.length() - 1);
                for (String option : options.split(",")) {
                    if (option.isBlank()) continue;
                    String[] kv = option.split("=", 2);
                    if (kv.length != 2) throw new IllegalArgumentException("Invalid selector option");
                    String key = kv[0], value = kv[1];
                    boolean negative = value.startsWith("!");
                    String plain = negative ? value.substring(1) : value;
                    switch (key) {
                        case "type" -> {
                            var type = Registry.ENTITY_TYPE.get(NamespacedKey.fromString(plain.contains(":") ? plain : "minecraft:" + plain));
                            if (type == null) throw new IllegalArgumentException("Unknown selector type");
                            filters.add(e -> (e.getType() == type) != negative);
                        }
                        case "tag" -> filters.add(e -> (plain.isEmpty() ? e.getScoreboardTags().isEmpty() : e.getScoreboardTags().contains(plain)) != negative);
                        case "name" -> filters.add(e -> e.getName().equals(unquote(plain)) != negative);
                        case "limit" -> { limit = Integer.parseInt(value); if(limit < 1) throw new IllegalArgumentException("Invalid selector limit"); }
                        case "sort" -> sort = value;
                        case "x" -> { origin.setX(Double.parseDouble(value)); spatial = true; }
                        case "y" -> { origin.setY(Double.parseDouble(value)); spatial = true; }
                        case "z" -> { origin.setZ(Double.parseDouble(value)); spatial = true; }
                        case "dx" -> { dx = Double.parseDouble(value); spatial = true; }
                        case "dy" -> { dy = Double.parseDouble(value); spatial = true; }
                        case "dz" -> { dz = Double.parseDouble(value); spatial = true; }
                        case "distance" -> {
                            String[] range = value.split("\\.\\.", -1);
                            if (range.length == 1) distanceMin = distanceMax = Double.parseDouble(value);
                            else { if(!range[0].isEmpty())distanceMin=Double.parseDouble(range[0]); if(!range[1].isEmpty())distanceMax=Double.parseDouble(range[1]); }
                            spatial = true;
                        }
                        default -> throw new IllegalArgumentException("Unsupported selector option: " + key);
                    }
                }
            }
            List<Entity> candidates = new ArrayList<>();
            if (kind == 's') { if(entity!=null)candidates.add(entity); }
            else if (kind == 'e') {
                if (spatial) candidates.addAll(world().getEntities());
                else for (World world : Bukkit.getWorlds()) candidates.addAll(world.getEntities());
            } else candidates.addAll(Bukkit.getOnlinePlayers());
            final boolean sameWorld = spatial;
            final Double min = distanceMin, max = distanceMax, extentX = dx, extentY = dy, extentZ = dz;
            candidates.removeIf(e -> {
                if (sameWorld && e.getWorld() != world()) return true;
                for (Predicate<Entity> filter : filters) if (!filter.test(e)) return true;
                Location at = e.getLocation();
                if (min != null || max != null) {
                    if (at.getWorld() != origin.getWorld()) return true;
                    double d = at.distanceSquared(origin);
                    if (min != null && d < min * min || max != null && d > max * max) return true;
                }
                if (extentX != null || extentY != null || extentZ != null) {
                    double x1=origin.getX()+Math.min(0,extentX==null?0:extentX), x2=origin.getX()+Math.max(0,extentX==null?0:extentX)+1;
                    double y1=origin.getY()+Math.min(0,extentY==null?0:extentY), y2=origin.getY()+Math.max(0,extentY==null?0:extentY)+1;
                    double z1=origin.getZ()+Math.min(0,extentZ==null?0:extentZ), z2=origin.getZ()+Math.max(0,extentZ==null?0:extentZ)+1;
                    if (!e.getBoundingBox().overlaps(new org.bukkit.util.BoundingBox(x1,y1,z1,x2,y2,z2))) return true;
                }
                return false;
            });
            if (sort.equals("nearest") || sort.equals("furthest")) {
                Comparator<Entity> comparator = Comparator.comparingDouble(e -> e.getWorld() == origin.getWorld() ? e.getLocation().distanceSquared(origin) : Double.POSITIVE_INFINITY);
                candidates.sort(sort.equals("furthest") ? comparator.reversed() : comparator);
            } else if (sort.equals("random")) Collections.shuffle(candidates);
            else if (!sort.equals("arbitrary")) throw new IllegalArgumentException("Unknown selector sort");
            return candidates.size() > limit ? List.copyOf(candidates.subList(0, limit)) : candidates;
        }
        private static String unquote(String value) {
            return value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"") || value.startsWith("'") && value.endsWith("'")) ? value.substring(1,value.length()-1) : value;
        }
        public Location location(String x, String y, String z) { return coordinates(x, y, z); }
        public Location coordinates(String x, String y, String z) {
            Location result = location.clone();
            if (x.startsWith("^") || y.startsWith("^") || z.startsWith("^")) {
                if (!(x.startsWith("^") && y.startsWith("^") && z.startsWith("^")))
                    throw new IllegalArgumentException("Mixed local coordinates");
                double yaw = Math.toRadians(location.getYaw() + 90), pitch = Math.toRadians(-location.getPitch());
                Vector forward = new Vector(Math.cos(yaw) * Math.cos(pitch), Math.sin(pitch), Math.sin(yaw) * Math.cos(pitch));
                Vector up = new Vector(Math.cos(yaw) * Math.cos(pitch + Math.PI / 2), Math.sin(pitch + Math.PI / 2), Math.sin(yaw) * Math.cos(pitch + Math.PI / 2));
                Vector left = forward.clone().crossProduct(up).multiply(-1);
                return result.add(left.multiply(local(x))).add(up.multiply(local(y))).add(forward.multiply(local(z)));
            }
            result.setX(coordinate(x, location.getX(), true));
            result.setY(coordinate(y, location.getY(), false));
            result.setZ(coordinate(z, location.getZ(), true));
            return result;
        }
        public Location coordinates(String x, String y, String z, String yaw, String pitch) {
            Location at = coordinates(x, y, z);
            at.setYaw((float) coordinate(yaw, location.getYaw(), false));
            at.setPitch((float) coordinate(pitch, location.getPitch(), false));
            return at;
        }
        private static double local(String value) { return value.length() == 1 ? 0 : Double.parseDouble(value.substring(1)); }
    }
    private static double coordinate(String value, double base, boolean center) {
        if (value.startsWith("~")) return base + (value.length() == 1 ? 0 : Double.parseDouble(value.substring(1)));
        double number = Double.parseDouble(value);
        return number + (center && !value.contains(".") ? 0.5 : 0);
    }
}
