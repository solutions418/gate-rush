package io.github.solutions418.gaterush;

/**
 * The rules, with no Android in them (so tools/Lab.java and the tests can run them).
 *
 * <p>World units: the lane is 600 wide, y goes up from the cannon (y = 70) to the top
 * of the lane (y = 1300). Fixed steps of 1/120 s and no randomness: the same touches
 * always give the same result.
 *
 * <p>While you hold, the cannon fires a runner straight up every 1/6 s from where you
 * aim. Runners go straight up through the gates. Past the last gate row (or when a
 * zombie is close) they run at the nearest zombie, or at the base. A runner and a
 * zombie that touch both fall (a brute takes three runners). Zombies march down
 * slowly once you start; the base sends out more until it is knocked down.
 */
public final class Game {

    public static final double DT = 1.0 / 120;
    public static final int FIRE_STEPS = 20;
    public static final double W = 600, TOP = 1300;
    public static final double CANNON_Y = 70, SPAWN_Y = 92, LOSE_Y = 112;
    public static final double AIM_MIN = 20, AIM_MAX = 580;
    public static final double RUNNER_R = 7, ZOMBIE_R = 10, BRUTE_R = 15;
    public static final double RUN_SPEED = 320, ZOMBIE_SPEED = 10, BRUTE_SPEED = 8, SPAWNED_SPEED = 24;
    /** Runners turn toward a zombie closer than this, even among the gates. */
    public static final double SENSE = 130;
    public static final double HORDE_Y = 960, HORDE_DX = 23, HORDE_DY = 22;
    public static final double BASE_X0 = 235, BASE_X1 = 365, BASE_Y0 = 1205, BASE_Y1 = 1285;
    public static final int MAX_RUNNERS = 5000;
    /** Front-line columns runners pick targets from. */
    static final int COLS = 24;

    public enum State { READY, PLAY, WON, LOST }

    public enum Lose { NONE, OVERRUN, EMPTY }

    /** Things the screen and the sound want to know about. All optional. */
    public interface Listener {
        void shot(double x);

        void gate(Gate g, double x, int change);

        void hit(double x, double y, boolean brute, boolean fell);

        void baseHit(double x, double y);

        void ended(boolean won);
    }

    public final Level level;
    final Gate[] gates;
    public final double homeY;
    public State state = State.READY;
    public Lose lose = Lose.NONE;
    public Listener listener;

    /** Steps since the level was loaded (gates slide from the start); steps since the first shot. */
    int steps, playSteps;
    double aim = 300;
    boolean holding;
    int fireTimer;
    public int ammo;

    double[] rx = new double[256], ry = new double[256];
    boolean[] rdead = new boolean[256];
    public int rn;

    double[] zx, zy, zv;
    int[] zhp;
    boolean[] zbig;
    public int zn;
    public int baseHp;
    int spawnTimer, spawnCount;

    /** Bot probing: no zombies, runners past the gates are counted and taken away. */
    boolean probe;
    int probeCount;

    // scratch
    private final int[] front = new int[COLS];
    private final double[] frontY = new double[COLS];
    /** The lowest zombie (or the base) on the field. */
    private double lowest;
    private static final double CELL = 32;
    private static final int GX = 22, GY = 50;
    private final int[] head = new int[GX * GY];
    private int[] next = new int[0];

    public Game(Level level) {
        this.level = level;
        gates = new Gate[level.gates.length];
        double top = 0;
        for (int i = 0; i < gates.length; i++) {
            gates[i] = level.gates[i].copy();
            top = Math.max(top, gates[i].y);
        }
        homeY = top + 25;
        ammo = level.ammo;
        baseHp = level.baseHp;
        int n = level.zombies + level.brutes;
        int cap = n + 400;
        zx = new double[cap];
        zy = new double[cap];
        zv = new double[cap];
        zhp = new int[cap];
        zbig = new boolean[cap];
        placeHorde();
        for (Gate g : gates) g.off = g.offsetAt(0);
    }

