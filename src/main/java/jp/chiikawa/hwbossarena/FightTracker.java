package jp.chiikawa.hwbossarena;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

/** One fight's shared state, spectator lifecycle, target selection and wire logs. */
public final class FightTracker implements Listener {
    private final HwBossArena plugin;
    private final TrueDamage trueDamage;
    private final Set<UUID> dead = new LinkedHashSet<>();
    // Stored in Skript hearts, multiplied by two only when HWPDMG is emitted.
    private final Map<UUID, Double> damage = new LinkedHashMap<>();
    // Shared, nonpersistent stage-two skill state. Keys retain their Skript variable names.
    private final Map<String, Object> temporary = new LinkedHashMap<>();
    private final Map<String, Supplier<String>> stateFields = new LinkedHashMap<>();
    private boolean active;
    private boolean selfRevive;
    private UUID kingId;
    private long seen;
    private long started;
    private Method skriptString;
    private Method skriptEntity;
    private Method skriptSuperType;

    public FightTracker(HwBossArena plugin) {
        this.plugin = plugin;
        this.trueDamage = new TrueDamage(plugin, this);
    }

    public void load() {
        var yaml = plugin.store().yaml();
        active = yaml.getBoolean("hwk.active");
        selfRevive = yaml.getBoolean("hwkg.selfrevive");
        var section = yaml.getConfigurationSection("hwk.dead");
        if (section != null) for (String key : section.getKeys(false)) {
            try { if (section.getBoolean(key)) dead.add(UUID.fromString(key)); }
            catch (IllegalArgumentException ignored) { /* An invalid saved key cannot name a player. */ }
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::heartbeat, 300, 300);
        Bukkit.getScheduler().runTaskTimer(plugin, this::checkWipe, 40, 40);
        Bukkit.getScheduler().runTaskTimer(plugin, this::logPlayers, 20, 20);
        // Optional bridge only for Skript's exact localized entity/cause rendering.
        Bukkit.getScheduler().runTask(plugin, this::loadSkriptFormatting);
    }

    private BossDef boss() {
        BossDef selected = plugin.controller().boss();
        return selected == null ? plugin.boss("king") : selected;
    }

    private Location center() { return boss().location(plugin.controller().world().getName()); }
    private World world() { return plugin.controller().world(); }

    public void start(UUID uuid) {
        if (plugin.queen() != null) plugin.queen().cleanup(false);
        active = true;
        seen = started = System.currentTimeMillis();
        kingId = uuid;
        dead.clear();
        damage.clear();
        for (String prefix : List.of("-hwkr::on", "-hwkr::c", "-hwkr::last", "-hwkr::used", "-hwkg::frag", "-hwkg::n", "-hwkg::self"))
            temporary.keySet().removeIf(key -> key.equals(prefix) || key.startsWith(prefix + "::"));
        save();
    }

    public void alive() { seen = System.currentTimeMillis(); }

    public void release() {
        // HWQ_CLEANUPのend再入で、wipeの観戦者回収・hub転送を横取りしない。
        if (plugin.queen() != null && plugin.queen().cleaning()) return;
        if (active) {
            damage.keySet().stream().sorted(java.util.Comparator.comparing(UUID::toString)).forEach(uuid -> {
                double amount = damage.get(uuid);
                String name = Bukkit.getOfflinePlayer(uuid).getName();
                ConsoleLog.emit("HWPDMG|" + (name == null ? uuid : name) + "|" + ConsoleLog.number(amount * 2));
            });
            ConsoleLog.emit("HWEND|");
        }
        active = false;
        if (plugin.queen() != null) plugin.queen().cleanup(true);
        if (plugin.king() != null) plugin.king().cleanup(false);
        temporary.remove("-hwk::shield");
        temporary.remove("-hwkr::on");
        temporary.remove("-hwkr::c");
        setLocked(false);
        for (Player player : Bukkit.getOnlinePlayers()) if (dead.remove(player.getUniqueId())) {
            player.setGameMode(GameMode.SURVIVAL);
            player.setFlySpeed(0.1f);
            if (world() != null) player.teleport(world().getSpawnLocation());
            plugin.text(player, "&7" + boss().shortName() + "との戦いが終わった。観戦を解いた。");
        }
        save();
    }

