package io.github.solutions418.gaterush;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Level tuning helper (not part of the app).
 *
 * <p>For every level it tries a number of layout seeds. On each, a bot plays: every
 * 1/6 s (one shot) it works out how many runners a shot aimed at each spot would
 * bring past the gates, and fires at the spot whose neighbourhood (±20 units) does
 * best, or holds fire if a sliding gate will line up better soon. Then the horde is
 * made as big as the bot can just beat, and cut back to a share of that, so:
 * <ul>
 * <li>the bot's run still wins, and so do 11 of 12 runs with every shot aimed up to
 *     20 units off and fired up to 50 ms late, at random (a person's aim);</li>
 * <li>holding the cannon in the middle loses (from level 3), and from level 12 so
 *     does holding it at any one spot: you have to move and pick gates.</li>
 * </ul>
 * The seed whose horde comes closest to the planned size for that level is kept.
 * Rewrites the LAB section of Levels.java and the test Plans.java.
 *
 * <pre>
 * javac -d /tmp/lab app/src/main/java/io/github/solutions418/gaterush/{Gate,Level,Levels,Game}.java tools/Lab.java
 * java -cp /tmp/lab io.github.solutions418.gaterush.Lab [seeds] [write]
 * </pre>
 */
public class Lab {

    static int SEEDS = 16;
    static final int TRIALS = 12, NEED = 11;
    static final double NOISE = 20;
    /** Noisy runs also fire each shot up to this many steps (50 ms) late. */
    static final int LATE = 6;
    static final int MAX_WAITS = 30;
    static final int PLAN_HORDE = 2500;
    static final int END_STEPS = 120 * 150;

    // ------------------------------------------------------------ playing a plan

    /** Plays a plan (one entry per shot slot: x to fire at, or -1 to hold fire). */
    static Game play(Level lv, int[] plan, double noise, long seed) {
        Game g = new Game(lv);
        long s = seed * 0x9E3779B97F4A7C15L + 1;
        for (int x : plan) {
            if (g.over()) break;
            double aim = x;
            int late = 0;
            if (x >= 0 && noise > 0) {
                s = s * 6364136223846793005L + 1442695040888963407L;
                aim += ((s >>> 11) * 0x1.0p-53 * 2 - 1) * noise;
                s = s * 6364136223846793005L + 1442695040888963407L;
                late = (int) ((s >>> 11) * 0x1.0p-53 * (LATE + 1));
            }
            for (int k = 0; k < Game.FIRE_STEPS; k++) {
                g.input(x < 0 ? g.aim() : aim, x >= 0 && k >= late);
                g.step();
            }
        }
        g.release();
        for (int k = 0; k < END_STEPS && !g.over(); k++) g.step();
        return g;
    }

    static boolean wins(Level lv, int[] plan) {
        return play(lv, plan, 0, 0).state == Game.State.WON;
    }

    static int noisyWins(Level lv, int[] plan) {
        int w = 0;
        for (int t = 1; t <= TRIALS; t++) if (play(lv, plan, NOISE, t).state == Game.State.WON) w++;
        return w;
    }

    static int[] hold(int ammo, int x) {
        int[] p = new int[ammo];
        java.util.Arrays.fill(p, x);
        return p;
    }

    // ------------------------------------------------------------ the bot

    /** Runners that one shot at x, fired at step s, brings past the gates (gates as they are now). */
    static int value(Gate[] now, double x, int s) {
        Gate[] gs = new Gate[now.length];
        for (int i = 0; i < gs.length; i++) gs[i] = now[i].copy();
        double step = Game.RUN_SPEED * Game.DT;
        double[] xs = new double[4096];
        double[] from = new double[4096];
        int n = 1;
        xs[0] = Math.max(Game.AIM_MIN, Math.min(Game.AIM_MAX, x));
        from[0] = -1;
        for (Gate g : gs) {
            if (!g.active()) continue;
            int sc = s + (int) Math.ceil((g.y - Game.SPAWN_Y) / step) - 1;
            double off = g.offsetAt(sc * Game.DT);
            double a = g.x0 + off, b = g.x1 + off;
            int m = n;
            for (int i = 0; i < m; i++) {
                if (from[i] >= g.y || Double.isNaN(xs[i])) continue;
                double rx = xs[i];
                if (rx < a || rx > b || !g.active()) continue;
                switch (g.type) {
                    case Gate.MUL:
                        for (int k = 1; k < g.value && n < xs.length; k++) {
                            double o = ((k + 1) / 2) * 9.0 * (k % 2 == 1 ? 1 : -1);
                            xs[n] = Math.max(a + 5, Math.min(b - 5, rx + o));
                            from[n++] = g.y + 0.5;
                        }
                        break;
                    case Gate.ADD:
                        g.used = true;
                        for (int k = 0; k < g.value && n < xs.length; k++) {
                            xs[n] = a + (k + 0.5) * (b - a) / g.value;
                            from[n++] = g.y + 0.5;
                        }
                        break;
                    case Gate.SUB:
                        g.counter--;
                        xs[i] = Double.NaN;
                        break;
                    default:
                        if (g.counter++ % g.value != 0) xs[i] = Double.NaN;
                }
            }
        }
        int alive = 0;
        for (int i = 0; i < n; i++) if (!Double.isNaN(xs[i])) alive++;
        return alive;
    }

    static final int[] CANDIDATES;

    static {
        List<Integer> c = new ArrayList<>();
        for (int x = 20; x <= 580; x += 10) c.add(x);
        CANDIDATES = c.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Best spot to fire at, for gates as they are, at step s: [x, robust value]. */
    static double[] bestShot(Gate[] gs, int s) {
        int nc = CANDIDATES.length;
        double[] v = new double[nc];
        for (int i = 0; i < nc; i++) v[i] = value(gs, CANDIDATES[i], s);
        double best = -1;
        int at = nc / 2;
        for (int i = 0; i < nc; i++) {
            double mn = Double.MAX_VALUE, sum = 0;
            int cnt = 0;
            for (int j = i - 2; j <= i + 2; j++) {
                double vv = v[Math.max(0, Math.min(nc - 1, j))];
                mn = Math.min(mn, vv);
                sum += vv;
                cnt++;
            }
            double r = 0.6 * mn + 0.4 * sum / cnt;
            if (r > best + 1e-9) {
                best = r;
                at = i;
            }
        }
        return new double[]{CANDIDATES[at], best};
    }

    static int[] bot(Level lv) {
        Game g = new Game(lv);
        boolean moving = lv.hasMovingGates();
        List<Integer> plan = new ArrayList<>();
        int waits = 0;
        while (g.ammo > 0 && !g.over() && plan.size() < 600) {
            double[] now = bestShot(g.gates, g.steps);
            int x = (int) now[0];
            if (moving && waits < MAX_WAITS) {
                double fut = 0;
                for (int k = 1; k <= 6; k++) fut = Math.max(fut, bestShot(g.gates, g.steps + k * Game.FIRE_STEPS)[1]);
                if (fut > now[1] * 1.2 + 0.5) x = -1;
            }
            if (x < 0) waits++;
            else waits = 0;
            plan.add(x);
            g.input(x < 0 ? g.aim() : x, x >= 0);
            for (int k = 0; k < Game.FIRE_STEPS; k++) g.step();
        }
        return plan.stream().mapToInt(Integer::intValue).toArray();
    }

    // ------------------------------------------------------------ sizing a level

    static final class Result {
        int n;
        long seed;
        int capacity, horde, noisy;
        boolean centerLoses, fixedLoses;
        int bestFixedX;
        int[] plan;
        String note = "";
        boolean ok;

        double target() {
            return 40 + 11 * (n - 1);
        }
    }

    static double share(int n) {
        return 0.62 + 0.23 * (n - 1) / 35.0;
    }

    /** Biggest horde the plan beats. */
    static int capacity(int n, long seed, int[] plan) {
        int lo = 4, hi = 8;
        while (hi < 6000 && wins(Levels.build(n, seed, hi), plan)) {
            lo = hi;
            hi *= 2;
        }
        if (!wins(Levels.build(n, seed, lo), plan)) return 0;
        while (hi - lo > 1) {
            int m = (lo + hi) / 2;
            if (wins(Levels.build(n, seed, m), plan)) lo = m;
            else hi = m;
        }
        return lo;
    }

    static Result tune(int n, long seed) {
        Result r = new Result();
        r.n = n;
        r.seed = seed;
        // plan against a horde too big to beat, so the bot uses every runner
        int[] plan = bot(Levels.build(n, seed, PLAN_HORDE));
        int cap = capacity(n, seed, plan);
        r.capacity = cap;
        int h = (int) Math.floor(cap * share(n));
        Level lv = Levels.build(n, seed, h);
        r.plan = plan;
        r.horde = h;
        r.centerLoses = !wins(lv, hold(lv.ammo, 300));
        int bestFixed = -1, bestHp = Integer.MAX_VALUE;
        r.fixedLoses = true;
        for (int x = 20; x <= 580; x += 20) {
            Game g = play(lv, hold(lv.ammo, x), 0, 0);
            if (g.state == Game.State.WON) r.fixedLoses = false;
            int left = g.state == Game.State.WON ? -1 : g.zombieHpLeft() + g.baseHp;
            if (left < bestHp) {
                bestHp = left;
                bestFixed = x;
            }
        }
        r.bestFixedX = bestFixed;
        return r;
    }

    /** Checks the noisy runs, cutting the horde back a little until 11 of 12 win. */
    static void settle(Result r) {
        for (int tries = 0; tries < 12; tries++) {
            Level lv = Levels.build(r.n, r.seed, r.horde);
            if (!wins(lv, r.plan)) {
                r.horde = (int) (r.horde * 0.96);
                continue;
            }
            r.noisy = noisyWins(lv, r.plan);
            if (r.noisy >= NEED) break;
            r.horde = (int) (r.horde * 0.96);
        }
        Level lv = Levels.build(r.n, r.seed, r.horde);
        r.centerLoses = !wins(lv, hold(lv.ammo, 300));
        r.fixedLoses = true;
        for (int x = 20; x <= 580; x += 20) if (wins(lv, hold(lv.ammo, x))) r.fixedLoses = false;
        r.ok = wins(lv, r.plan) && r.noisy >= NEED && (r.n < 3 || r.centerLoses) && (r.n < 12 || r.fixedLoses);
    }

    static Result level(int n) {
        List<Result> rs = new ArrayList<>();
        for (long s = 1; s <= SEEDS; s++) {
            Result r = tune(n, s);
            if (r.capacity <= 0) continue;
            if (n >= 3 && !r.centerLoses) continue;
            if (n >= 12 && !r.fixedLoses) continue;
            rs.add(r);
        }
        rs.sort((a, b) -> Double.compare(Math.abs(Math.log(a.horde / a.target())), Math.abs(Math.log(b.horde / b.target()))));
        Result fallback = null;
        for (Result r : rs) {
            settle(r);
            if (r.ok) return r;
            if (fallback == null) fallback = r;
        }
        if (fallback == null) {
            fallback = tune(n, 1);
            settle(fallback);
        }
        fallback.note = " NOT OK";
        return fallback;
    }

    // ------------------------------------------------------------ output

    static String encode(int[] plan) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < plan.length; ) {
            int j = i;
            while (j < plan.length && plan[j] == plan[i]) j++;
            if (b.length() > 0) b.append(' ');
            b.append(plan[i]);
            if (j - i > 1) b.append('*').append(j - i);
            i = j;
        }
        return b.toString();
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) SEEDS = Integer.parseInt(args[0]);
        boolean write = args.length > 1 && args[1].equals("write");
        int count = Levels.count();
        ExecutorService ex = Executors.newFixedThreadPool(Math.max(1, Runtime.getRuntime().availableProcessors()));
        List<Future<Result>> fs = new ArrayList<>();
        for (int n = 1; n <= count; n++) {
            final int k = n;
            fs.add(ex.submit(() -> level(k)));
        }
        Result[] out = new Result[count];
        for (int n = 1; n <= count; n++) {
            Result r = fs.get(n - 1).get();
            out[n - 1] = r;
            Level lv = Levels.build(n, r.seed, r.horde);
            Game g = play(lv, r.plan, 0, 0);
            int shots = 0, waits = 0;
            for (int x : r.plan) if (x < 0) waits++; else shots++;
            System.out.printf(Locale.US,
                    "L%2d seed %2d  horde %4d (cap %4d, target %3.0f) zombies %3d brutes %3d base %3d  ammo %2d shots %2d waits %2d  noisy %2d/%d  center %s fixed %s  won in %.1f s%s%n",
                    n, r.seed, r.horde, r.capacity, r.target(), lv.zombies, lv.brutes, lv.baseHp, lv.ammo, shots, waits,
                    r.noisy, TRIALS, r.centerLoses ? "loses" : "WINS", r.fixedLoses ? "loses" : "wins", g.playSteps * Game.DT, r.note);
        }
        ex.shutdown();
        if (write) writeFiles(out);
    }

    static void writeFiles(Result[] out) throws IOException {
        Path lv = Path.of("app/src/main/java/io/github/solutions418/gaterush/Levels.java");
        String src = Files.readString(lv);
        StringBuilder b = new StringBuilder();
        b.append("// LAB-BEGIN (written by tools/Lab.java)\n");
        b.append("    static final long[] SEEDS = {");
        for (int i = 0; i < out.length; i++) b.append(i % 18 == 0 ? "\n            " : " ").append(out[i].seed).append(',');
        b.append("\n    };\n    /** Hits the horde takes (brutes count 3). */\n    static final int[] HORDE = {");
        for (int i = 0; i < out.length; i++) b.append(i % 12 == 0 ? "\n            " : " ").append(out[i].horde).append(',');
        b.append("\n    };\n    // LAB-END");
        int a = src.indexOf("// LAB-BEGIN"), e = src.indexOf("// LAB-END") + "// LAB-END".length();
        Files.writeString(lv, src.substring(0, a) + b + src.substring(e), StandardCharsets.UTF_8);

        StringBuilder p = new StringBuilder();
        p.append("package io.github.solutions418.gaterush;\n\n");
        p.append("/** The Lab bot's winning shots for every level (x to fire at, -1 = hold fire; \"x*k\" = k times). Written by tools/Lab.java. */\n");
        p.append("final class Plans {\n\n    private Plans() {\n    }\n\n    static final String[] PLANS = {\n");
        for (Result r : out) p.append("            \"").append(encode(r.plan)).append("\",\n");
        p.append("    };\n\n    static int[] get(int n) {\n");
        p.append("        String[] t = PLANS[n - 1].split(\" \");\n");
        p.append("        java.util.List<Integer> l = new java.util.ArrayList<>();\n");
        p.append("        for (String s : t) {\n            int k = s.indexOf('*');\n");
        p.append("            int x = Integer.parseInt(k < 0 ? s : s.substring(0, k));\n");
        p.append("            int c = k < 0 ? 1 : Integer.parseInt(s.substring(k + 1));\n");
        p.append("            for (int i = 0; i < c; i++) l.add(x);\n        }\n");
        p.append("        return l.stream().mapToInt(Integer::intValue).toArray();\n    }\n}\n");
        Files.writeString(Path.of("app/src/test/java/io/github/solutions418/gaterush/Plans.java"), p.toString(), StandardCharsets.UTF_8);
    }
}
