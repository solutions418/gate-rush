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
 * <p>The bot plays in slices of half a second. In each slice it drags the squad
 * toward one of eight spots across the road. It searches ahead (a beam search: it
 * keeps the best few ways of playing so far and tries every spot from each). Each
 * move is also tried 0.15 s late and 25 units off either way, and counts only as
 * well as the worst of those. Ways of playing are rated by the squad's firepower
 * (counting the gate it is lined up for), the zombies still left to shoot, and any
 * obstacle it is heading into.
 *
 * <p>For each level and layout seed it finds the toughest zombies the bot can
 * beat in a way that holds up to sloppy play (below), and sets the level to a
 * share of that (75% at level 1 up to 95% at the last). A layout is only kept
 * if, at that toughness:
 * <ul>
 * <li>the bot's run wins;</li>
 * <li>at least 11 of 12 runs win when every move is up to 25 units off and up to
 *     0.15 s late, at random (a person's play);</li>
 * <li>standing still anywhere (every 20 units across the road) loses, so you have
 *     to pick gates and dodge.</li>
 * </ul>
 * Layouts that only hold up with very weak zombies (decided by something other
 * than the fight) are passed over for the next seed.
 * Rewrites the LAB section of Levels.java and the test Plans.java.
 *
 * <pre>
 * javac -d /tmp/lab app/src/main/java/io/github/solutions418/gaterush/{Gate,Level,Levels,Game}.java tools/Lab.java
 * java -cp /tmp/lab io.github.solutions418.gaterush.Lab [seeds] [write] [from to]
 * </pre>
 */
public class Lab {

    /** Steps per move (half a second). */
    static final int SLICE = 30;
    /** Spots the bot drags to. */
    static final double[] SPOTS = {40, 110, 180, 250, 350, 420, 490, 560};
    static final int BEAM = 5;
    static final int TRIALS = 12, NEED = 11;
    static final double NOISE = 25;
    /** Noisy runs also make each move up to this many steps (0.15 s) late. */
    static final int LATE = 9;
    static final int END_STEPS = 60 * 90;

    static int SEED_TRIES = 12;

    // ------------------------------------------------------------ playing a plan

    /** Plays a plan: one digit per half second, the spot to drag to. */
    static Game play(Level lv, String plan, double noise, long seed) {
        Game g = new Game(lv);
        long s = seed * 0x9E3779B97F4A7C15L + 1;
        double prev = g.x;
        for (int i = 0; i < plan.length() && !g.over(); i++) {
            double tx = SPOTS[plan.charAt(i) - '0'];
            int late = 0;
            if (noise > 0) {
                s = s * 6364136223846793005L + 1442695040888963407L;
                tx += ((s >>> 11) * 0x1.0p-53 * 2 - 1) * noise;
                s = s * 6364136223846793005L + 1442695040888963407L;
                late = (int) ((s >>> 11) * 0x1.0p-53 * (LATE + 1));
            }
            for (int k = 0; k < SLICE && !g.over(); k++) {
                g.input(k < late ? prev : tx);
                g.step();
            }
            prev = tx;
        }
        for (int k = 0; k < END_STEPS && !g.over(); k++) g.step();
        return g;
    }

    /** Stands still at x the whole level. */
    static Game still(Level lv, double x) {
        Game g = new Game(lv);
        g.input(x);
        for (int k = 0; k < 60 * 200 && !g.over(); k++) g.step();
        return g;
    }

    static int noisyWins(Level lv, String plan) {
        int w = 0;
        for (int t = 1; t <= TRIALS; t++) if (play(lv, plan, NOISE, t).state == Game.State.WON) w++;
        return w;
    }

    /** The spot (x) where standing still does best, or -1 if standing still always loses. */
    static int stillWins(Level lv) {
        for (int x = 20; x <= 580; x += 20) if (still(lv, x).state == Game.State.WON) return x;
        return -1;
    }

    // ------------------------------------------------------------ the bot

    static final class Node {
        final Game g;
        final String plan;
        final double score;

        Node(Game g, String plan, double score) {
            this.g = g;
            this.plan = plan;
            this.score = score;
        }
    }

    static double score(Game g) {
        if (g.state == Game.State.LOST) return Double.NEGATIVE_INFINITY;
        if (g.state == Game.State.WON) return Double.POSITIVE_INFINITY;
        double f = g.firepower();
        double fl = f;
        int ng = g.nextGate;
        if (ng < g.level.gates() && g.gateY(ng) < 500) {
            // lined up for one side; too near the middle counts as the worse one
            double fs = Double.MAX_VALUE;
            for (int side = 0; side < 2; side++) {
                if (Math.abs(g.x - Game.MID) > 60 && (g.x < Game.MID ? 0 : 1) != side) continue;
                Game h = new Game(g);
                h.apply(side == 0 ? g.level.lt[ng] : g.level.rt[ng], side == 0 ? g.level.lv[ng] : g.level.rv[ng]);
                fs = Math.min(fs, h.n <= 0 ? 1e-6 : h.firepower());
            }
            fl = fs;
        }
        double threat = 0;
        for (int i = g.lo; i < g.wake; i++) {
            if (!g.walking(i)) continue;
            double near = 1 + Math.max(0, 900 - g.zy[i]) / 300;
            threat += g.hp[i] * near;
        }
        threat /= Math.max(f, 1e-6);
        double crash = 0;
        double hw = g.halfWidth() + 30;
        for (int i = 0; i < g.level.obstacles(); i++) {
            if (g.spent[i]) continue;
            double oy = g.obstacleY(i);
            if (oy < -40 || oy > 450) continue;
            double over = Math.min(g.x + hw, g.obstacleX1(i) + 10) - Math.max(g.x - hw, g.obstacleX0(i) - 10);
            if (over > 0) crash += Math.min(1, over / (2 * hw)) * (1.5 - oy / 450);
        }
        return 3 * Math.log(Math.max(fl, 1e-6)) + Math.log(Math.max(g.n, 1)) - 0.25 * threat - 2.5 * crash;
    }

    /** Plays the level; the plan of a winning run, or null. */
    static String bot(Level lv) {
        List<Node> beam = new ArrayList<>();
        Game root = new Game(lv);
        beam.add(new Node(root, "", 0));
        int maxSlices = (int) ((lv.length + 2000) / Game.SCROLL / (SLICE * Game.DT));
        for (int sl = 0; sl < maxSlices && !beam.isEmpty(); sl++) {
            List<Node> next = new ArrayList<>();
            for (Node nd : beam) {
                for (int c = 0; c < SPOTS.length; c++) {
                    Game h = new Game(nd.g);
                    h.input(SPOTS[c]);
                    for (int k = 0; k < SLICE && !h.over(); k++) h.step();
                    if (h.state == Game.State.WON) return nd.plan + c;
                    double sc = score(h);
                    if (sc == Double.NEGATIVE_INFINITY) continue;
                    // the same move made a little late, or a little off, must hold up too
                    for (int v = 0; v < 3 && sc > Double.NEGATIVE_INFINITY; v++) {
                        Game q = new Game(nd.g);
                        double prev = q.target, tx = SPOTS[c] + (v == 1 ? NOISE : v == 2 ? -NOISE : 0);
                        for (int k = 0; k < SLICE && !q.over(); k++) {
                            q.input(v == 0 && k < LATE ? prev : tx);
                            q.step();
                        }
                        if (q.state != Game.State.WON) sc = Math.min(sc, score(q));
                    }
                    if (sc == Double.NEGATIVE_INFINITY) continue;
                    next.add(new Node(h, nd.plan + c, sc));
                }
            }
            next.sort((a, b) -> Double.compare(b.score, a.score));
            // keep the best few, at most two near the same spot
            List<Node> keep = new ArrayList<>();
            int[] near = new int[SPOTS.length + 2];
            for (Node nd : next) {
                int bucket = (int) (nd.g.x / 75);
                if (near[bucket] >= 2) continue;
                near[bucket]++;
                keep.add(nd);
                if (keep.size() >= BEAM) break;
            }
            beam = keep;
        }
        return null;
    }

    // ------------------------------------------------------------ tuning

    static double share(int n) {
        return 0.75 + 0.2 * (n - 1) / 35.0;
    }

    static final class Result {
        int n;
        long seed;
        double tough, max;
        String plan;
        int noisy;
    }

    /** The bot wins, and so do 11 of 12 sloppy runs of its plan. */
    static String ok(Level lv) {
        String plan = bot(lv);
        if (plan == null || noisyWins(lv, plan) < NEED) return null;
        return plan;
    }

    /** The toughest zombies at which the bot's play holds up to sloppy play. */
    static double maxTough(int n, long seed) {
        double lo = 0, hi = 0.2;
        while (hi < 20 && ok(Levels.build(n, seed, hi)) != null) {
            lo = hi;
            hi *= 2;
        }
        if (lo == 0) {
            lo = hi / 8;
            if (ok(Levels.build(n, seed, lo)) == null) return 0;
        }
        for (int i = 0; i < 6; i++) {
            double mid = Math.sqrt(lo * hi);
            if (ok(Levels.build(n, seed, mid)) != null) lo = mid;
            else hi = mid;
        }
        return lo;
    }

    /** Layouts that only hold up with zombies weaker than this are decided by something else: skip them. */
    static final double MIN_MAX = 0.16;

    static Result tune(int n) {
        Result fallback = null;
        for (long seed = 1; seed <= SEED_TRIES; seed++) {
            double max = maxTough(n, seed);
            if (max <= 0) {
                System.out.printf(Locale.US, "  L%d seed %d: never holds up%n", n, seed);
                continue;
            }
            if (max < MIN_MAX && fallback != null && fallback.max >= max) continue;
            double tough = max * share(n);
            String plan = null;
            Level lv = null;
            for (int k = 0; k < 10 && plan == null; k++) {
                tough = Math.round(tough * 10000) / 10000.0;
                lv = Levels.build(n, seed, tough);
                plan = ok(lv);
                if (plan == null) tough *= 0.97;
            }
            if (plan == null) {
                System.out.printf(Locale.US, "  L%d seed %d: no robust toughness%n", n, seed);
                continue;
            }
            int sw = stillWins(lv);
            if (sw >= 0) {
                System.out.printf(Locale.US, "  L%d seed %d: standing at %d wins%n", n, seed, sw);
                continue;
            }
            Result r = new Result();
            r.n = n;
            r.seed = seed;
            r.tough = tough;
            r.max = max;
            r.plan = plan;
            r.noisy = noisyWins(lv, plan);
            if (max >= MIN_MAX) return r;
            System.out.printf(Locale.US, "  L%d seed %d: weak zombies only (%.3f)%n", n, seed, max);
            fallback = r;
        }
        return fallback;
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) SEED_TRIES = Integer.parseInt(args[0]);
        boolean write = args.length > 1 && args[1].equals("write");
        int from = 1, to = Levels.count();
        if (args.length > 2) {
            from = Integer.parseInt(args[2]);
            to = Integer.parseInt(args[3]);
        }
        ExecutorService ex = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors());
        List<Future<Result>> fs = new ArrayList<>();
        for (int n = from; n <= to; n++) {
            final int nn = n;
            fs.add(ex.submit(() -> tune(nn)));
        }
        Result[] res = new Result[Levels.count() + 1];
        boolean ok = true;
        for (int i = 0; i < fs.size(); i++) {
            Result r = fs.get(i).get();
            int n = from + i;
            if (r == null) {
                System.out.printf("L%d: NO LAYOUT%n", n);
                ok = false;
                continue;
            }
            res[n] = r;
            Level lv = Levels.build(n, r.seed, r.tough);
            Game g = play(lv, r.plan, 0, 0);
            System.out.printf(Locale.US, "L%2d seed %2d tough %.4f (max %.4f) noisy %d/12 squad %d gun %d spread %d rate %.2f lost %d slices %d zombies %d obs %d%n",
                    n, r.seed, r.tough, r.max, r.noisy, g.n, g.gun, g.spread, g.rate, g.lost, r.plan.length(),
                    lv.zombies(), lv.obstacles());
        }
        ex.shutdown();
        if (write && ok && from == 1 && to == Levels.count()) write(res);
        else if (write) System.out.println("not written");
    }

    static void write(Result[] res) throws IOException {
        int c = Levels.count();
        StringBuilder sb = new StringBuilder();
        sb.append("    // LAB-BEGIN (written by tools/Lab.java)\n");
        sb.append("    static final long[] SEEDS = {\n            ");
        for (int n = 1; n <= c; n++) {
            sb.append(res[n].seed).append(", ");
            if (n % 18 == 0 && n < c) sb.append("\n            ");
        }
        sb.setLength(sb.length() - 1);
        sb.append("\n    };\n");
        sb.append("    /** How tough the zombies are: seconds of the squad's fire a wave takes, roughly. */\n");
        sb.append("    static final double[] TOUGH = {\n            ");
        for (int n = 1; n <= c; n++) {
            sb.append(String.format(Locale.US, "%.4f", res[n].tough)).append(", ");
            if (n % 9 == 0 && n < c) sb.append("\n            ");
        }
        sb.setLength(sb.length() - 1);
        sb.append("\n    };\n    // LAB-END");
        Path lp = Path.of("app/src/main/java/io/github/solutions418/gaterush/Levels.java");
        String s = Files.readString(lp, StandardCharsets.UTF_8);
        int a = s.indexOf("    // LAB-BEGIN"), b = s.indexOf("// LAB-END") + "// LAB-END".length();
        s = s.substring(0, a) + sb + s.substring(b);
        Files.writeString(lp, s, StandardCharsets.UTF_8);

        StringBuilder p = new StringBuilder();
        p.append("package io.github.solutions418.gaterush;\n\n");
        p.append("/** The test bot's winning runs (written by tools/Lab.java): one digit per half second, the spot it drags to. */\n");
        p.append("final class Plans {\n\n    private Plans() {\n    }\n\n");
        p.append("    /** Spots across the road, by digit. */\n");
        p.append("    static final double[] SPOTS = {40, 110, 180, 250, 350, 420, 490, 560};\n");
        p.append("    static final int SLICE = ").append(SLICE).append(";\n\n");
        p.append("    static final String[] PLANS = {\n");
        for (int n = 1; n <= c; n++) p.append("            \"").append(res[n].plan).append("\",\n");
        p.append("    };\n\n    static String get(int n) {\n        return PLANS[n - 1];\n    }\n}\n");
        Files.writeString(Path.of("app/src/test/java/io/github/solutions418/gaterush/Plans.java"), p.toString(),
                StandardCharsets.UTF_8);
        System.out.println("written");
    }
}