    public void slain() {
        if (Boolean.TRUE.equals(temporary.get("-hwk::slain"))) return;
        temporary.put("-hwk::slain", true);
        ConsoleLog.emit("HWBOSS:slain");
        // 11-08 討伐タイムの記録（/hwboss ranking）
        if (plugin.kills() != null && started > 0) {
            List<String> names = new ArrayList<>();
            for (UUID id : damage.keySet()) { String n = Bukkit.getOfflinePlayer(id).getName(); names.add(n == null ? id.toString() : n); }
            boolean practice = plugin.testMode() != null && (plugin.testMode().fightPractice() || plugin.testMode().globalOn());
            plugin.kills().add(new KillRecords.Kill(boss().id(), started, System.currentTimeMillis() - started, names, practice));
        }
        if (world() != null) for (Player player : world().getPlayers()) {
            plugin.text(player, "&6&l" + boss().name() + "が討伐された！");
            player.sendTitle(ChatColor.translateAlternateColorCodes('&', "&6&l討伐成功"),
                ChatColor.translateAlternateColorCodes('&', "&7" + boss().name() + "を倒した"), 10, 80, 20);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> temporary.remove("-hwk::slain"), 200);
    }

    public List<Player> arenaPlayers() {
        List<Player> players = new ArrayList<>();
        if (world() == null) return players;
        Location center = center();
        double radius = plugin.controller().radius();
        for (Player player : world().getPlayers())
            if (TrueDamage.playable(player) && player.getLocation().distance(center) <= radius) players.add(player);
        return players;
    }

    public List<Player> seenPlayers() {
        List<Player> players = arenaPlayers();
        players.removeIf(player -> player.getScoreboardTags().contains("hwpot_hide"));
        return players;
    }

    public Entity findKing(UUID uuid) { return uuid == null ? null : plugin.bossEntity(boss(), uuid); }

    public void target(UUID uuid) {
        Entity entity = findKing(uuid);
        if (!(entity instanceof Mob mob)) return;
        List<Player> players = seenPlayers();
        Location revive = reviveCenter();
        if (revive != null) {
            List<Player> inner = new ArrayList<>();
            for (Player player : players) {
                double x = player.getLocation().getX() - revive.getX();
                double z = player.getLocation().getZ() - revive.getZ();
                if (x * x + z * z <= 9) inner.add(player);
            }
            if (!inner.isEmpty()) players = inner;
        }
        double best = 9999;
        Player target = null;
        for (Player player : players) if (player.getWorld().equals(entity.getWorld())) {
            double distance = player.getLocation().distance(entity.getLocation());
            if (distance < best) { best = distance; target = player; }
        }
        if (target != null) mob.setTarget(target);
    }

    private void heartbeat() {
        if (active && (seen == 0 || System.currentTimeMillis() - seen > plugin.tuning().i("common.fight.release-timeout-ms"))) release();
    }

    private void checkWipe() {
        if (!active) return;
        if (started == 0) started = System.currentTimeMillis();
        if (System.currentTimeMillis() - started > plugin.tuning().i("common.fight.wipe-grace-ms") && arenaPlayers().isEmpty()) wipe();
    }

