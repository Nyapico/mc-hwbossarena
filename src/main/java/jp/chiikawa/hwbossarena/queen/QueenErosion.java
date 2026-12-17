package jp.chiikawa.hwbossarena.queen;

import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.util.Vector;

/** 被弾による最大体力減少（11-07: 技ごとのレベル・1レベルで最大体力 -per-level-health・下限 min-max-health）。保存されない属性修飾子だけを所有する。 */
final class QueenErosion implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey("hwbossarena", "queen_erosion");
    private final QueenGimmicks owner;
    private static final class State {
        final Player player;
        int stacks;
        double ratio;
        /** 11-07 付いたぶんごとに消える時刻を持つ（期限, レベル）。期限は付いた順に並ぶ。 */
        final Deque<int[]> parts = new ArrayDeque<>();
        State(Player player) { this.player = player; }
    }
    private final Map<UUID, State> states = new HashMap<>();
    QueenErosion(QueenGimmicks owner) { this.owner = owner; }

    /** 蝕み以外の装備・属性補正は含める。元のbase値を上書きしない。 */
    double originalMax(Player player) {
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);
        AttributeModifier modifier = attribute.getModifier(KEY);
        return modifier == null ? attribute.getValue() : attribute.getValue() / (1 + modifier.getAmount());
    }
    void add(Player player, int count) {
        if (count <= 0 || owner.queen() == null || !owner.eligible(player)) return;
        State state = states.computeIfAbsent(player.getUniqueId(), key -> new State(player));
        int added = Math.min(count, Math.max(0, (int)owner.n("erosion.max-stacks", 100) - state.stacks));
        if (added <= 0) return;
        state.stacks += added;
        state.parts.addLast(new int[]{owner.now() + owner.ticks("erosion.duration-seconds", 15), added});
        apply(state);
        owner.log("Erosion", "player=" + player.getName() + "|stacks=" + state.stacks + "|added=" + added
                + "|maxHealth=" + player.getAttribute(Attribute.MAX_HEALTH).getValue());
    }
    private void apply(State state) {
        Player player = state.player;
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);
        attribute.removeModifier(KEY);
        if (state.stacks > 0) {
            // 1レベルで最大体力を per-level-health 減らす。既存の全補正後の最大体力に対する割合へ直して乗算し、下限以下には減らさない。
            double max0 = attribute.getValue();
            double minus = Math.min(Math.max(0, max0 - Math.max(1, owner.n("erosion.min-max-health", 20))),
                    state.stacks * owner.n("erosion.per-level-health", 1));
            double ratio = max0 > 0 ? minus / max0 : 0;
            state.ratio = ratio;
            attribute.addTransientModifier(new AttributeModifier(KEY, -ratio, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            double max = attribute.getValue();
            if (!player.isDead() && player.getHealth() > max) player.setHealth(max);
        }
    }
    /** 11-07 レベルを戻す（一番早く消える予定のぶんから）。戻した量を返す。 */
    int reduce(Player player, int levels) {
        State state = states.get(player.getUniqueId());
        if (state == null || levels <= 0) return 0;
        int removed = 0;
        while (removed < levels && !state.parts.isEmpty()) {
            int[] part = state.parts.peekFirst();
            int take = Math.min(part[1], levels - removed);
            part[1] -= take; removed += take; state.stacks -= take;
            if (part[1] <= 0) state.parts.pollFirst();
        }
        if (state.stacks <= 0) clear(player); else apply(state);
        return removed;
    }
    void clear(Player player) {
        states.remove(player.getUniqueId());
        player.getAttribute(Attribute.MAX_HEALTH).removeModifier(KEY);
    }
    void clearAll() {
        for (State state : new ArrayList<>(states.values())) clear(state.player);
    }
    void tick(int tick) {
        for (State state : new ArrayList<>(states.values())) {
            Player player = state.player;
            if (owner.queen() == null || !owner.eligible(player)) { clear(player); continue; }
            boolean expired = false;
            while (!state.parts.isEmpty() && tick >= state.parts.peekFirst()[0]) {
                state.stacks -= state.parts.pollFirst()[1]; expired = true;
            }
            if (expired) {
                if (state.stacks <= 0) { clear(player); continue; }
                apply(state);
            }
            // 毎tick更新する星の糸とも1秒ずつ交互に表示する（tick末尾で送信）。
            if (tick % 40 >= 20) player.sendActionBar(Component.text("§5体が蝕まれている…"));
            if (tick % 10 == 0) {
                int look = (int)Math.min(6, Math.round(state.ratio / .05));
                int count = 1 + look / 3;
                Color color = Color.fromRGB(Math.max(12, 65 - look * 4), 5, Math.max(20, 95 - look * 6));
                for (int i = 0; i < count; i++) {
                    double angle = tick * .13 + i * Math.PI * 2 / count;
                    Location at = player.getLocation().add(Math.cos(angle) * .45, .45 + (i % 3) * .4, Math.sin(angle) * .45);
                    QueenParticles.emit(at, Particle.DUST, 0, -Math.sin(angle), .3, Math.cos(angle), .025,
                            new Particle.DustOptions(color, .65f));
                }
                if (look >= 5) QueenParticles.directed(player.getLocation().add(0, .7, 0), Particle.SMOKE, new Vector(0, 1, 0), .025);
            }
        }
    }
    @EventHandler public void death(PlayerDeathEvent event) { clear(event.getEntity()); }
    @EventHandler public void quit(PlayerQuitEvent event) { clear(event.getPlayer()); }
    @EventHandler public void join(PlayerJoinEvent event) { clear(event.getPlayer()); }
    @EventHandler public void world(PlayerChangedWorldEvent event) { clear(event.getPlayer()); }
    // MPB等が移動直後に保存・切断するより前に除去する。
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent event) {
        if (event.getTo() != null && !event.getFrom().getWorld().equals(event.getTo().getWorld())) clear(event.getPlayer());
    }
}