    private Game(Game o) {
        level = o.level;
        gates = new Gate[o.gates.length];
        for (int i = 0; i < gates.length; i++) gates[i] = o.gates[i].copy();
        homeY = o.homeY;
        state = o.state;
        lose = o.lose;
        steps = o.steps;
        playSteps = o.playSteps;
        aim = o.aim;
        holding = o.holding;
        fireTimer = o.fireTimer;
        ammo = o.ammo;
        rx = o.rx.clone();
        ry = o.ry.clone();
        rdead = o.rdead.clone();
        rn = o.rn;
        zx = o.zx.clone();
        zy = o.zy.clone();
        zv = o.zv.clone();
        zhp = o.zhp.clone();
        zbig = o.zbig.clone();
        zn = o.zn;
        baseHp = o.baseHp;
        spawnTimer = o.spawnTimer;
        spawnCount = o.spawnCount;
        probe = o.probe;
        probeCount = o.probeCount;
    }

    public Game copy() {
        return new Game(this);
    }

    /** The horde stands in rows in front of the top of the lane; brutes spread through it. */
    private void placeHorde() {
        int n = level.zombies + level.brutes;
        if (n == 0) return;
        int cols = Math.max(6, Math.min(24, (int) Math.ceil(Math.sqrt(n * 2.5))));
        int every = level.brutes == 0 ? 0 : Math.max(1, n / level.brutes);
        int brutesLeft = level.brutes;
        for (int k = 0; k < n; k++) {
            int row = k / cols, col = k % cols;
            int inRow = Math.min(cols, n - row * cols);
            double x = 300 + (col - (inRow - 1) / 2.0) * HORDE_DX + (row % 2 == 1 ? 5 : -5);
            double y = HORDE_Y + row * HORDE_DY;
            boolean big = brutesLeft > 0 && every > 0 && (k % every == every / 2);
            if (big) brutesLeft--;
            addZombie(x, y, big, big ? BRUTE_SPEED : ZOMBIE_SPEED);
        }
        // any brutes not yet placed (rounding) turn the last zombies into brutes
        for (int k = zn - 1; k >= 0 && brutesLeft > 0; k--) {
            if (!zbig[k]) {
                zbig[k] = true;
                zhp[k] = 3;
                zv[k] = BRUTE_SPEED;
                brutesLeft--;
            }
        }
    }

    private void addZombie(double x, double y, boolean big, double v) {
        if (zn == zx.length) {
            int c = zn * 2;
            zx = java.util.Arrays.copyOf(zx, c);
            zy = java.util.Arrays.copyOf(zy, c);
            zv = java.util.Arrays.copyOf(zv, c);
            zhp = java.util.Arrays.copyOf(zhp, c);
            zbig = java.util.Arrays.copyOf(zbig, c);
        }
        zx[zn] = x;
        zy[zn] = y;
        zv[zn] = v;
        zhp[zn] = big ? 3 : 1;
        zbig[zn] = big;
        zn++;
    }

    private void addRunner(double x, double y) {
        if (rn >= MAX_RUNNERS) return;
        if (rn == rx.length) {
            int c = rn * 2;
            rx = java.util.Arrays.copyOf(rx, c);
            ry = java.util.Arrays.copyOf(ry, c);
            rdead = java.util.Arrays.copyOf(rdead, c);
        }
        rx[rn] = x;
        ry[rn] = y;
        rdead[rn] = false;
        rn++;
    }

    // ------------------------------------------------------------ input

    /** Aim at x and hold (fire) or not. */
    public void input(double x, boolean hold) {
        aim = Math.max(AIM_MIN, Math.min(AIM_MAX, x));
        holding = hold;
    }

    public void release() {
        holding = false;
    }

    public double aim() {
        return aim;
    }

    public boolean holding() {
        return holding;
    }

    public boolean over() {
        return state == State.WON || state == State.LOST;
    }

    public double time() {
        return steps * DT;
    }

    // ------------------------------------------------------------ step

    public void step() {
        double t = steps * DT;
        for (Gate g : gates) g.off = g.offsetAt(t);

        if (fireTimer > 0) fireTimer--;
        if (holding && ammo > 0 && fireTimer == 0 && !over()) {
            if (state == State.READY) state = State.PLAY;
            addRunner(aim, SPAWN_Y);
            ammo--;
            fireTimer = FIRE_STEPS;
            if (listener != null) listener.shot(aim);
        }

        boolean fight = state == State.PLAY && !probe;
        if (fight) {
            marchZombies();
            buildFront();
        }
        moveRunners(fight);
        if (fight) {
            collide();
            compactZombies();
        }
        compactRunners();
        if (state == State.PLAY) {
            playSteps++;
            if (!probe) checkEnd();
        }
        steps++;
    }

