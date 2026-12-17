package jp.chiikawa.hwbossarena;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** 非一時変数のみを同期保存する。破損したファイルを初期状態で上書きしない。 */
public final class StateStore {
    private final File file;
    private final YamlConfiguration yaml = new YamlConfiguration();

    public StateStore(File folder) throws IOException, InvalidConfigurationException {
        Files.createDirectories(folder.toPath());
        file = new File(folder, "state.yml");
        if (file.exists()) yaml.load(file);
    }

    public YamlConfiguration yaml() { return yaml; }

    public void save() {
        File temporary = new File(file.getParentFile(), "state.yml.tmp");
        try {
            yaml.save(temporary);
            try {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalStateException("state.yml を保存できません", e);
        }
    }
}
