package io.github.solutions418.gaterush;

/**
 * The levels. Each is built from a fixed seed by {@link #build}, so it is the same
 * on every phone. SEEDS and TOUGH are set by tools/Lab.java: for every level it
 * picks a layout where the gates you pick matter, and sets how tough the zombies
 * are so that a bot picking gates well and dodging (and the same bot moving a
 * little off and a little late) still wins, while standing still anywhere loses.
 */
public final class Levels {

    private Levels() {
    }

    // LAB-BEGIN (written by tools/Lab.java)
    static final long[] SEEDS = {
            2, 1, 7, 1, 1, 2, 1, 1, 2, 2, 1, 1, 2, 1, 1, 1, 1, 2, 
            1, 1, 2, 1, 1, 1, 2, 1, 1, 1, 4, 1, 7, 1, 2, 1, 2, 3,
    };
    /** How tough the zombies are: seconds of the squad's fire a wave takes, roughly. */
    static final double[] TOUGH = {
            0.3529, 0.2742, 0.1381, 0.2784, 0.2993, 0.3114, 0.2846, 0.2049, 0.2919, 
            0.3896, 0.3159, 0.1912, 0.3610, 0.2743, 0.2200, 0.2721, 0.1431, 0.3014, 
            0.2519, 0.2325, 0.1747, 0.3157, 0.2914, 0.1881, 0.2482, 0.2666, 0.4921, 
            0.2591, 0.2095, 0.1716, 0.3079, 0.3019, 0.3037, 0.2069, 0.2222, 0.2117,
    };
    // LAB-END

    public static int count() {
        return SEEDS.length;
    }

    public static Level get(int n) {
        return build(n, SEEDS[n - 1], TOUGH[n - 1]);
    }

    // ------------------------------------------------------------ layout

    static double length(int n) {
        return 3000 + 95 * n;
    }

    static int pairs(int n) {
        return 5 + n / 4;
    }

    static boolean bossLevel(int n) {
        return n % 3 == 0;
    }

    /** Kind weights for hit points: a brute is as tough as six walkers. */
    static final double[] HP_MUL = {1, 0.5, 6, 1};

    /** What the squad would be like after picking every better gate so far. */
    static final class Est {
        int n, gun, spread;
        double rate = 1;

        Est(int n) {
            this.n = n;
        }

        Est copy() {
            Est e = new Est(n);
            e.gun = gun;
            e.spread = spread;
            e.rate = rate;
            return e;
        }

        void apply(int type, int v) {
            switch (type) {
                case Gate.ADD: n = Math.min(Game.MAX_SQUAD, n + v); break;
                case Gate.SUB: n = Math.max(0, n - v); break;
                case Gate.MUL: n = Math.min(Game.MAX_SQUAD, n * v); break;
                case Gate.FIRE_UP: rate = Math.min(Game.MAX_RATE, rate * (1 + v / 100.0)); break;
                case Gate.FIRE_DOWN: rate = Math.max(Game.MIN_RATE, rate * (1 - v / 100.0)); break;
                case Gate.GUN: gun = Math.min(Game.MAX_GUN, gun + 1); break;
                default: spread = Math.min(Game.MAX_SPREAD, spread + 1); break;
            }
        }

        double fire() {
            return Game.firepower(Math.max(0, n), gun, spread, rate);
        }

        double after(int type, int v) {
            Est e = copy();
            e.apply(type, v);
            return e.fire();
        }
    }