    private void marchZombies() {
        for (int i = 0; i < zn; i++) zy[i] -= zv[i] * DT;
        if (baseHp > 0 && level.spawnSteps > 0) {
            spawnTimer++;
            if (spawnTimer >= level.spawnSteps) {
                spawnTimer = 0;
                spawnCount++;
                double x = 300 + ((spawnCount % 3) - 1) * 28;
                addZombie(x, BASE_Y0 - 14, false, SPAWNED_SPEED);
            }
        }
    }

    /** For each column of the lane, the zombie nearest the cannon. */
    private void buildFront() {
        double[] fy = frontY;
        lowest = baseHp > 0 ? BASE_Y0 : Double.MAX_VALUE;
        for (int c = 0; c < COLS; c++) {
            front[c] = -1;
            fy[c] = Double.MAX_VALUE;
        }
        for (int i = 0; i < zn; i++) {
            int c = (int) (zx[i] / (W / COLS));
            c = Math.max(0, Math.min(COLS - 1, c));
            if (zy[i] < fy[c]) {
                fy[c] = zy[i];
                front[c] = i;
            }
            if (zy[i] < lowest) lowest = zy[i];
        }
    }

    private void moveRunners(boolean fight) {
        int n = rn;
        double step = RUN_SPEED * DT;
        for (int i = 0; i < n; i++) {
            if (rdead[i]) continue;
            double ox = rx[i], oy = ry[i];
            double nx = ox, ny = oy + step;
            // only runners past the gates, or near a zombie, look for something to run at
            if (fight && (oy > homeY || oy > lowest - SENSE)) {
                double best = Double.MAX_VALUE, tx = 0, ty = 0;
                for (int c = 0; c < COLS; c++) {
                    int z = front[c];
                    if (z < 0) continue;
                    double dx = zx[z] - ox, dy = zy[z] - oy;
                    double d = dx * dx + dy * dy;
                    if (d < best) {
                        best = d;
                        tx = zx[z];
                        ty = zy[z];
                    }
                }
                if (baseHp > 0) {
                    double bx = Math.max(BASE_X0, Math.min(BASE_X1, ox));
                    double dx = bx - ox, dy = BASE_Y0 - oy;
                    double d = dx * dx + dy * dy;
                    if (d < best) {
                        best = d;
                        tx = bx;
                        ty = BASE_Y0 + 4;
                    }
                }
                if (best < Double.MAX_VALUE && (oy > homeY || best < SENSE * SENSE)) {
                    double dx = tx - ox, dy = ty - oy;
                    double d = Math.sqrt(dx * dx + dy * dy);
                    if (d > 1e-9) {
                        double k = Math.min(step, d) / d;
                        nx = ox + dx * k;
                        ny = oy + dy * k;
                    }
                }
            }
            rx[i] = nx;
            ry[i] = ny;
            if (ny > oy) crossGates(i, ox, oy, nx, ny);
            if (rdead[i]) continue;
            if (probe && ny > homeY) {
                probeCount++;
                rdead[i] = true;
            } else if (ny > TOP + 40) {
                rdead[i] = true; // ran off the top with nothing left to fight
            }
        }
    }

    private void crossGates(int i, double ox, double oy, double nx, double ny) {
        for (Gate g : gates) {
            if (!(oy < g.y && ny >= g.y)) continue;
            if (!g.active()) continue;
            double x = ox + (nx - ox) * (g.y - oy) / (ny - oy);
            double a = g.left(), b = g.right();
            if (x < a || x > b) continue;
            switch (g.type) {
                case Gate.MUL:
                    for (int k = 1; k < g.value; k++) {
                        double off = ((k + 1) / 2) * 9.0 * (k % 2 == 1 ? 1 : -1);
                        double cx = Math.max(a + 5, Math.min(b - 5, x + off));
                        addRunner(cx, g.y + 0.5 + (k % 3) * 3);
                    }
                    event(g, x, g.value - 1);
                    break;
                case Gate.ADD:
                    g.used = true;
                    for (int k = 0; k < g.value; k++) {
                        double cx = a + (k + 0.5) * (b - a) / g.value;
                        addRunner(cx, g.y + 0.5 + (k % 4) * 5);
                    }
                    event(g, x, g.value);
                    break;
                case Gate.SUB:
                    g.counter--;
                    rdead[i] = true;
                    event(g, x, -1);
                    return;
                default: // DIV
                    int c = g.counter++;
                    if (c % g.value != 0) {
                        rdead[i] = true;
                        event(g, x, -1);
                        return;
                    }
            }
        }
    }

