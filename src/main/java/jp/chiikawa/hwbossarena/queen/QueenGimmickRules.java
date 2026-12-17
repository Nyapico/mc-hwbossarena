package jp.chiikawa.hwbossarena.queen;

/** サーバーに依存しない境界判定。時間はすべてサーバーtick。 */
public final class QueenGimmickRules {
    private QueenGimmickRules() {}
    public static boolean inside(double dx, double dz, double radius) {
        return dx * dx + dz * dz <= radius * radius;
    }
    public static double multiplier(boolean full, boolean magic, double fullMagic, double fullPhysical,
                                    double newMagic, double newPhysical, boolean vulnerable, double bonus) {
        return (full ? (magic ? fullMagic : fullPhysical) : (magic ? newMagic : newPhysical))
                * (vulnerable ? bonus : 1);
    }
    public static int remaining(int now, int deadline) { return Math.max(0, (deadline - now + 19) / 20); }
    /** 半直線ではなく、長さを持つ針の線分との水平距離。 */
    public static double beamDistance(double dx, double dz, double angle, double length) {
        double x = Math.cos(angle), z = Math.sin(angle);
        double along = Math.max(0, Math.min(length, dx * x + dz * z));
        return Math.hypot(dx - along * x, dz - along * z);
    }
    public static int sector(double dx, double dz, double rotation) {
        double turn = Math.PI * 2;
        double angle = ((Math.atan2(dz, dx) - rotation) % turn + turn) % turn;
        return Math.min(3, (int) (angle / (Math.PI / 2)));
    }
    public static boolean colorSafe(double dx, double dz, double rotation, int color, double min, double max) {
        double radius = Math.hypot(dx, dz);
        return radius >= min && radius <= max && sector(dx, dz, rotation) == color;
    }
    public static int nextPeriod(int deadline, int period, int now) {
        return deadline + (Math.max(0, (now - deadline) / period) + 1) * period;
    }
    public static int starStep(int progress, int touched) { return touched == progress ? progress + 1 : 0; }
}