    public void wipe() {
        active = false;
        if (plugin.queen() != null) plugin.queen().cleanup(true);
        temporary.remove("-hwk::shield");
        temporary.remove("-hwkr::on");
        temporary.remove("-hwkr::c");
        for (int i = 1; i <= 16; i++) plugin.dispatch("team remove hwchain" + i);
        if (plugin.king() != null) plugin.king().cleanup(true);
        setLocked(false);
        started = 0;
        save();
        BossDef current = boss();
        if (world() != null) for (Player player : world().getPlayers())
            plugin.text(player, "<dark red><bold>全滅した……<reset><gray> " + current.name() + "は闇へ還っていった。");
        plugin.cleanup(current);
        temporary.remove("-hwks::main");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) if (dead.remove(player.getUniqueId())) {
                player.setGameMode(GameMode.SURVIVAL);
                player.setFlySpeed(0.1f);
                plugin.text(player, "<gray>hub へ戻ります。");
                plugin.hub(player);
            }
            save();
        }, plugin.tuning().i("common.fight.wipe-delay-ticks"));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        if (!active) return;
        Player player = event.getEntity();
        if (world() != null && player.getWorld().equals(world())
                && player.getLocation().distance(center()) <= plugin.controller().radius() + 10) {
            dead.add(player.getUniqueId());
            save();
        }
        EntityDamageEvent last = player.getLastDamageCause();
        ConsoleLog.emit("HWDEATH|" + player.getName() + "|" + (last == null ? "<none>" : cause(last.getCause())));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (!active || !dead.contains(player.getUniqueId())) return;
        // Like Skript wait: the conditions above are checked before waiting, not after it.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            player.setGameMode(GameMode.SPECTATOR);
            player.setFlySpeed(0.04f);
            if (world() != null) player.teleport(center().add(0, 12, 0));
            if (boss().id().equals("queen")) plugin.text(player, "&7亡霊となった…戦いを見届けよ。");
            else if (selfRevive)
                plugin.text(player, "&7亡霊になった。&f床の光る欠片を 30 秒以内に 5 つ集め、生きている仲間に 2 マス以内で 3 秒そばにいてもらうと 1 回だけ復活できる（体力 3 割・弱体化 10 秒）。&7復活の円に入ると儀式が速く進み、魂の行列の魂に近づくと祓える。");
            else plugin.text(player, "&7亡霊になった。&7復活の円に入ると儀式が速く進み、魂の行列の魂に近づくと祓える。");
        }, 1);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!dead.contains(player.getUniqueId()) || active) return;
        dead.remove(player.getUniqueId());
        save();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            player.setGameMode(GameMode.SURVIVAL);
            player.setFlySpeed(0.1f);
            if (world() != null) player.teleport(world().getSpawnLocation());
        }, 1);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (dead.contains(player.getUniqueId()) && player.getGameMode() == GameMode.SPECTATOR)
            player.setGameMode(GameMode.SURVIVAL);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBossDamage(EntityDamageByEntityEvent event) {
        if (kingId != null && event.getEntity().getUniqueId().equals(kingId)
                && plugin.bossEntity(boss(), kingId) != null) {
            Entity attacker = attacker(event);
            if (attacker instanceof Player player && !boss().id().equals("queen")) {
                damage.merge(player.getUniqueId(), event.getDamage() / 2, Double::sum);
                if (plugin.king() != null) plugin.king().shieldDamage(event, player);
            }
        }
        // Skript snapshots cancellation once per priority before running these triggers in order.
        // A shield/shelter cancellation here must still allow the later helping action bar.
        if (plugin.king() != null) plugin.king().guardDamage(event);
    }

    /** 女王は鏡・MMの取消確定後に集計する。HP/2の保存形式は大王と共通。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onQueenBossDamage(EntityDamageByEntityEvent event) {
        if (!active || !boss().id().equals("queen") || kingId == null
                || !kingId.equals(event.getEntity().getUniqueId()) || findKing(kingId) == null) return;
        if (attacker(event) instanceof Player player)
            damage.merge(player.getUniqueId(), event.getDamage() / 2, Double::sum);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!active || inTrue() || !(event.getEntity() instanceof Player player) || player.getHealth() <= 0) return;
        Entity attacker = attacker(event);
        String who = attacker == null ? "-" : attacker.getName();
        String type = attacker == null ? "-" : entityType(attacker);
        String skill = attacker == null ? (source() == null ? "-" : source()) : "melee";
        ConsoleLog.emit("HWDMG|" + player.getName() + "|" + who + "|" + type + "|" + skill + "|" + cause(event.getCause())
            + "|" + ConsoleLog.number(event.getDamage()) + "|" + ConsoleLog.number(event.getFinalDamage())
            + "|" + ConsoleLog.number(player.getHealth()) + "|" + ConsoleLog.number(maxHealth(player)));
    }

    private static Entity attacker(EntityDamageEvent event) {
        if (!(event instanceof EntityDamageByEntityEvent byEntity)) return null;
        Entity damager = byEntity.getDamager();
        if (damager instanceof Projectile projectile) return projectile.getShooter() instanceof Entity entity ? entity : null;
        return damager;
    }

    public void logTrue(Player player, double damage, String why) {
        if (active) ConsoleLog.emit("HWTRUE|" + player.getName() + "|" + why + "|" + ConsoleLog.number(damage)
            + "|" + ConsoleLog.number(player.getHealth()) + "|" + ConsoleLog.number(maxHealth(player)));
    }

    public void log(String kind, String text) {
        if (!active) return;
        if (kind.equals("cast")) ConsoleLog.emit("HWCAST|" + text);
        else if (kind.equals("state")) ConsoleLog.emit("HWSTATE|" + text);
    }

    private void logPlayers() {
        if (!active || world() == null) return;
        Entity king = findKing(kingId);
        List<String> players = new ArrayList<>();
        // Skript's all players expression preserves the server's online-player order.
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.getWorld().equals(world())) continue;
            int alive = TrueDamage.playable(player) ? 1 : dead.contains(player.getUniqueId()) ? 0 : -1;
            if (alive == -1) continue;
            long distance = king == null ? -1 : Math.round(player.getLocation().distance(king.getLocation()));
            players.add(player.getName() + ":" + Math.round(player.getHealth()) + ":" + Math.round(maxHealth(player)) + ":" + alive + ":" + distance);
        }
        ConsoleLog.emit("HWSTATE2|players=" + String.join(";", players) + stateSuffix());
    }

    /** 各技が鮮度判定込みのHWSTATE2欄を登録する。nullはSkriptの未設定値へ戻す。 */
    public void registerStateField(String field, Supplier<String> supplier) {
        if (!List.of("share", "ghost", "mark", "chain", "souls", "revive", "revivec").contains(field))
            throw new IllegalArgumentException("HWSTATE2 field: " + field);
        stateFields.put(field, java.util.Objects.requireNonNull(supplier));
    }

    public String stateSuffix() {
        StringBuilder result = new StringBuilder();
        for (String field : List.of("share", "ghost", "mark", "chain", "souls", "revive", "revivec")) {
            String fallback = switch (field) {
                case "souls" -> "-1";
                case "revive" -> reviveCenter() == null ? "-1" : "0";
                case "revivec" -> reviveCenter() == null ? "-" : Math.round(reviveCenter().getX()) + "," + Math.round(reviveCenter().getZ());
                default -> "-";
            };
            Supplier<String> supplier = stateFields.get(field);
            String value = supplier == null ? null : supplier.get();
            result.append('|').append(field).append('=').append(value == null ? fallback : value);
        }
        return result.toString();
    }

    public static double maxHealth(Player player) { return player.getAttribute(Attribute.MAX_HEALTH).getValue(); }

    private void save() {
        var yaml = plugin.store().yaml();
        yaml.set("hwk.active", active ? true : null);
        yaml.set("hwk.dead", null);
        for (UUID uuid : dead) yaml.set("hwk.dead." + uuid, true);
        yaml.set("hwkg.selfrevive", selfRevive ? true : null);
        plugin.store().save();
    }

    public boolean active() { return active; }
    public UUID kingId() { return kingId; }
    public void setKingId(UUID uuid) { kingId = uuid; }
    public boolean locked() { return Boolean.TRUE.equals(temporary.get("-hwk::lock")); }
    public void setLocked(boolean locked) { if (locked) temporary.put("-hwk::lock", true); else temporary.remove("-hwk::lock"); }
    public boolean inTrue() { return Boolean.TRUE.equals(temporary.get("-hwk::intrue")); }
    public void setInTrue(boolean value) { if (value) temporary.put("-hwk::intrue", true); else temporary.remove("-hwk::intrue"); }
    public String source() { return (String) temporary.get("-hwk::src"); }
    public void setSource(String source) { if (source == null) temporary.remove("-hwk::src"); else temporary.put("-hwk::src", source); }
    public Location reviveCenter() { return (Location) temporary.get("-hwkr::c"); }
    public void setReviveCenter(Location center) { if (center == null) temporary.remove("-hwkr::c"); else temporary.put("-hwkr::c", center); }
    public boolean selfRevive() { return selfRevive; }
    public void setSelfRevive(boolean value) { selfRevive = value; save(); }
    public Set<UUID> deadPlayers() { return Collections.unmodifiableSet(dead); }
    public void setDead(UUID uuid, boolean value) { if (value) dead.add(uuid); else dead.remove(uuid); save(); }
    public Map<UUID, Double> damage() { return damage; }
    public Map<String, Object> temporary() { return temporary; }
    public TrueDamage trueDamage() { return trueDamage; }

    private void loadSkriptFormatting() {
        var skript = Bukkit.getPluginManager().getPlugin("Skript");
        if (skript == null || !skript.isEnabled()) return;
        try {
            ClassLoader loader = skript.getClass().getClassLoader();
            skriptString = loader.loadClass("ch.njol.skript.registrations.Classes").getMethod("toString", Object.class);
            Class<?> entityData = loader.loadClass("ch.njol.skript.entity.EntityData");
            skriptEntity = entityData.getMethod("fromEntity", Entity.class);
            skriptSuperType = entityData.getMethod("getSuperType");
        } catch (ReflectiveOperationException ignored) { skriptString = skriptEntity = skriptSuperType = null; }
    }

    private String entityType(Entity entity) {
        if (skriptEntity != null) try {
            Object data = skriptEntity.invoke(null, entity);
            return String.valueOf(skriptSuperType.invoke(data));
        } catch (ReflectiveOperationException ignored) { /* Standalone English equivalent below. */ }
        return switch (entity.getType()) {
            case ZOMBIFIED_PIGLIN -> "zombie pigman";
            case ZOMBIE_HORSE -> "undead horse";
            case GUARDIAN -> "normal guardian";
            case ITEM -> "dropped item";
            case EXPERIENCE_BOTTLE -> "bottle of enchanting";
            case FISHING_BOBBER -> "fish hook";
            case SPLASH_POTION, LINGERING_POTION -> "thrown potion";
            case MINECART, CHEST_MINECART, COMMAND_BLOCK_MINECART, FURNACE_MINECART,
                 HOPPER_MINECART, SPAWNER_MINECART, TNT_MINECART -> "minecart";
            case TNT -> "TNT";
            case FIREWORK_ROCKET -> "firework rocket";
            case SNOW_GOLEM -> "snow golem";
            case MOOSHROOM -> "mooshroom";
            default -> entity.getType().name().toLowerCase(Locale.ENGLISH).replace('_', ' ');
        };
    }

    private String cause(EntityDamageEvent.DamageCause cause) {
        if (skriptString != null) try { return (String) skriptString.invoke(null, cause); }
        catch (ReflectiveOperationException ignored) { /* Same first aliases as Skript 2.16 default.lang. */ }
        return switch (cause) {
            case ENTITY_ATTACK -> "attack";
            case ENTITY_SWEEP_ATTACK -> "sweep attack";
            case FIRE_TICK -> "burning";
            case MAGIC -> "potion";
            case DRAGON_BREATH -> "dragon's breath";
            case FLY_INTO_WALL -> "hitting wall while flying";
            case HOT_FLOOR -> "magma";
            case CUSTOM -> "unknown";
            default -> cause.name().toLowerCase(Locale.ENGLISH).replace('_', ' ');
        };
    }
}
