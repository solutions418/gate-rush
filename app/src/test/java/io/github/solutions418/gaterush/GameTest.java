package io.github.solutions418.gaterush;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The rules, and proof that every level can be beaten (and isn't beaten by ignoring the gates). */
public class GameTest {

    /** Plays a plan the way tools/Lab.java does: one digit per half second, the spot to drag to. */
    static Game play(Level lv, String plan, double noise, long seed) {
        Game g = new Game(lv);
        long s = seed * 0x9E3779B97F4A7C15L + 1;
        double prev = g.x;
        for (int i = 0; i < plan.length() && !g.over(); i++) {
            double tx = Plans.SPOTS[plan.charAt(i) - '0'];
            int late = 0;
            if (noise > 0) {
                s = s * 6364136223846793005L + 1442695040888963407L;
                tx += ((s >>> 11) * 0x1.0p-53 * 2 - 1) * noise;
                s = s * 6364136223846793005L + 1442695040888963407L;
                late = (int) ((s >>> 11) * 0x1.0p-53 * 10);
            }
            for (int k = 0; k < Plans.SLICE && !g.over(); k++) {
                g.input(k < late ? prev : tx);
                g.step();
            }
            prev = tx;
        }
        for (int k = 0; k < 60 * 90 && !g.over(); k++) g.step();
        return g;
    }

    /** Stands still at x (the squad slides there and stays). */
    static Game still(Level lv, double x) {
        Game g = new Game(lv);
        g.input(x);
        for (int k = 0; k < 60 * 200 && !g.over(); k++) g.step();
        return g;
    }

    static Game run(Game g, double seconds) {
        for (int k = 0; k < seconds * 60 && !g.over(); k++) g.step();
        return g;
    }

    // ------------------------------------------------------------ the levels

    @Test
    public void thereAreEnoughLevels() {
        assertTrue(Levels.count() >= 30);
        assertEquals(Levels.SEEDS.length, Levels.TOUGH.length);
        assertEquals(Levels.count(), Plans.PLANS.length);
    }

    @Test
    public void everyLevelCanBeBeaten() {
        for (int n = 1; n <= Levels.count(); n++) {
            Game g = play(Levels.get(n), Plans.get(n), 0, 0);
            assertEquals("level " + n, Game.State.WON, g.state);
        }
    }

    /** Every move up to 25 units off and up to 0.15 s late: still wins (11 of 12). */
    @Test
    public void everyLevelForgivesSloppyPlay() {
        for (int n = 1; n <= Levels.count(); n++) {
            int wins = 0;
            for (int t = 1; t <= 12; t++) if (play(Levels.get(n), Plans.get(n), 25, t).state == Game.State.WON) wins++;
            assertTrue("level " + n + ": " + wins + "/12", wins >= 11);
        }
    }

    /** Ignoring the gates (standing still anywhere, so always the same side) loses every level. */
    @Test
    public void ignoringTheGatesLoses() {
        for (int n = 1; n <= Levels.count(); n++) {
            Level lv = Levels.get(n);
            for (int x = 20; x <= 580; x += 20) {
                assertNotEquals("level " + n + " at " + x, Game.State.WON, still(lv, x).state);
            }
        }
    }

    @Test
    public void levelsGetHarder() {
        int bosses = 0;
        for (int n = 1; n <= Levels.count(); n++) {
            Level lv = Levels.get(n);
            assertEquals(Levels.pairs(n), lv.gates());
            assertEquals(n >= 3, lv.obstacles() > 0);
            assertEquals(n >= 4, lv.count(Level.RUNNER) > 0);
            assertEquals(n >= 7, lv.count(Level.BRUTE) > 0);
            if (n < 14) assertTrue(!lv.hasSlidingObstacles());
            assertEquals(n % 3 == 0, lv.boss);
            if (lv.boss) bosses++;
        }
        assertTrue(bosses >= 10);
        int slide = 0;
        for (int n = 14; n <= Levels.count(); n++) if (Levels.get(n).hasSlidingObstacles()) slide++;
        assertTrue(slide >= 15);
        // first and last thirds: more zombies, more obstacles, more health to shoot through
        int third = Levels.count() / 3;
        long za = 0, zb = 0, oa = 0, ob = 0;
        double ha = 0, hb = 0;
        for (int i = 1; i <= third; i++) {
            Level a = Levels.get(i), b = Levels.get(Levels.count() - third + i);
            za += a.zombies();
            zb += b.zombies();
            oa += a.obstacles();
            ob += b.obstacles();
            ha += a.totalHp();
            hb += b.totalHp();
        }
        assertTrue(zb > 2.5 * za);
        assertTrue(ob > 3 * oa);
        assertTrue(hb > 5 * ha);
        assertTrue(Levels.length(Levels.count()) > Levels.length(1) * 1.8);
    }

    @Test
    public void sameMovesSameResult() {
        for (int n : new int[]{7, 20, 36}) {
            Game a = play(Levels.get(n), Plans.get(n), 25, 3), b = play(Levels.get(n), Plans.get(n), 25, 3);
            assertEquals(a.state, b.state);
            assertEquals(a.steps(), b.steps());
            assertEquals(a.n, b.n);
            assertEquals(a.lost, b.lost);
            assertEquals(a.hpLeft(), b.hpLeft(), 0);
        }
    }

    // ------------------------------------------------------------ the gates

    /** A short road with one gate pair at 400 and nothing else. */
    private static Game pair(int lt, int lv, int rt, int rv, int start) {
        return new Game(Level.builder(1500, start).gates(400, lt, lv, rt, rv).build());
    }

    /** Stands at x until the gate pair is passed. */
    private static Game through(Game g, double x) {
        g.input(x);
        while (g.nextGate == 0 && !g.over()) g.step();
        return g;
    }

    @Test
    public void addAndSubtract() {
        assertEquals(17, through(pair(Gate.ADD, 12, Gate.SUB, 3, 5), 100).n);
        assertEquals(2, through(pair(Gate.ADD, 12, Gate.SUB, 3, 5), 500).n);
    }

    @Test
    public void multiply() {
        assertEquals(15, through(pair(Gate.MUL, 3, Gate.ADD, 1, 5), 150).n);
    }

    @Test
    public void sideIsWhereTheMiddleOfTheSquadIs() {
        assertEquals(0, through(pair(Gate.ADD, 1, Gate.ADD, 2, 1), Game.MID - 1).taken[0]);
        assertEquals(1, through(pair(Gate.ADD, 1, Gate.ADD, 2, 1), Game.MID + 1).taken[0]);
    }

    @Test
    public void fireRateAndGuns() {
        Game g = through(pair(Gate.FIRE_UP, 50, Gate.FIRE_DOWN, 40, 5), 100);
        assertEquals(1.5, g.rate, 1e-9);
        g = through(pair(Gate.FIRE_UP, 50, Gate.FIRE_DOWN, 40, 5), 500);
        assertEquals(0.6, g.rate, 1e-9);
        g = through(pair(Gate.GUN, 1, Gate.SPREAD, 1, 5), 100);
        assertEquals(1, g.gun);
        assertEquals(0, g.spread);
        double f = Game.firepower(5, 0, 0, 1);
        assertEquals(f * Game.GUN_DMG[1], g.firepower(), 1e-9);
        g = through(pair(Gate.GUN, 1, Gate.SPREAD, 1, 5), 500);
        assertEquals(1, g.spread);
        assertTrue(g.firepower() > f);
    }

    @Test
    public void losingEveryoneAtAGateLoses() {
        Game g = through(pair(Gate.SUB, 9, Gate.ADD, 1, 5), 100);
        assertEquals(Game.State.LOST, g.state);
        assertEquals(Game.Lose.OVERRUN, g.lose);
    }

    @Test
    public void theSquadSlidesNoFasterThanTheLimit() {
        Game g = new Game(Level.builder(3000, 5).build());
        double x0 = g.x;
        g.input(590);
        for (int i = 0; i < 6; i++) g.step();
        assertEquals(x0 + 6 * Game.SLIDE * Game.DT, g.x, 1e-9);
        run(g, 1);
        assertEquals(Game.W - g.halfWidth(), g.x, 1e-9); // and never off the road
    }

    @Test
    public void aBigSquadIsWider() {
        assertTrue(Game.halfWidth(400) > 2 * Game.halfWidth(5));
        assertTrue(Game.streams(400) > Game.streams(5));
        assertEquals(1, Game.streams(1));
    }

    // ------------------------------------------------------------ obstacles

    @Test
    public void runningIntoABarrierCostsSoldiers() {
        Level lv = Level.builder(2000, 20).obstacle(500, 50, 250, 26, 0, 1, 0).build();
        Game hit = still(lv, 150);
        // the whole squad runs into it
        assertEquals(Game.State.LOST, hit.state);
        assertEquals(20, hit.lost);
        // half the squad runs into it: half are lost
        Level lv2 = Level.builder(2000, 30).obstacle(500, 50, 150, 26, 0, 1, 0).build();
        Game half = still(lv2, 150);
        assertEquals(Game.State.WON, half.state);
        assertEquals(15, half.lost);
        Game miss = still(lv2, 450);
        assertEquals(0, miss.lost);
    }

    @Test
    public void slidingBladesMove() {
        Level lv = Level.builder(3000, 5).obstacle(2500, 200, 300, 26, 80, 3, 0).build();
        Game g = new Game(lv);
        double a = g.obstacleX0(0);
        run(g, 0.75);
        assertTrue(Math.abs(g.obstacleX0(0) - a) > 60);
        assertEquals(g.obstacleX1(0) - g.obstacleX0(0), 100, 1e-9);
    }

    @Test
    public void barriersStopBullets() {
        // a zombie straight ahead, with and without a barrier in between
        Level open = Level.builder(3000, 10).zombie(1100, 150, Level.WALKER, 1e6).build();
        Level shut = Level.builder(3000, 10).zombie(1100, 150, Level.WALKER, 1e6)
                .obstacle(700, 100, 200, 26, 0, 1, 0).build();
        Game a = new Game(open), b = new Game(shut);
        a.input(150);
        b.input(150);
        run(a, 2);
        run(b, 2);
        assertTrue(a.hp[0] < 1e6);
        assertEquals(1e6, b.hp[0], 0);
    }

    // ------------------------------------------------------------ zombies

    @Test
    public void shootingAZombieFirstCostsNothing() {
        Level lv = Level.builder(2000, 10).zombie(900, 150, Level.WALKER, 20).build();
        Game g = still(lv, 150);
        assertEquals(Game.State.WON, g.state);
        assertEquals(0, g.lost);
        assertEquals(10, g.n);
    }

    @Test
    public void aZombieThatGetsThroughTakesSoldiers() {
        // far off to the side, out of the line of fire: it reaches the squad with all 5 hits left
        Level lv = Level.builder(1600, 10).zombie(600, 15, Level.WALKER, 5).build();
        Game g = still(lv, 560);
        assertEquals(Game.State.WON, g.state);
        assertEquals(5, g.lost);
        assertEquals(5, g.n);
    }

    @Test
    public void aBetterGunMeansFewerLost() {
        Game g = new Game(Level.builder(1600, 10).zombie(600, 15, Level.WALKER, 9).build());
        g.gun = 3; // 3.2 a shot: 9 hits is 3 shots
        g.input(560);
        run(g, 30);
        assertEquals(3, g.lost);
    }

    @Test
    public void theBossReachingTheSquadLoses() {
        Level lv = Level.builder(1500, 50).zombie(1500, Game.MID, Level.BOSS, 1e7).build();
        Game g = still(lv, 150);
        assertEquals(Game.State.LOST, g.state);
        assertEquals(Game.Lose.BOSS, g.lose);
        assertTrue(g.boss() >= 0);
        Level weak = Level.builder(1500, 50).zombie(1500, Game.MID, Level.BOSS, 50).build();
        Game w = still(weak, 250);
        assertEquals(Game.State.WON, w.state);
        assertEquals(-1, w.boss());
    }

    @Test
    public void zombiesHeadForTheSquad() {
        Game g = new Game(Level.builder(3000, 5).zombie(1100, 500, Level.WALKER, 1e6).build());
        g.input(100);
        run(g, 1);
        double x0 = g.zx[0];
        run(g, 1);
        assertTrue(g.zx[0] < x0 - 30);
    }

    @Test
    public void theRoadEnds() {
        Game g = new Game(Level.builder(1500, 5).build());
        run(g, 20);
        assertEquals(Game.State.WON, g.state);
        assertTrue(g.progress() >= 1500 - Game.WAKE);
    }

    @Test
    public void aCopyPlaysTheSame() {
        Level lv = Levels.get(12);
        Game a = new Game(lv);
        a.input(400);
        run(a, 8);
        Game b = new Game(a);
        a.input(100);
        b.input(100);
        run(a, 10);
        run(b, 10);
        assertEquals(a.state, b.state);
        assertEquals(a.n, b.n);
        assertEquals(a.hpLeft(), b.hpLeft(), 0);
        assertEquals(a.bn, b.bn);
    }
}
