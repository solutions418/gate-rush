package io.github.solutions418.gaterush;

/**
 * The rules, in fixed steps of 1/60 s so the same moves always give the same result.
 *
 * <p>Coordinates: x across the road (0 to {@link #W}), y ahead of the squad (the
 * squad stands at y = 0). The road scrolls toward the squad at {@link #SCROLL}
 * units a second, bringing gate pairs, zombies and obstacles. The squad only
 * slides left and right, toward a target x, at most {@link #SLIDE} units a second.
 * It fires on its own.
 */
final class Game {

    static final double DT = 1.0 / 60;
    static final double W = 600, MID = W / 2;
    /** Road speed toward the squad, units a second. */
    static final double SCROLL = 125;
    /** Fastest the squad slides sideways, units a second. */
    static final double SLIDE = 650;
    /** Zombies start walking when they come this close (the top of the screen). */
    static final double WAKE = 1150;
    /** Bullets fly this far. */
    static final double RANGE = 960;
    static final double BULLET_V = 1300;
    /** Shots a second from one soldier with a plain gun and no fire-rate gates. */
    static final double BASE_RATE = 2.0;
    /** The squad's fire is split into at most this many streams of bullets. */
    static final int MAX_STREAMS = 24;
    static final int MAX_SQUAD = 999;
    static final double MIN_RATE = 0.3, MAX_RATE = 4;

    /** Damage per shot for each gun. */
    static final double[] GUN_DMG = {1, 1.5, 2.2, 3.2};
    static final int MAX_GUN = GUN_DMG.length - 1;
    /** Bullets per shot, and damage of each, for each spread level. */
    static final int[] SPREAD_N = {1, 3, 5};
    static final double[] SPREAD_DMG = {1, 0.6, 0.45};
    static final int MAX_SPREAD = 2;
    /** Sideways speed per spread step, as a share of the bullet speed. */
    static final double SPREAD_SLOPE = 0.15;

    // zombie kinds (Level.WALKER ...): size, walking speed, how fast they drift toward the squad
    static final double[] ZR = {15, 12, 27, 72};
    static final double[] ZSPEED = {28, 80, 18, 16};
    static final double[] ZSTEER = {45, 60, 25, 18};
    /** Zombies only drift toward the squad while farther than this. */
    static final double STEER_NEAR = 60;

    enum State { PLAY, WON, LOST }

    enum Lose { NONE, OVERRUN, BOSS }

    interface Listener {
        void shot();

        void gate(int pair, int side, boolean good);

        void killed(double x, double y, int kind);

        void bitten(double x, double y, int lost);

        void crashed(int obstacle, int lost);

        void ended(boolean won);
    }

    final Level level;
    Listener listener;

    State state = State.PLAY;
    Lose lose = Lose.NONE;
    private int t;

    // the squad
    double x, target;
    int n;
    int gun, spread;
    double rate = 1;
    private double fireAcc;
    private int stream;
    int lost;

    // gates: which side was taken (-1 not yet)
    final int[] taken;
    int nextGate;

    // zombies
    final double[] zx, zy, hp;
    /** 0 waiting, 1 walking, 2 dead or gone. */
    final byte[] zs;
    int lo, wake;

    // obstacles
    final boolean[] spent;
    private int oLo;

    // bullets
    static final int MAX_BULLETS = 900;
    final double[] bx = new double[MAX_BULLETS], by = new double[MAX_BULLETS];
    final double[] bvx = new double[MAX_BULLETS], bd = new double[MAX_BULLETS];
    int bn;

    Game(Level lv) {
        level = lv;
        n = lv.startSquad;
        x = target = MID - 75;
        taken = new int[lv.gates()];
        java.util.Arrays.fill(taken, -1);
        int z = lv.zombies();
        zx = lv.zx.clone();
        zy = new double[z];
        hp = lv.zhp.clone();
        zs = new byte[z];
        for (int i = 0; i < z; i++) zy[i] = lv.zz[i];
        spent = new boolean[lv.obstacles()];
        clampX();
    }

    /** A copy to try moves on (for the test bot). The copy has no listener. */
    Game(Game o) {
        level = o.level;
        state = o.state;
        lose = o.lose;
        t = o.t;
        x = o.x;
        target = o.target;
        n = o.n;
        gun = o.gun;
        spread = o.spread;
        rate = o.rate;
        fireAcc = o.fireAcc;
        stream = o.stream;
        lost = o.lost;
        taken = o.taken.clone();
        nextGate = o.nextGate;
        zx = o.zx.clone();
        zy = o.zy.clone();
        hp = o.hp.clone();
        zs = o.zs.clone();
        lo = o.lo;
        wake = o.wake;
        spent = o.spent.clone();
        oLo = o.oLo;
        bn = o.bn;
        System.arraycopy(o.bx, 0, bx, 0, bn);
        System.arraycopy(o.by, 0, by, 0, bn);
        System.arraycopy(o.bvx, 0, bvx, 0, bn);
        System.arraycopy(o.bd, 0, bd, 0, bn);
    }

    // ------------------------------------------------------------ queries

