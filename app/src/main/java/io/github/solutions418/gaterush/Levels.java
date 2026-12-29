package io.github.solutions418.gaterush;

import java.util.ArrayList;
import java.util.List;

/**
 * The levels. Each is built from a fixed seed by {@link #build}, so it is the same
 * on every phone. SEEDS and HORDE are set by tools/Lab.java: it picks, for every
 * level, a layout where the gates you pick matter, and sizes the horde so that a
 * bot playing well (and a bot aiming a little off) still wins, while firing
 * straight up the middle loses.
 */
public final class Levels {

    private Levels() {
    }

    // LAB-BEGIN (written by tools/Lab.java)
    static final long[] SEEDS = {
            1, 7, 34, 26, 5, 13, 33, 5, 1, 18, 33, 12, 31, 35, 27, 12, 4, 40,
            28, 11, 2, 29, 12, 27, 36, 27, 23, 1, 34, 40, 17, 33, 5, 35, 26, 31,
    };
    /** Hits the horde takes (brutes count 3). */
    static final int[] HORDE = {
            33, 35, 72, 76, 77, 93, 108, 117, 129, 142, 150, 158,
            176, 193, 234, 213, 206, 228, 250, 249, 260, 278, 280, 311,
            321, 321, 333, 351, 332, 348, 374, 361, 386, 412, 414, 432,
    };
    // LAB-END

    public static int count() {
        return SEEDS.length;
    }

    public static Level get(int n) {
        return build(n, SEEDS[n - 1], HORDE[n - 1]);
    }

    // ------------------------------------------------------------ layout

    /** Gate rows sit between these heights. */
    static final double ROW_LO = 300, ROW_HI = 820;

    static int ammo(int n) {
        return 18 + n / 2;
    }

    static boolean hasBase(int n) {
        return n >= 8 && (n % 4 == 0 || n >= 30);
    }

    static double bruteShare(int n) {
        return n < 10 ? 0 : Math.min(0.35, 0.06 + 0.012 * (n - 10));
    }

    public static Level build(int n, long seed, int horde) {
        Rng r = new Rng(seed * 1000003L + n * 7919L);
        int rows = n <= 2 ? 1 : n <= 5 ? 2 : n <= 11 ? 3 : n <= 21 ? 4 : 5;
        int[] kinds = new int[rows];
        int movers = 0;
        for (int i = 0; i < rows; i++) {
            kinds[i] = pickKind(r, n);
            if (kinds[i] == MOVER || kinds[i] == SWEEPER) movers++;
        }
        // moving gates from level 5, and at least two from level 20
        int need = n < 5 ? 0 : n < 20 ? 1 : 2;
        for (int i = rows - 1; i >= 0 && movers < need; i--) {
            if (kinds[i] != MOVER && kinds[i] != SWEEPER) {
                kinds[i] = (n >= 9 && r.next() < 0.4) ? SWEEPER : MOVER;
                movers++;
            }
        }
        List<Gate> g = new ArrayList<>();
        for (int i = 0; i < rows; i++) {
            double y = rows == 1 ? 560 : ROW_LO + (ROW_HI - ROW_LO) * i / (rows - 1);
            row(g, r, n, y, kinds[i]);
        }
        g.sort((a, b) -> Double.compare(a.y, b.y));

        int baseHp = 0, spawn = 0;
        int hp = horde;
        if (hasBase(n)) {
            baseHp = Math.max(15, (int) Math.round(horde * 0.3));
            spawn = (int) Math.round((2.2 - 0.025 * n) / Game.DT);
        }
        int brutes = (int) Math.round(hp * bruteShare(n) / 3);
        int zombies = hp - 3 * brutes;
        return new Level(n, g.toArray(new Gate[0]), ammo(n), zombies, brutes, baseHp, spawn);
    }

    static final int SPLIT2 = 0, SPLIT3 = 1, MOVER = 2, SWEEPER = 3, PACK = 4;

    private static int pickKind(Rng r, int n) {
        double u = r.next();
        if (n < 5) {
            if (n >= 2 && u < 0.25) return PACK;
            return u < 0.65 ? SPLIT2 : SPLIT3;
        }
        double mover = Math.min(0.4, 0.12 + 0.015 * (n - 5));
        double sweeper = n >= 9 ? 0.14 : 0;
        if (u < mover) return MOVER;
        u -= mover;
        if (u < sweeper) return SWEEPER;
        u -= sweeper;
        if (u < 0.16) return PACK;
        return u < 0.16 + 0.34 ? SPLIT3 : SPLIT2;
    }

    private static int addValue(int n) {
        return 5 * (int) Math.round((10 + 0.8 * n) / 5);
    }

    private static int subValue(int n) {
        return Math.max(5, 5 * (int) Math.round((6 + 0.9 * n) / 5));
    }