    public static Level build(int n, long seed, double tough) {
        Rng r = new Rng(seed * 1000003L + n * 7919L);
        double length = length(n);
        int start = 5;
        Level.Builder b = Level.builder(length, start).number(n);
        Est e = new Est(start);

        int pairs = pairs(n);
        double first = 700, last = length - 900;
        double gap = (last - first) / (pairs - 1);
        double[] gz = new double[pairs];
        int[] goodSide = new int[pairs];
        double[] fAfter = new double[pairs];
        int[] nAfter = new int[pairs];

        // which side has the better gate: never three in a row on one side
        int side = r.next() < 0.5 ? 0 : 1, run = 1;
        for (int i = 0; i < pairs; i++) {
            if (i > 0) {
                if (run >= 2 || r.next() < 0.6) {
                    side = 1 - side;
                    run = 1;
                } else {
                    run++;
                }
            }
            goodSide[i] = side;
            gz[i] = first + i * gap;
            int[] pair = pair(n, e, r);
            int better = goodSide[i];
            if (better == 0) b.gates(gz[i], pair[0], pair[1], pair[2], pair[3]);
            else b.gates(gz[i], pair[2], pair[3], pair[0], pair[1]);
            e.apply(pair[0], pair[1]);
            fAfter[i] = e.fire();
            nAfter[i] = e.n;
        }

        // a wave of zombies after each gate pair
        for (int i = 0; i < pairs; i++) {
            double z = gz[i] + gap * 0.5;
            int count = Math.min(24, Math.min(3 + n / 2 + i / 2, 2 + (int) (nAfter[i] * 0.6)));
            double total = tough * fAfter[i] * (0.9 + 0.006 * n);
            boolean oneSide = n >= 5 && r.next() < 0.35;
            double x0 = 30, x1 = Game.W - 30;
            if (oneSide) {
                if (r.next() < 0.5) x1 = Game.MID - 10;
                else x0 = Game.MID + 10;
            }
            int brutes = n < 7 ? 0 : (i % 2 == 1 ? 1 : 0) + (n >= 20 && i % 3 == 2 ? 1 : 0);
            double runnerShare = n < 4 ? 0 : Math.min(0.4, 0.15 + 0.01 * n);
            wave(b, r, z, count, brutes, runnerShare, total, x0, x1, nAfter[i]);
        }

        // the end: a boss with a few guards, or a big horde
        Est fin = e;
        double endHp = tough * fin.fire() * (3.6 + 0.05 * n);
        if (bossLevel(n)) {
            double guards = endHp * 0.25;
            wave(b, r, length - 280, Math.min(20, Math.min(6 + n / 3, 2 + fin.n / 2)), n >= 7 ? 1 : 0, n < 4 ? 0 : 0.2, guards, 40, Game.W - 40, fin.n);
            b.zombie(length, Game.MID, Level.BOSS, endHp * 0.3);
        } else {
            int rows = Math.max(3, Math.min(6 + n / 6, fin.n / 5));
            int per = 6;
            int count = rows * per;
            int brutes = n < 7 ? 0 : Math.min(count / 4, 1 + n / 5);
            wave(b, r, length - 30 * rows, count, brutes, n < 4 ? 0 : 0.2, endHp, 30, Game.W - 30, fin.n, per, 30);
        }

        // obstacles, from level 3: just before a gate, in front of part of its better side
        if (n >= 3) {
            int obs = Math.min(pairs - 1, 1 + (n - 3) / 4);
            boolean[] used = new boolean[pairs];
            for (int k = 0; k < obs; k++) {
                int i = 1 + (int) (r.next() * (pairs - 1));
                for (int tries = 0; used[i] && tries < pairs; tries++) i = 1 + (i % (pairs - 1));
                if (used[i]) break;
                used[i] = true;
                double w = 110 + r.next() * 60;
                double s0 = goodSide[i] == 0 ? 0 : Game.MID;
                boolean outer = r.next() < 0.5;
                double a = (goodSide[i] == 0) == outer ? s0 : s0 + Game.MID - w;
                double amp = 0, period = 1, phase = 0;
                if (n >= 14 && r.next() < 0.55) {
                    amp = 40 + r.next() * 40;
                    period = 2.5 + r.next() * 1.5;
                    phase = r.next();
                    a = Math.max(amp, Math.min(Game.W - w - amp, a));
                }
                b.obstacle(gz[i] - 150, a, a + w, 26, amp, period, phase);
            }
            // later on, a barrier or two in among the waves too
            if (n >= 20) {
                int extra = 1 + (n - 20) / 8;
                for (int k = 0; k < extra; k++) {
                    int i = (int) (r.next() * (pairs - 1));
                    double w = 120 + r.next() * 80;
                    double a = 20 + r.next() * (Game.W - 40 - w);
                    b.obstacle(gz[i] + gap * 0.5 - 70, a, a + w, 26, 0, 1, 0);
                }
            }
        }
        return b.build();
    }

    private static void wave(Level.Builder b, Rng r, double z, int count, int brutes, double runnerShare,
                             double total, double x0, double x1, int squad) {
        wave(b, r, z, count, brutes, runnerShare, total, x0, x1, squad, 5, 44);
    }