    int steps() {
        return t;
    }

    /** How far along the road the squad is. */
    double progress() {
        return t * SCROLL * DT;
    }

    boolean over() {
        return state != State.PLAY;
    }

    /** Half the squad's width: it grows as the squad grows. */
    static double halfWidth(int n) {
        return 16 + 4.2 * Math.sqrt(Math.max(1, Math.min(n, MAX_SQUAD)));
    }

    /** How far ahead the squad's front row is. */
    static double front(int n) {
        return 8 + 2.6 * Math.sqrt(Math.max(1, Math.min(n, MAX_SQUAD)));
    }

    double halfWidth() {
        return halfWidth(n);
    }

    /** Damage a second the squad puts out, all bullets hitting. */
    double firepower() {
        return firepower(n, gun, spread, rate);
    }

    static double firepower(int n, int gun, int spread, double rate) {
        return n * GUN_DMG[gun] * BASE_RATE * rate * SPREAD_N[spread] * SPREAD_DMG[spread];
    }

    double gateY(int i) {
        return level.gz[i] - progress();
    }

    double obstacleY(int i) {
        return level.oz[i] - progress();
    }

    /** Where the obstacle's left edge is now (sliding ones move). */
    double obstacleX0(int i) {
        return level.ox0[i] + slide(i);
    }

    double obstacleX1(int i) {
        return level.ox1[i] + slide(i);
    }

    private double slide(int i) {
        double a = level.oamp[i];
        if (a == 0) return 0;
        double ph = t * DT / level.operiod[i] + level.ophase[i];
        ph -= Math.floor(ph);
        return a * (Math.abs(ph - 0.5) * 4 - 1);
    }

    boolean walking(int i) {
        return zs[i] == 1;
    }

    /** Hit points still to knock off, all zombies on the road. */
    double hpLeft() {
        double s = 0;
        for (int i = lo; i < hp.length; i++) if (zs[i] <= 1) s += hp[i];
        return s;
    }

    /** The boss, if there is one and it is still up: its index, else -1. */
    int boss() {
        if (!level.boss) return -1;
        int i = hp.length - 1;
        return zs[i] <= 1 ? i : -1;
    }

    // ------------------------------------------------------------ input

    /** Where the player wants the squad (it slides there, not faster than SLIDE). */
    void input(double tx) {
        target = tx;
    }

    private void clampX() {
        double hw = halfWidth();
        double lo = Math.min(hw, MID), hi = Math.max(W - hw, MID);
        if (x < lo) x = lo;
        if (x > hi) x = hi;
    }

    // ------------------------------------------------------------ the step

    void step() {
        if (state != State.PLAY) return;
        t++;
        double p = progress();

        // slide
        double d = target - x, m = SLIDE * DT;
        x += Math.max(-m, Math.min(m, d));
        clampX();

        // gates
        while (nextGate < taken.length && level.gz[nextGate] - p <= 0) {
            int side = x < MID ? 0 : 1;
            taken[nextGate] = side;
            int type = side == 0 ? level.lt[nextGate] : level.rt[nextGate];
            int val = side == 0 ? level.lv[nextGate] : level.rv[nextGate];
            apply(type, val);
            if (listener != null) listener.gate(nextGate, side, Gate.good(type));
            nextGate++;
            if (n <= 0) {
                end(Lose.OVERRUN);
                return;
            }
        }

        // obstacles
        double hw = halfWidth(), fr = front(n);
        for (int i = oLo; i < spent.length; i++) {
            double oy = level.oz[i] - p;
            if (oy > fr) break;
            if (oy + level.od[i] < -fr) {
                if (i == oLo) oLo++;
                continue;
            }
            if (spent[i]) continue;
            double over = Math.min(x + hw, obstacleX1(i)) - Math.max(x - hw, obstacleX0(i));
            if (over > 0) {
                spent[i] = true;
                int k = Math.max(1, (int) Math.ceil(n * Math.min(1, over / (2 * hw)) - 1e-9));
                k = Math.min(k, n);
                n -= k;
                lost += k;
                if (listener != null) listener.crashed(i, k);
                if (n <= 0) {
                    end(Lose.OVERRUN);
                    return;
                }
                hw = halfWidth();
                fr = front(n);
            }
        }

        // zombies wake up as they come on screen
        int zn = zs.length;
        while (wake < zn && level.zz[wake] - p < WAKE) {
            zs[wake] = 1;
            zy[wake] = level.zz[wake] - p;
            wake++;
        }
        for (int i = lo; i < wake; i++) {
            if (zs[i] != 1) continue;
            int k = level.zk[i];
            double r = ZR[k];
            zy[i] -= (SCROLL + ZSPEED[k]) * DT;
            if (zy[i] > fr + STEER_NEAR) {
                double s = ZSTEER[k] * DT, dx = x - zx[i];
                zx[i] += Math.max(-s, Math.min(s, dx));
                if (zx[i] < r) zx[i] = r;
                if (zx[i] > W - r) zx[i] = W - r;
            }
            if (k == Level.BOSS) {
                if (zy[i] - r * 0.6 <= fr) {
                    end(Lose.BOSS);
                    return;
                }
                continue;
            }
            // a zombie that reaches the squad's line gets someone, wherever it is
            if (zy[i] - r * 0.5 <= fr) {
                zs[i] = 2;
                int b = bite(i);
                n -= b;
                lost += b;
                if (listener != null) listener.bitten(zx[i], zy[i], b);
                if (n <= 0) {
                    end(Lose.OVERRUN);
                    return;
                }
                hw = halfWidth();
                fr = front(n);
            }
        }
        while (lo < wake && zs[lo] >= 2) lo++;

        fire(hw, fr);
        moveBullets(p);

        if (wake == zn && lo == zn && nextGate == taken.length && p >= level.length - WAKE) {
            state = State.WON;
            if (listener != null) listener.ended(true);
        }
    }

