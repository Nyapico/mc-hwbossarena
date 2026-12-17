package jp.chiikawa.hwbossarena;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 11-08 討伐の記録（plugins/HwBossArena/kills.jsonl・1 行 1 件）と /hwboss ranking。練習モードの戦闘は順位に入れない。 */
public final class KillRecords {
    public record Kill(String boss, long startMs, long durationMs, List<String> players, boolean practice) {}
    private final HwBossArena plugin;
    private final File file;

    KillRecords(HwBossArena plugin) { this.plugin = plugin; this.file = new File(plugin.getDataFolder(), "kills.jsonl"); }

    public void add(Kill k) {
        StringBuilder sb = new StringBuilder("{\"boss\":\"").append(esc(k.boss())).append("\",\"startMs\":").append(k.startMs())
                .append(",\"durationMs\":").append(k.durationMs()).append(",\"players\":[");
        for (int i = 0; i < k.players().size(); i++) sb.append(i > 0 ? "," : "").append('"').append(esc(k.players().get(i))).append('"');
        sb.append("],\"practice\":").append(k.practice()).append(",\"source\":\"jar\"}\n");
        try {
            file.getParentFile().mkdirs();
            Files.writeString(file.toPath(), sb.toString(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) { plugin.getLogger().warning("kills.jsonl に書けません: " + e.getMessage()); }
        ConsoleLog.emit("HWKILL|" + k.boss() + "|" + k.durationMs() + "|" + String.join(",", k.players()) + "|practice=" + k.practice());
    }

    private static String esc(String s) { return s.replace("\\", "\\\\").replace("\"", "\\\""); }
    private static final Pattern STR = Pattern.compile("\"(boss)\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern NUM = Pattern.compile("\"(startMs|durationMs)\"\\s*:\\s*(\\d+)");
    private static final Pattern PLAYERS = Pattern.compile("\"players\"\\s*:\\s*\\[([^\\]]*)\\]");
    private static final Pattern PRACTICE = Pattern.compile("\"practice\"\\s*:\\s*(true|false)");

    public List<Kill> all() {
        List<Kill> out = new ArrayList<>();
        // 11-08 もう一方の闘技場の記録（外部の hwboss-ranking.py が kills-other.jsonl に写す）も合わせる
        for (File f : List.of(file, new File(file.getParentFile(), "kills-other.jsonl"))) read(f, out);
        return out;
    }

    private void read(File src, List<Kill> out) {
        if (!src.exists()) return;
        try {
            for (String line : Files.readAllLines(src.toPath(), StandardCharsets.UTF_8)) {
                if (line.isBlank()) continue;
                Matcher b = STR.matcher(line), p = PLAYERS.matcher(line), pr = PRACTICE.matcher(line), n = NUM.matcher(line);
                if (!b.find()) continue;
                long start = 0, dur = -1;
                while (n.find()) { if (n.group(1).equals("startMs")) start = Long.parseLong(n.group(2)); else dur = Long.parseLong(n.group(2)); }
                List<String> players = new ArrayList<>();
                if (p.find()) for (String s : p.group(1).split(",")) { s = s.trim(); if (s.length() >= 2) players.add(s.substring(1, s.length() - 1)); }
                boolean practice = pr.find() && pr.group(1).equals("true");
                if (dur > 0) out.add(new Kill(b.group(2), start, dur, players, practice));
            }
        } catch (IOException e) { plugin.getLogger().warning(src.getName() + " を読めません: " + e.getMessage()); }
    }

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MM/dd HH:mm").withZone(ZoneId.of("Asia/Tokyo"));

    public List<String> ranking(int top) {
        List<String> lines = new ArrayList<>();
        List<Kill> kills = all().stream().filter(k -> !k.practice() && !k.players().isEmpty()).toList();
        lines.add("§6§l【ボス討伐タイム】§r§7（練習モードは除く）");
        for (String boss : List.of("king", "queen")) {
            BossDef def = plugin.boss(boss);
            String name = def == null ? boss : def.name();
            List<Kill> sorted = kills.stream().filter(k -> k.boss().equals(boss)).sorted(Comparator.comparingLong(Kill::durationMs)).limit(top).toList();
            lines.add("§e" + name);
            if (sorted.isEmpty()) { lines.add("§7  まだ討伐されていません"); continue; }
            int rank = 1;
            for (Kill k : sorted) {
                long s = k.durationMs() / 1000;
                String who = k.players().size() <= 6 ? String.join("、", k.players())
                        : String.join("、", k.players().subList(0, 6)) + " ほか" + (k.players().size() - 6) + "人";
                lines.add(String.format("§f  %d位 §a%d:%02d §7(%s・%d人) §f%s", rank++, s / 60, s % 60,
                        WHEN.format(Instant.ofEpochMilli(k.startMs())), k.players().size(), who));
            }
        }
        return lines;
    }
}
