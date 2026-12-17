package jp.chiikawa.hwbossarena.king;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import jp.chiikawa.hwbossarena.ConsoleLog;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** hw-kingdoom.sk 2203–2313. Ready/hold are consumed by HelpingSkill. */
final class GhostSkill {
    private final KingContext c;
    GhostSkill(KingContext c) { this.c = c; }
    boolean isGhost(Player p) {
        return c.fight.deadPlayers().contains(p.getUniqueId()) && p.getGameMode() == GameMode.SPECTATOR;
    }
    private Map<String, Object> state() { return c.fight.temporary(); }
    private void clearFragments() { state().keySet().removeIf(k -> k.startsWith("-hwkg::frag::")); }
    void command(CommandSender sender, String mode) {
        boolean on = mode.equalsIgnoreCase("on");
        c.fight.setSelfRevive(on);
        if (!on) clearFragments();
        c.plugin.text(sender, on ? "自己復活: 入り" : "自己復活: 切り");
    }
    private Location spot() {
        Location center = c.center();
        for (int attempt = 0; attempt < c.i("common.ghost.placement-attempts"); attempt++) {
            double a = Math.toRadians(KingContext.random(0, 360)), r = Math.sqrt(KingContext.random(0, 1)) * c.d("common.ghost.spawn-radius");
            double x = center.getX() + r * Math.cos(a), z = center.getZ() + r * Math.sin(a);
            if (c.air(x, center.getY(), z) && !c.air(x, center.getY() - 1, z)
                    && c.clearPath(center.getX(), center.getZ(), x, z))
                return new Location(c.world(), x, center.getY() + 0.6, z);
        }
        return null;
    }
    void tick() {
        if (!c.fight.active()) return;
        if (!c.fight.selfRevive()) { clearFragments(); return; }
        List<Player> ghosts = new ArrayList<>();
        for (Player p : c.world().getPlayers())
            if (isGhost(p) && !state().containsKey("-hwkg::self::" + p.getUniqueId())) ghosts.add(p);
        if (ghosts.isEmpty()) { clearFragments(); return; }
        long count = state().keySet().stream().filter(k -> k.startsWith("-hwkg::frag::")).count();
        if (count < Math.min(c.i("common.ghost.max-fragments"), ghosts.size() + c.i("common.ghost.extra-fragments"))) {
            Location at = spot();
            if (at != null) {
                long seq = ((Number) state().getOrDefault("-hwkg::seq", 0L)).longValue() + 1;
                state().put("-hwkg::seq", seq);
                state().put("-hwkg::frag::" + seq, at);
                ConsoleLog.emit("HWGHOST|frag|" + seq + "|" + KingContext.number(at.getX()) + "|"
                        + KingContext.number(at.getY()) + "|" + KingContext.number(at.getZ()));
            }
        }
        // Skript's VARIABLE_NAME_COMPARATOR orders these positive integer indices numerically.
        var order = java.util.Comparator.comparingLong((String k) -> Long.parseLong(k.substring(k.lastIndexOf(':') + 1)));
        Map<String, Player> got = new java.util.TreeMap<>(order);
        state().keySet().stream().filter(k -> k.startsWith("-hwkg::frag::")).sorted(order).forEach(key -> {
            Location at = (Location) state().get(key);
            if (jp.chiikawa.hwbossarena.ParticleBudget.keep()) c.world().spawnParticle(Particle.END_ROD, at, 3, 0.15, 0.25, 0.15, 0, null, true);
            for (Player p : ghosts) if (!got.containsKey(key) && KingContext.distance(p.getLocation(), at) <= c.d("common.ghost.pickup-radius")) got.put(key, p);
        });
        for (var entry : got.entrySet()) {
            Player p = entry.getValue();
            state().remove(entry.getKey());
            String id = p.getUniqueId().toString();
            if (state().containsKey("-hwkg::self::" + id)) continue;
            int n = ((Number) state().getOrDefault("-hwkg::n::" + id, 0)).intValue() + 1;
            state().put("-hwkg::n::" + id, n);
            double now = System.currentTimeMillis() / 1000.0;
            state().putIfAbsent("-hwkg::t0::" + id, now);
            double left = Math.floor(c.d("common.ghost.collect-seconds") - (now - ((Number) state().get("-hwkg::t0::" + id)).doubleValue()));
            p.sendActionBar(c.plugin.component("&b&l魂の欠片 &f" + n + "/5 &7（残り " + KingContext.number(left) + " 秒）"));
            p.playSound(p.getLocation(), "entity.experience_orb.pickup", org.bukkit.SoundCategory.MASTER, 1, 1.2f);
            if (n >= c.i("common.ghost.required-fragments") && !state().containsKey("-hwkg::ready::" + id)) {
                state().put("-hwkg::ready::" + id, true);
                state().remove("-hwkg::t0::" + id);
                state().remove("-hwkg::hold::" + id);
                for (Player other : c.world().getPlayers()) c.plugin.text(other, "&b&l" + p.getName()
                        + " の魂の欠片が集まった！ &f光る柱のそば 2 マス以内に生きている仲間が 3 秒いると復活できる &7（その間は殴れない）");
                KingContext.sound(p, "block.beacon.power_select", 1.5f, 1.4f);
            }
        }
    }
    void revive(Player p, Location at) {
        String id = p.getUniqueId().toString();
        c.fight.setDead(p.getUniqueId(), false);
        state().put("-hwkg::self::" + id, true);
        p.setGameMode(GameMode.SURVIVAL);
        p.setFlySpeed(0.1f);
        p.teleport(at);
        p.setHealth(KingContext.maxHealth(p) * c.d("common.ghost.revive-hp-ratio"));
        p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, c.i("common.ghost.resistance-ticks"), c.i("common.ghost.resistance-amplifier")));
        p.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, c.i("common.ghost.weakness-ticks"), c.i("common.ghost.weakness-amplifier")));
        state().remove("-hwkg::ready::" + id);
        state().remove("-hwkg::hold::" + id);
        for (Player other : c.world().getPlayers()) c.plugin.text(other, "&b&l" + p.getName()
                + " が仲間の手を借りて復活した！ &7（体力 3 割・弱体化 10 秒）");
        KingContext.sound(at, "item.totem.use", 1.5f, 1.3f);
        ConsoleLog.emit("HWGHOST|self|" + p.getName());
    }
    void cleanup() { state().keySet().removeIf(k -> k.startsWith("-hwkg::")); }
}