    private static void wave(Level.Builder b, Rng r, double z, int count, int brutes, double runnerShare,
                             double total, double x0, double x1, int squad, int per, double rowGap) {
        int runners = (int) Math.round((count - brutes) * runnerShare);
        int walkers = count - brutes - runners;
        double units = walkers * HP_MUL[Level.WALKER] + runners * HP_MUL[Level.RUNNER] + brutes * HP_MUL[Level.BRUTE];
        double unit = total / Math.max(1, units);
        // brutes at the back, runners mixed in
        int k = 0;
        int rows = (count + per - 1) / per;
        for (int row = 0; row < rows; row++) {
            int inRow = Math.min(per, count - row * per);
            for (int j = 0; j < inRow; j++, k++) {
                int kind;
                int m = count - brutes;
                if (k >= m) kind = Level.BRUTE;
                else if ((long) (k + 1) * runners / m > (long) k * runners / m) kind = Level.RUNNER;
                else kind = Level.WALKER;
                double fx = (j + 0.5) / inRow;
                double x = x0 + (x1 - x0) * fx + (r.next() - 0.5) * 20;
                double rr = Game.ZR[kind];
                x = Math.max(rr, Math.min(Game.W - rr, x));
                double zz = z + row * rowGap + (r.next() - 0.5) * 12;
                b.zombie(zz, x, kind, unit * HP_MUL[kind]);
            }
        }
    }

    /** A gate pair: {better type, value, worse type, value}. */
    static int[] pair(int n, Est e, Rng r) {
        double pBoth = n < 12 ? 0 : 0.12;
        double pTricky = n < 6 ? 0 : Math.min(0.45, 0.1 + 0.02 * (n - 6));
        for (int tries = 0; tries < 40; tries++) {
            double roll = r.next();
            int[] a, c;
            if (roll < pBoth) {
                a = bad(n, e, r);
                c = bad(n, e, r);
            } else if (roll < pBoth + pTricky) {
                a = good(n, e, r);
                c = good(n, e, r);
            } else {
                a = good(n, e, r);
                c = bad(n, e, r);
            }
            double fa = e.after(a[0], a[1]), fc = e.after(c[0], c[1]);
            if (fc > fa) {
                int[] s = a;
                a = c;
                c = s;
                double t = fa;
                fa = fc;
                fc = t;
            }
            if (fa >= 1.2 * fc && fa > 0) {
                return new int[]{a[0], a[1], c[0], c[1]};
            }
        }
        int[] a = {Gate.ADD, Math.max(2, e.n / 2)};
        int[] c = {Gate.SUB, Math.max(1, e.n / 3)};
        return new int[]{a[0], a[1], c[0], c[1]};
    }

    static int nice(double v) {
        if (v < 20) return (int) Math.round(v);
        if (v < 100) return (int) (Math.round(v / 5) * 5);
        return (int) (Math.round(v / 10) * 10);
    }

    static int[] good(int n, Est e, Rng r) {
        double wAdd = 3, wMul = e.n >= 3 ? 2 : 0, wMul3 = n >= 10 && e.n >= 4 && e.n < 200 ? 0.6 : 0;
        double wFire = n >= 2 && e.rate < 2.5 ? 1.2 : 0;
        double wGun = n >= 2 && e.gun < Game.MAX_GUN ? 1.0 : 0;
        double wSpread = n >= 4 && e.spread < Game.MAX_SPREAD ? 0.8 : 0;
        if (e.n >= 300) wMul = wMul3 = 0;
        double sum = wAdd + wMul + wMul3 + wFire + wGun + wSpread;
        double u = r.next() * sum;
        if ((u -= wAdd) < 0) return new int[]{Gate.ADD, Math.max(2, nice(e.n * (0.35 + 0.55 * r.next())))};
        if ((u -= wMul) < 0) return new int[]{Gate.MUL, 2};
        if ((u -= wMul3) < 0) return new int[]{Gate.MUL, 3};
        if ((u -= wFire) < 0) return new int[]{Gate.FIRE_UP, new int[]{25, 30, 40, 50}[(int) (r.next() * 4)]};
        if ((u -= wGun) < 0) return new int[]{Gate.GUN, 1};
        return new int[]{Gate.SPREAD, 1};
    }

    static int[] bad(int n, Est e, Rng r) {
        if (n >= 2 && e.rate > 0.6 && r.next() < 0.3) {
            return new int[]{Gate.FIRE_DOWN, new int[]{20, 30, 40}[(int) (r.next() * 3)]};
        }
        int v = Math.max(1, nice(e.n * (0.3 + 0.3 * r.next())));
        if (v >= e.n) v = Math.max(1, e.n - 1);
        return new int[]{Gate.SUB, v};
    }

    /** Small fixed pseudo-random numbers, for building layouts only. */
    static final class Rng {
        private long s;

        Rng(long seed) {
            s = seed ^ 0x5DEECE66DL;
            for (int i = 0; i < 4; i++) next();
        }

        double next() {
            s = s * 6364136223846793005L + 1442695040888963407L;
            return (s >>> 11) * 0x1.0p-53;
        }
    }
}