    private void end(Lose why) {
        state = State.LOST;
        lose = why;
        if (listener != null) listener.ended(false);
    }

    /** Soldiers a zombie takes if it reaches the squad: as many as the shots it still needed. */
    int bite(int i) {
        return Math.min(n, Math.max(1, (int) Math.ceil(hp[i] / GUN_DMG[gun] - 1e-9)));
    }

    /** Bullet streams the squad's fire is split into. */
    static int streams(int n) {
        return Math.min(n, Math.min(MAX_STREAMS, 6 + (int) Math.sqrt(Math.max(0, n))));
    }

    void apply(int type, int val) {
        switch (type) {
            case Gate.ADD: n = Math.min(MAX_SQUAD, n + val); break;
            case Gate.SUB: n = Math.max(0, n - val); break;
            case Gate.MUL: n = Math.min(MAX_SQUAD, n * val); break;
            case Gate.FIRE_UP: rate = Math.min(MAX_RATE, rate * (1 + val / 100.0)); break;
            case Gate.FIRE_DOWN: rate = Math.max(MIN_RATE, rate * (1 - val / 100.0)); break;
            case Gate.GUN: gun = Math.min(MAX_GUN, gun + 1); break;
            case Gate.SPREAD: spread = Math.min(MAX_SPREAD, spread + 1); break;
            default: break;
        }
        clampX();
    }

    private void fire(double hw, double fr) {
        int k = streams(n);
        if (k <= 0) return;
        fireAcc += BASE_RATE * rate * k * DT;
        boolean any = false;
        while (fireAcc >= 1) {
            fireAcc -= 1;
            stream++;
            double f = stream * 0.6180339887498949;
            f -= Math.floor(f);
            double sx = x + hw * 0.8 * (2 * f - 1);
            int sn = SPREAD_N[spread];
            double dmg = GUN_DMG[gun] * n / k * SPREAD_DMG[spread];
            for (int j = 0; j < sn && bn < MAX_BULLETS; j++) {
                int dir = j - sn / 2;
                bx[bn] = sx;
                by[bn] = fr;
                bvx[bn] = dir * SPREAD_SLOPE * BULLET_V;
                bd[bn] = dmg;
                bn++;
            }
            any = true;
        }
        if (any && listener != null) listener.shot();
    }

    private void moveBullets(double p) {
        int out = 0;
        for (int b = 0; b < bn; b++) {
            double y0 = by[b], y1 = y0 + BULLET_V * DT;
            double bxx = bx[b] + bvx[b] * DT;
            double dmg = bd[b];
            if (y1 > RANGE || bxx < -10 || bxx > W + 10) continue;
            // the first obstacle in the way stops it
            double block = Double.MAX_VALUE;
            for (int i = oLo; i < spent.length; i++) {
                double oy = level.oz[i] - p;
                if (oy > y1) break;
                if (oy + level.od[i] < y0) continue;
                if (bxx >= obstacleX0(i) && bxx <= obstacleX1(i)) block = Math.min(block, Math.max(y0, oy));
            }
            // zombies, nearest first, until the damage is used up
            double reach = Math.min(y1, block);
            while (dmg > 1e-9) {
                int best = -1;
                double by0 = Double.MAX_VALUE;
                for (int i = lo; i < wake; i++) {
                    if (zs[i] != 1) continue;
                    double r = ZR[level.zk[i]];
                    if (Math.abs(zx[i] - bxx) > r + 4) continue;
                    double zyy = zy[i];
                    if (zyy + r < y0 - 4 || zyy - r > reach) continue;
                    if (zyy < by0) {
                        by0 = zyy;
                        best = i;
                    }
                }
                if (best < 0) break;
                double take = Math.min(dmg, hp[best]);
                hp[best] -= take;
                dmg -= take;
                if (hp[best] <= 1e-9) {
                    hp[best] = 0;
                    zs[best] = 2;
                    if (listener != null) listener.killed(zx[best], zy[best], level.zk[best]);
                }
            }
            if (dmg <= 1e-9 || block != Double.MAX_VALUE) continue;
            bx[out] = bxx;
            by[out] = y1;
            bvx[out] = bvx[b];
            bd[out] = dmg;
            out++;
        }
        bn = out;
    }
}
