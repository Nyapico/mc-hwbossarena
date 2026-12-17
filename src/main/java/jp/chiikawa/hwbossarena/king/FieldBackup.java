package jp.chiikawa.hwbossarena.king;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import jp.chiikawa.hwbossarena.HwBossArena;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;

/** Crash recovery for the complete 191×1×191 layer, including block entities and air. */
final class FieldBackup {
    private final HwBossArena plugin;
    private final Path file;
    FieldBackup(HwBossArena plugin) { this.plugin = plugin; file = plugin.getDataFolder().toPath().resolve("field-floor.nbt"); }
    Snapshot capture(World world, int y) throws IOException {
        Structure structure = Bukkit.getStructureManager().createStructure();
        structure.fill(new Location(world, -95, y, -181), new BlockVector(191, 1, 191), false);
        // CraftStructure.fill deliberately omits structure_void. Preserve those cells separately.
        List<Integer> voids = new ArrayList<>();
        for (int x = 0; x < 191; x++) for (int z = 0; z < 191; z++)
            if (world.getBlockAt(new Location(world, x - 95, y, z - 181)).getType() == Material.STRUCTURE_VOID) voids.add(x * 191 + z);
        Path tmp = file.resolveSibling("field-floor.nbt.tmp");
        Files.createDirectories(file.getParent());
        try (var output = Files.newOutputStream(tmp)) { Bukkit.getStructureManager().saveStructure(output, structure); }
        try (FileChannel channel = FileChannel.open(tmp, StandardOpenOption.WRITE)) { channel.force(true); }
        try { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException e) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING); }
        return new Snapshot(digest(Files.readAllBytes(file)), voids);
    }
    void stage(World world) throws IOException {
        String expected = plugin.store().yaml().getString("hwf.sha256");
        if (expected == null || !Files.isRegularFile(file) || !expected.equals(digest(Files.readAllBytes(file))))
            throw new IOException("生気の陣の退避ファイルが欠落または破損しています: " + file);
        Structure structure;
        try (var input = Files.newInputStream(file)) { structure = Bukkit.getStructureManager().loadStructure(input); }
        if (structure == null || !new BlockVector(191, 1, 191).equals(structure.getSize()))
            throw new IOException("生気の陣の退避サイズが一致しません");
        List<Integer> voids = plugin.store().yaml().getIntegerList("hwf.structure-voids");
        for (int packed : voids) if (packed < 0 || packed >= 191 * 191) throw new IOException("生気の陣の補助退避座標が範囲外です");
        structure.place(new Location(world, -95, -60, -181), false, StructureRotation.NONE, Mirror.NONE, 0, 1, new java.util.Random());
        for (int packed : voids) world.getBlockAt(new Location(world, packed / 191 - 95, -60, packed % 191 - 181)).setType(Material.STRUCTURE_VOID, false);
    }
    record Snapshot(String sha, List<Integer> voids) {}
    static String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }
    /** Only hwf records are read; unrelated variables and the source files are never written/logged. */
    String legacyPending() throws IOException {
        File plugins = plugin.getDataFolder().getAbsoluteFile().getParentFile();
        Path skript = plugins.toPath().resolve("Skript"), config = skript.resolve("config.sk");
        List<Path> databases = new ArrayList<>();
        if (!Files.exists(config)) databases.add(skript.resolve("variables.csv"));
        else {
            String type = null, pattern = ".*", name = null;
            for (String raw : Files.readAllLines(config)) {
                String line = raw.strip();
                if (line.startsWith("#")) continue;
                if (line.startsWith("type:")) {
                    addDatabase(databases, plugins.getParentFile().toPath(), type, pattern, name);
                    type = scalar(line); pattern = ".*"; name = null;
                } else if (line.startsWith("pattern:")) pattern = scalar(line);
                else if (line.startsWith("file:")) name = scalar(line);
            }
            addDatabase(databases, plugins.getParentFile().toPath(), type, pattern, name);
        }
        // Skript checks databases in declaration order. The first matching CSV owns this key.
        for (Path db : databases) {
            if (!Files.exists(db)) continue;
            return legacyPending(db);
        }
        return null;
    }
    private static void addDatabase(List<Path> list, Path server, String type, String pattern, String name) {
        if ("CSV".equalsIgnoreCase(type) && name != null && Pattern.matches(pattern, "hwf::active")) list.add(server.resolve(name).normalize());
    }
    private static String scalar(String line) {
        String value = line.substring(line.indexOf(':') + 1).strip();
        if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\"")) || (value.startsWith("'") && value.endsWith("'")))) return value.substring(1, value.length() - 1);
        return value;
    }
    static String legacyPending(Path db) throws IOException {
        String active = null, since = "";
        try (var reader = Files.newBufferedReader(db)) {
            String line;
            while ((line = reader.readLine()) != null) {
                // Filter before parsing: do not retain any unrelated values.
                String key = line.stripLeading().toLowerCase(java.util.Locale.ROOT);
                if (!key.startsWith("hwf::") && !key.startsWith("\"hwf::")) continue;
                List<String> cells = csv(line);
                if (cells.size() != 3) continue;
                if (cells.get(0).equalsIgnoreCase("hwf::active")) active = cells.get(1).equalsIgnoreCase("boolean") ? cells.get(2) : null;
                if (cells.get(0).equalsIgnoreCase("hwf::since")) since = cells.get(1) + ":" + cells.get(2);
            }
        }
        // FlatFileStorage strips the Yggdrasil header; boolean true is one byte (01).
        return "01".equals(active) || "true".equalsIgnoreCase(active)
                ? digest((db.toAbsolutePath().normalize() + "\n" + active + "\n" + since).getBytes(java.nio.charset.StandardCharsets.UTF_8)) : null;
    }
    private static List<String> csv(String line) {
        List<String> values = new ArrayList<>(); StringBuilder value = new StringBuilder(); boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') { value.append('"'); i++; }
                else quoted = !quoted;
            } else if (ch == ',' && !quoted) { values.add(value.toString().strip()); value.setLength(0); }
            else value.append(ch);
        }
        values.add(value.toString().strip()); return values;
    }
}
