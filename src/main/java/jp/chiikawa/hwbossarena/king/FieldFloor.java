package jp.chiikawa.hwbossarena.king;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import jp.chiikawa.hwbossarena.ConsoleLog;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitTask;

/** Complete hw-field.sk port. Restoration waits survive KingContext's fight cancellation. */
final class FieldFloor {
    private static final int R = 63, Z = -86, Y = 64, BACKUP_Y = -60;
    private final KingContext c;
    private final List<Row> rows = new ArrayList<>();
    private final Set<BukkitTask> tasks = new LinkedHashSet<>();
    private final List<double[]> centers = new ArrayList<>();
    private long generation;
    private jp.chiikawa.hwbossarena.Tuning fieldTuning;
    private boolean prepared, busy, ending, recovering, loaded;
    private BukkitTask timeout;
    private BukkitTask startup;
    FieldFloor(KingContext c) { this.c = c; }
    private World world() { return Bukkit.getWorld("arena"); }
    private boolean active() { return c.plugin.store().yaml().getBoolean("hwf.active"); }
    private FieldBackup backup() { return new FieldBackup(c.plugin); }
    private void later(long ticks, Runnable action) {
        var snapshot=c.plugin.tuning();
        long run = generation; BukkitTask[] handle = new BukkitTask[1];
        handle[0] = Bukkit.getScheduler().runTaskLater(c.plugin, () -> {
            tasks.remove(handle[0]); if (run == generation) c.plugin.withTuning(snapshot,()-> {action.run();return null;});
        }, ticks);
        tasks.add(handle[0]);
    }
    private void cancel() { generation++; tasks.forEach(BukkitTask::cancel); tasks.clear(); }
    void load() {
        startup = Bukkit.getScheduler().runTaskLater(c.plugin, () -> {
            prep();
            try {
                String pending = backup().legacyPending();
                boolean legacy = pending != null && !pending.equals(c.plugin.store().yaml().getString("hwf.legacy-restored"));
                if (!active() && !legacy) { loaded = true; return; }
                ConsoleLog.emit("HWFIELD|restore-on-load");
                busy = recovering = true;
                loadChunks(true);
                later(10, () -> {
                    try {
                        if (!active()) persistBackup(backup().capture(world(), BACKUP_Y), pending);
                        else backup().stage(world());
                        restoreNow();
                        loaded = true;
                    } catch (IOException e) { failure(e); }
                });
            } catch (IOException e) { failure(e); }
        }, 60);
        timeout = Bukkit.getScheduler().runTaskTimer(c.plugin, this::timeout, 40, 40);
    }
    private void failure(IOException e) {
        // Keep the durable active marker/backup. Never turn a failed recovery into a new backup.
        recovering = true;
        c.plugin.getLogger().log(java.util.logging.Level.SEVERE, "生気の陣の復旧を完了できません（退避データを保持）", e);
    }
    void prep() {
        if (world() == null) return;
        rows.clear();
        for (int dz = -R; dz <= R; dz++) {
            int hx = (int) Math.floor(Math.sqrt(R * R - dz * dz)), start = Integer.MIN_VALUE;
            for (int x = -hx; x <= hx + 1; x++) {
                boolean ok = x <= hx && !world().getBlockAt(new Location(world(), x, Y, Z + dz)).getType().isAir()
                        && world().getBlockAt(new Location(world(), x, Y + 1, Z + dz)).getType().isAir();
                if (ok && start == Integer.MIN_VALUE) start = x;
                else if (!ok && start != Integer.MIN_VALUE) { rows.add(new Row(start, x - 1, Z + dz)); start = Integer.MIN_VALUE; }
            }
        }
        prepared = true;
        ConsoleLog.emit("HWFIELD|prep|" + rows.size());
    }
    boolean command(String[] args) {
        if (args.length < 1) return false;
        String mode = args[0].toLowerCase(java.util.Locale.ROOT);
        String arg = args.length < 2 ? null : String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
        switch (mode) {
            case "start" -> { if (loaded && prepared && !active() && !busy && !recovering) start(arg); }
            case "end" -> end();
            case "restore" -> restore();
            case "prep" -> prep();
            default -> { /* Unknown text is a no-op in the source. */ }
        }
        return true;
    }
    private void start(String arg) {
        busy = true; ending = false; fieldTuning=c.plugin.tuning(); centers.clear();
        if (arg != null) for (String entry : arg.split(";")) {
            String[] p = entry.split(",");
            try {
                double x = Double.parseDouble(p[0]), z = Double.parseDouble(p[1]);
                if (Double.isFinite(x) && Double.isFinite(z)) centers.add(new double[]{x, z});
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException ignored) { /* Invalid circle cannot exclude blocks. */ }
        }
        loadChunks(true);
        later(10, () -> {
            cloneAll(Y, BACKUP_Y);
            later(1, () -> {
                int bad = 0;
                // Skript 2.16 VariablesMap compares positive integer indices numerically.
                for (Row row : rows.subList(0, Math.min(12, rows.size()))) {
                    if (world().getBlockAt(new Location(world(), row.x1, Y, row.z)).getType()
                            != world().getBlockAt(new Location(world(), row.x1, BACKUP_Y, row.z)).getType()) bad++;
                }
                if (bad > 0) {
                    ConsoleLog.emit("HWFIELD|abort|backup-mismatch|" + bad);
                    loadChunks(false); busy = false; return;
                }
                try { persistBackup(backup().capture(world(), BACKUP_Y), null); }
                catch (IOException e) { failure(e); return; }
                ConsoleLog.emit("HWFIELD|start|" + (arg == null ? "-" : arg));
                fill(0);
            });
        });
    }
    private void persistBackup(FieldBackup.Snapshot snapshot, String legacy) {
        var yaml = c.plugin.store().yaml();
        yaml.set("hwf.sha256", snapshot.sha()); yaml.set("hwf.structure-voids", snapshot.voids());
        yaml.set("hwf.active", true); yaml.set("hwf.since", System.currentTimeMillis());
        yaml.set("hwf.legacy-pending", legacy);
        c.plugin.store().save();
    }
    private void fill(int k) {
        while (k <= R) {
            if (ending) return;
            for (Row row : rows) if (Math.abs(row.z - Z) == k) fillRow(row);
            k++;
            if (k % 3 == 0) { int next = k; later(1, () -> fill(next)); return; }
        }
        busy = false;
    }
    private void fillRow(Row row) {
        int a = row.x1; TreeMap<Integer, Integer> excluded = new TreeMap<>();
        for (double[] center : centers) {
            double dz = row.z + 0.5 - center[1];
            if (Math.abs(dz) < fieldTuning.d("king.lifefield.safe-radius")) {
                double h = Math.sqrt(Math.pow(fieldTuning.d("king.lifefield.safe-radius"),2) - dz * dz);
                int e1 = (int) Math.ceil(center[0] - h - 0.5), e2 = (int) Math.floor(center[0] + h - 0.5);
                if (e1 <= e2) excluded.put(e1, e2);
            }
        }
        for (var ex : excluded.entrySet()) {
            if (ex.getKey() > a) { int b = Math.min(ex.getKey() - 1, row.x2); if (b >= a) fillSegment(a, b, row.z); }
            a = Math.max(a, ex.getValue() + 1);
        }
        if (a <= row.x2) fillSegment(a, row.x2, row.z);
    }
    private void fillSegment(int a, int b, int z) { c.plugin.dispatch("fill " + a + " 64 " + z + " " + b + " 64 " + z + " minecraft:red_wool"); }
    void end() {
        if (!active() || ending || recovering) return;
        ending = busy = true;
        later(2, () -> unfill(R));
    }
    private void unfill(int k) {
        while (k >= 0) {
            for (Row row : rows) if (Math.abs(row.z - Z) == k)
                c.plugin.dispatch("clone " + row.x1 + " -60 " + row.z + " " + row.x2 + " -60 " + row.z + " " + row.x1 + " 64 " + row.z);
            k--;
            if (k % 3 == 0) { int next = k; later(1, () -> unfill(next)); return; }
        }
        restore();
    }
    private void restore() {
        if (world() == null) return;
        cancel(); ending = busy = recovering = true; loadChunks(true);
        later(10, () -> {
            try { if (active()) backup().stage(world()); restoreNow(); loaded = true; }
            catch (IOException e) { failure(e); }
        });
    }
    private void restoreNow() throws IOException {
        cloneAll(BACKUP_Y, Y);
        // dispatchCommand only reports command dispatch, not clone's success. Do not discard
        // the recovery marker if an unloaded chunk or another command failure left the floor.
        for (int x = -R; x <= R; x++) for (int z = Z - R; z <= Z + R; z++) {
            String floor = world().getBlockAt(new Location(world(), x, Y, z)).getBlockData().getAsString();
            String copy = world().getBlockAt(new Location(world(), x, BACKUP_Y, z)).getBlockData().getAsString();
            if (!floor.equals(copy)) throw new IOException("生気の陣の床の復元結果が一致しません");
        }
        var yaml = c.plugin.store().yaml();
        String pending = yaml.getString("hwf.legacy-pending");
        if (pending != null) yaml.set("hwf.legacy-restored", pending);
        yaml.set("hwf.active", null); yaml.set("hwf.since", null); yaml.set("hwf.legacy-pending", null);
        c.plugin.store().save();
        busy = ending = recovering = false;
        loadChunks(false);
        ConsoleLog.emit("HWFIELD|restored");
    }
    private void cloneAll(int from, int to) {
        c.plugin.dispatch("clone -95 " + from + " -181 -1 " + from + " 9 -95 " + to + " -181");
        c.plugin.dispatch("clone 0 " + from + " -181 95 " + from + " 9 0 " + to + " -181");
    }
    private void loadChunks(boolean on) {
        c.plugin.dispatch("forceload " + (on ? "add" : "remove") + " -95 -181 95 9");
        // Tickets also guarantee the correct world for structure I/O, independent of the console world.
        if (world() != null) for (int x = -95 >> 4; x <= 95 >> 4; x++) for (int z = -181 >> 4; z <= 9 >> 4; z++) {
            if (on) world().addPluginChunkTicket(x, z, c.plugin);
            else world().removePluginChunkTicket(x, z, c.plugin);
        }
    }
    private void timeout() {
        if (active() && !busy && System.currentTimeMillis() - c.plugin.store().yaml().getLong("hwf.since") > (fieldTuning==null?c.plugin.tuning():fieldTuning).i("king.lifefield.floor-timeout-ms")) {
            ConsoleLog.emit("HWFIELD|restore-timeout"); c.plugin.dispatch("hwfield end");
        }
    }
    void cleanup(boolean wipe) {
        if (active()) { if (!wipe) end(); }
        else if (busy && !recovering) { cancel(); busy = ending = false; loadChunks(false); }
    }
    void shutdown() {
        if (timeout != null) timeout.cancel();
        if (startup != null) startup.cancel();
        cancel();
        if (active() && world() != null) {
            loadChunks(true);
            try { backup().stage(world()); restoreNow(); }
            catch (IOException e) { failure(e); loadChunks(false); }
        } else if (busy) { busy = ending = false; loadChunks(false); }
    }
    private record Row(int x1, int x2, int z) {}
}