    private void event(Gate g, double x, int change) {
        if (listener != null) listener.gate(g, x, change);
    }

    private void collide() {
        // zombies into a grid
        java.util.Arrays.fill(head, -1);
        if (next.length < zn) next = new int[zx.length];
        for (int i = 0; i < zn; i++) {
            int c = cell(zx[i], zy[i]);
            next[i] = head[c];
            head[c] = i;
        }
        for (int i = 0; i < rn; i++) {
            if (rdead[i]) continue;
            double x = rx[i], y = ry[i];
            if (baseHp > 0 && x > BASE_X0 - RUNNER_R && x < BASE_X1 + RUNNER_R && y > BASE_Y0 - RUNNER_R) {
                rdead[i] = true;
                baseHp--;
                if (listener != null) listener.baseHit(x, y);
                continue;
            }
            int cx = (int) Math.floor((x + 32) / CELL), cy = (int) Math.floor(y / CELL);
            search:
            for (int gy = cy - 1; gy <= cy + 1; gy++) {
                if (gy < 0 || gy >= GY) continue;
                for (int gx = cx - 1; gx <= cx + 1; gx++) {
                    if (gx < 0 || gx >= GX) continue;
                    for (int z = head[gy * GX + gx]; z >= 0; z = next[z]) {
                        if (zhp[z] <= 0) continue;
                        double r = RUNNER_R + (zbig[z] ? BRUTE_R : ZOMBIE_R);
                        double dx = zx[z] - x, dy = zy[z] - y;
                        if (dx * dx + dy * dy < r * r) {
                            rdead[i] = true;
                            zhp[z]--;
                            if (listener != null) listener.hit(zx[z], zy[z], zbig[z], zhp[z] == 0);
                            break search;
                        }
                    }
                }
            }
        }
    }

    private static int cell(double x, double y) {
        int cx = (int) Math.floor((x + 32) / CELL), cy = (int) Math.floor(y / CELL);
        cx = Math.max(0, Math.min(GX - 1, cx));
        cy = Math.max(0, Math.min(GY - 1, cy));
        return cy * GX + cx;
    }

    private void compactZombies() {
        int j = 0;
        for (int i = 0; i < zn; i++) {
            if (zhp[i] <= 0) continue;
            if (j != i) {
                zx[j] = zx[i];
                zy[j] = zy[i];
                zv[j] = zv[i];
                zhp[j] = zhp[i];
                zbig[j] = zbig[i];
            }
            j++;
        }
        zn = j;
    }

    private void compactRunners() {
        int j = 0;
        for (int i = 0; i < rn; i++) {
            if (rdead[i]) continue;
            if (j != i) {
                rx[j] = rx[i];
                ry[j] = ry[i];
            }
            rdead[j] = false;
            j++;
        }
        rn = j;
    }

    private void checkEnd() {
        if (zn == 0 && baseHp <= 0) {
            end(State.WON, Lose.NONE);
            return;
        }
        for (int i = 0; i < zn; i++) {
            if (zy[i] < LOSE_Y) {
                end(State.LOST, Lose.OVERRUN);
                return;
            }
        }
        if (ammo == 0 && rn == 0) end(State.LOST, Lose.EMPTY);
    }

    private void end(State s, Lose l) {
        state = s;
        lose = l;
        holding = false;
        if (listener != null) listener.ended(s == State.WON);
    }

    // ------------------------------------------------------------ for drawing and tests

    public int gateCount() {
        return gates.length;
    }

    public Gate gate(int i) {
        return gates[i];
    }

    public double runnerX(int i) {
        return rx[i];
    }

    public double runnerY(int i) {
        return ry[i];
    }

    public double zombieX(int i) {
        return zx[i];
    }

    public double zombieY(int i) {
        return zy[i];
    }

    public boolean zombieBig(int i) {
        return zbig[i];
    }

    public int zombieHp(int i) {
        return zhp[i];
    }

    /** Hits still needed to clear the zombies on the field (not counting the base). */
    public int zombieHpLeft() {
        int s = 0;
        for (int i = 0; i < zn; i++) s += zhp[i];
        return s;
    }

    public int steps() {
        return steps;
    }
}
