package jp.chiikawa.hwbossarena;

import java.util.Locale;
import org.bukkit.Bukkit;

/** relay / hwfightlog が読む行には logger の接頭辞を付けない。 */
public final class ConsoleLog {
    private ConsoleLog() {}

    public static void emit(String line) {
        Bukkit.getConsoleSender().sendMessage(line);
    }

    /** Skript 2.16 NumberParser / StringUtils.toString(value, 2) と同じ。 */
    public static String number(double value) {
        String text = String.format(Locale.ENGLISH, "%.2f", value);
        int end = text.length() - 1;
        while (end > 0 && text.charAt(end) == '0') end--;
        if (text.charAt(end) == '.') end--;
        return text.substring(0, end + 1);
    }
}
