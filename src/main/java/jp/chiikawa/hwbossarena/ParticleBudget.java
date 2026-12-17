package jp.chiikawa.hwbossarena;

import java.util.concurrent.ThreadLocalRandom;

/** 11-08 ボス戦の光の粒の全体倍率（common.particle-scale）。数は確率つきで丸め、1 個ずつの粒は確率で間引く。 */
public final class ParticleBudget {
    private static volatile double scale = 1.0;
    private ParticleBudget() {}
    public static void set(double s) { scale = Double.isFinite(s) ? Math.max(0, Math.min(1, s)) : 1.0; }
    public static double scale() { return scale; }
    /** 1 個の粒を出すか。 */
    public static boolean keep() { double s = scale; return s >= 1 || ThreadLocalRandom.current().nextDouble() < s; }
    /** 個数を倍率に合わせる（端数は確率で切り上げ）。 */
    public static int count(int n) {
        double s = scale;
        if (s >= 1 || n <= 0) return n;
        double v = n * s; int base = (int) Math.floor(v);
        return base + (ThreadLocalRandom.current().nextDouble() < v - base ? 1 : 0);
    }
}