    private static Gate good(Rng r, int n, double y, double x0, double x1) {
        double p3 = Math.min(0.5, 0.25 + 0.01 * n);
        double u = r.next();
        if (n >= 3 && u < 0.18) return Gate.fixed(Gate.ADD, addValue(n), y, x0, x1);
        return Gate.fixed(Gate.MUL, r.next() < p3 ? 3 : 2, y, x0, x1);
    }

    private static Gate bad(Rng r, int n, double y, double x0, double x1) {
        if (r.next() < 0.5) return Gate.fixed(Gate.SUB, subValue(n), y, x0, x1);
        return Gate.fixed(Gate.DIV, n >= 14 && r.next() < 0.3 ? 3 : 2, y, x0, x1);
    }

    private static double snap(double v) {
        return 10 * Math.round(v / 10);
    }

    private static void row(List<Gate> out, Rng r, int n, double y, int kind) {
        switch (kind) {
            case SPLIT2: {
                double s = snap(180 + 240 * r.next());
                boolean goodLeft = r.next() < 0.5;
                if (n <= 1) {
                    // the first level: a plain choice between a good gate and a bad one
                    out.add(Gate.fixed(Gate.MUL, 3, y, goodLeft ? 0 : s, goodLeft ? s : 600));
                    out.add(Gate.fixed(Gate.DIV, 2, y, goodLeft ? s : 0, goodLeft ? 600 : s));
                    return;
                }
                out.add(good(r, n, y, goodLeft ? 0 : s, goodLeft ? s : 600));
                out.add(bad(r, n, y, goodLeft ? s : 0, goodLeft ? 600 : s));
                return;
            }
            case SPLIT3: {
                double e1 = snap(160 + 80 * r.next()), e2 = snap(440 - 80 * r.next());
                double[][] span = {{0, e1}, {e1, e2}, {e2, 600}};
                int goodAt = (int) (r.next() * 3), badAt = (goodAt + 1 + (int) (r.next() * 2)) % 3;
                for (int i = 0; i < 3; i++) {
                    double a = span[i][0], b = span[i][1];
                    if (i == goodAt) out.add(good(r, n, y, a, b));
                    else if (i == badAt) out.add(bad(r, n, y, a, b));
                    else {
                        double u = r.next();
                        if (u < 0.35) continue; // left open
                        if (u < 0.7) out.add(bad(r, n, y, a, b));
                        else out.add(Gate.fixed(Gate.MUL, 2, y, a, b));
                    }
                }
                return;
            }
            case MOVER: {
                double w = snap(Math.max(110, 190 - 2.2 * n) + 30 * r.next());
                double amp = (600 - w) / 2 - 10 - 60 * r.next();
                double period = 2.6 + 1.6 * r.next();
                int v = n >= 15 && r.next() < 0.3 ? 4 : 3;
                out.add(new Gate(Gate.MUL, v, y, 300 - w / 2, 300 + w / 2, amp, period, 2 * Math.PI * r.next()));
                return;
            }
            case SWEEPER: {
                // a wide good gate with a bad one sliding across in front of it
                out.add(Gate.fixed(Gate.MUL, 2, y, 0, 600));
                double w = snap(150 + 40 * r.next());
                double amp = (600 - w) / 2 - 5;
                double period = 2.4 + 1.4 * r.next();
                int t = r.next() < 0.5 ? Gate.SUB : Gate.DIV;
                int v = t == Gate.SUB ? subValue(n) : 2;
                out.add(new Gate(t, v, y - 45, 300 - w / 2, 300 + w / 2, amp, period, 2 * Math.PI * r.next()));
                return;
            }
            default: { // PACK
                double w = snap(140 + 60 * r.next());
                boolean left = r.next() < 0.5;
                double a = left ? snap(20 + 60 * r.next()) : 600 - snap(20 + 60 * r.next()) - w;
                if (n >= 12 && r.next() < 0.35) {
                    double amp = 60 + 60 * r.next();
                    double c = Math.max(amp, Math.min(600 - w - amp, a));
                    out.add(new Gate(Gate.ADD, addValue(n), y, c, c + w, amp, 3 + r.next(), 2 * Math.PI * r.next()));
                    return; // nothing else on a row with a sliding gate
                } else {
                    out.add(Gate.fixed(Gate.ADD, addValue(n), y, a, a + w));
                }
                // the rest of the row: a bad gate on the far side
                if (n >= 4) {
                    if (left) out.add(bad(r, n, y, snap(a + w + 40 + 60 * r.next()), 600));
                    else out.add(bad(r, n, y, 0, snap(a - 40 - 60 * r.next())));
                }
            }
        }
    }

    /** A small fixed pseudo-random sequence (64-bit LCG), the same everywhere. */
    static final class Rng {
        private long s;

        Rng(long seed) {
            s = seed ^ 0x5DEECE66DL;
            next();
            next();
        }

        double next() {
            s = s * 6364136223846793005L + 1442695040888963407L;
            return (s >>> 11) * 0x1.0p-53;
        }
    }
}
