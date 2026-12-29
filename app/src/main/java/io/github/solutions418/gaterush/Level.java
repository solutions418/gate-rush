package io.github.solutions418.gaterush;

/**
 * One level: a road of fixed length with gate pairs, zombies and obstacles placed
 * along it, ending in a boss or a big horde. Distances are "road units" from the
 * start; the road is {@link Game#W} wide. Everything is fixed: no randomness.
 */
final class Level {

    static final int WALKER = 0, RUNNER = 1, BRUTE = 2, BOSS = 3;

    final int number;
    final double length;
    final int startSquad;

    // gate pairs: road position, left and right gate
    final double[] gz;
    final int[] lt, lv, rt, rv;

    // zombies, sorted by road position
    final double[] zz, zx, zhp;
    final int[] zk;

    // obstacles: road position, left and right edge, depth along the road,
    // and (for sliding ones) how far and how fast they slide
    final double[] oz, ox0, ox1, od, oamp, operiod, ophase;

    final boolean boss;

    Level(int number, double length, int startSquad,
          double[] gz, int[] lt, int[] lv, int[] rt, int[] rv,
          double[] zz, double[] zx, double[] zhp, int[] zk,
          double[] oz, double[] ox0, double[] ox1, double[] od, double[] oamp, double[] operiod, double[] ophase,
          boolean boss) {
        this.number = number;
        this.length = length;
        this.startSquad = startSquad;
        this.gz = gz;
        this.lt = lt;
        this.lv = lv;
        this.rt = rt;
        this.rv = rv;
        this.zz = zz;
        this.zx = zx;
        this.zhp = zhp;
        this.zk = zk;
        this.oz = oz;
        this.ox0 = ox0;
        this.ox1 = ox1;
        this.od = od;
        this.oamp = oamp;
        this.operiod = operiod;
        this.ophase = ophase;
        this.boss = boss;
    }

    int gates() {
        return gz.length;
    }

    int zombies() {
        return zz.length;
    }

    int obstacles() {
        return oz.length;
    }

    boolean hasSlidingObstacles() {
        for (double a : oamp) if (a > 0) return true;
        return false;
    }

    int count(int kind) {
        int c = 0;
        for (int k : zk) if (k == kind) c++;
        return c;
    }

    double totalHp() {
        double s = 0;
        for (double h : zhp) s += h;
        return s;
    }

    /** A small hand-made level, for tests. */
    static Builder builder(double length, int startSquad) {
        return new Builder(length, startSquad);
    }

    static final class Builder {
        private final double length;
        private final int start;
        private final java.util.List<double[]> gates = new java.util.ArrayList<>();
        private final java.util.List<double[]> zombies = new java.util.ArrayList<>();
        private final java.util.List<double[]> obs = new java.util.ArrayList<>();
        private boolean boss;
        private int number = 1;

        Builder(double length, int start) {
            this.length = length;
            this.start = start;
        }

        Builder number(int n) {
            number = n;
            return this;
        }

        Builder gates(double z, int lt, int lv, int rt, int rv) {
            gates.add(new double[]{z, lt, lv, rt, rv});
            return this;
        }

        Builder zombie(double z, double x, int kind, double hp) {
            zombies.add(new double[]{z, x, kind, hp});
            if (kind == BOSS) boss = true;
            return this;
        }

        Builder obstacle(double z, double x0, double x1, double depth, double amp, double period, double phase) {
            obs.add(new double[]{z, x0, x1, depth, amp, period, phase});
            return this;
        }

        Level build() {
            gates.sort((a, b) -> Double.compare(a[0], b[0]));
            zombies.sort((a, b) -> Double.compare(a[0], b[0]));
            obs.sort((a, b) -> Double.compare(a[0], b[0]));
            int g = gates.size(), z = zombies.size(), o = obs.size();
            double[] gz = new double[g];
            int[] lt = new int[g], lv = new int[g], rt = new int[g], rv = new int[g];
            for (int i = 0; i < g; i++) {
                double[] a = gates.get(i);
                gz[i] = a[0];
                lt[i] = (int) a[1];
                lv[i] = (int) a[2];
                rt[i] = (int) a[3];
                rv[i] = (int) a[4];
            }
            double[] zz = new double[z], zx = new double[z], zhp = new double[z];
            int[] zk = new int[z];
            for (int i = 0; i < z; i++) {
                double[] a = zombies.get(i);
                zz[i] = a[0];
                zx[i] = a[1];
                zk[i] = (int) a[2];
                zhp[i] = a[3];
            }
            double[] oz = new double[o], ox0 = new double[o], ox1 = new double[o], od = new double[o];
            double[] oamp = new double[o], oper = new double[o], oph = new double[o];
            for (int i = 0; i < o; i++) {
                double[] a = obs.get(i);
                oz[i] = a[0];
                ox0[i] = a[1];
                ox1[i] = a[2];
                od[i] = a[3];
                oamp[i] = a[4];
                oper[i] = a[5];
                oph[i] = a[6];
            }
            return new Level(number, length, start, gz, lt, lv, rt, rv, zz, zx, zhp, zk,
                    oz, ox0, ox1, od, oamp, oper, oph, boss);
        }
    }
}
