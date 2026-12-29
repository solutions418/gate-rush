package io.github.solutions418.gaterush;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The rules, and proof that every level can be beaten (and isn't beaten by not trying). */
public class GameTest {

    /** Plays a plan the way tools/Lab.java does: one entry per shot, x or -1 to hold fire. */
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
                late = (int) ((s >>> 11) * 0x1.0p-53 * 7);
            }
            for (int k = 0; k < Game.FIRE_STEPS; k++) {
                g.input(x < 0 ? g.aim() : aim, x >= 0 && k >= late);
                g.step();
            }
        }
        g.release();
        for (int k = 0; k < 120 * 150 && !g.over(); k++) g.step();
        return g;
    }

    static int[] hold(int ammo, int x) {
        int[] p = new int[ammo];
        java.util.Arrays.fill(p, x);
        return p;
    }

    @Test
    public void thereAreEnoughLevels() {
        assertTrue(Levels.count() >= 30);
        assertEquals(Levels.SEEDS.length, Levels.HORDE.length);
        assertEquals(Levels.count(), Plans.PLANS.length);
    }

    @Test
    public void everyLevelCanBeBeaten() {
        for (int n = 1; n <= Levels.count(); n++) {
            Game g = play(Levels.get(n), Plans.get(n), 0, 0);
            assertEquals("level " + n, Game.State.WON, g.state);
        }
    }

    /** Aim up to 20 units off and fire up to 50 ms late on every shot: still wins (11 of 12). */
    @Test
    public void everyLevelForgivesALittleMissAim() {
        for (int n = 1; n <= Levels.count(); n++) {
            int wins = 0;
            for (int t = 1; t <= 12; t++) if (play(Levels.get(n), Plans.get(n), 20, t).state == Game.State.WON) wins++;
            assertTrue("level " + n + ": " + wins + "/12", wins >= 11);
        }
    }

    /** Holding the cannon in the middle loses from level 3; holding it still anywhere loses from level 12. */
    @Test
    public void standingStillLoses() {
        for (int n = 3; n <= Levels.count(); n++) {
            Level lv = Levels.get(n);
            assertNotEquals("level " + n + " centre", Game.State.WON, play(lv, hold(lv.ammo, 300), 0, 0).state);
            if (n < 12) continue;
            for (int x = 20; x <= 580; x += 20) {
                assertNotEquals("level " + n + " at " + x, Game.State.WON, play(lv, hold(lv.ammo, x), 0, 0).state);
            }
        }
    }

    @Test
    public void levelsGetHarder() {
        int moving = 0, bases = 0, brutes = 0;
        for (int n = 1; n <= Levels.count(); n++) {
            Level lv = Levels.get(n);
            if (n < 5) assertTrue(!lv.hasMovingGates());
            else assertTrue("level " + n, lv.hasMovingGates());
            if (lv.hasMovingGates()) moving++;
            if (lv.baseHp > 0) bases++;
            if (lv.brutes > 0) brutes++;
        }
        assertTrue(moving >= 25);
        assertTrue(bases >= 8);
        assertTrue(brutes >= 20);
        // the horde grows: compare the first and last thirds
        int a = 0, b = 0;
        for (int i = 0; i < 12; i++) {
            a += Levels.HORDE[i];
            b += Levels.HORDE[Levels.count() - 12 + i];
        }
        assertTrue(b > 3 * a);
        assertTrue(Levels.get(1).hordeHp() < Levels.get(Levels.count()).hordeHp());
    }

    @Test
    public void sameShotsSameResult() {
        for (int n : new int[]{7, 20, 36}) {
            Game a = play(Levels.get(n), Plans.get(n), 15, 3), b = play(Levels.get(n), Plans.get(n), 15, 3);
            assertEquals(a.state, b.state);
            assertEquals(a.steps(), b.steps());
            assertEquals(a.rn, b.rn);
            assertEquals(a.zn, b.zn);
            assertEquals(a.ammo, b.ammo);
        }
    }

    // ------------------------------------------------------------ the gates

    /** A level with one gate across the whole lane and a horde out of reach. */
    private static Game oneGate(Gate g) {
        Level lv = new Level(1, new Gate[]{g}, 40, 30, 0, 0, 0);
        return new Game(lv);
    }

    /** Fires k shots and lets them run until they are past the gate. */
    private static void fire(Game g, int k) {
        for (int i = 0; i < k; i++) {
            g.input(300, true);
            for (int s = 0; s < Game.FIRE_STEPS; s++) g.step();
        }
        g.input(300, false);
        // up to just past the gate, before the horde
        while (true) {
            boolean below = false;
            for (int i = 0; i < g.rn; i++) if (g.runnerY(i) < 320) below = true;
            if (!below) break;
            g.step();
        }
    }

    @Test
    public void multiplyGate() {
        Game g = oneGate(Gate.fixed(Gate.MUL, 3, 300, 0, 600));
        fire(g, 4);
        assertEquals(12, g.rn);
        assertEquals(36, g.ammo);
    }

    @Test
    public void addGateWorksOnce() {
        Game g = oneGate(Gate.fixed(Gate.ADD, 15, 300, 0, 600));
        fire(g, 3);
        assertEquals(3 + 15, g.rn);
        assertTrue(!g.gate(0).active());
    }

    @Test
    public void subtractGateBreaks() {
        Game g = oneGate(Gate.fixed(Gate.SUB, 5, 300, 0, 600));
        fire(g, 8);
        assertEquals(3, g.rn);
        assertTrue(!g.gate(0).active());
        assertEquals("−0", g.gate(0).label());
    }

    @Test
    public void divideGate() {
        Game g = oneGate(Gate.fixed(Gate.DIV, 2, 300, 0, 600));
        fire(g, 6);
        assertEquals(3, g.rn);
    }

    @Test
    public void missingTheGateChangesNothing() {
        Game g = oneGate(Gate.fixed(Gate.MUL, 3, 300, 400, 600));
        fire(g, 5);
        assertEquals(5, g.rn);
    }

    @Test
    public void slidingGateMoves() {
        Gate gate = new Gate(Gate.MUL, 2, 500, 250, 350, 150, 3, 0);
        Game g = oneGate(gate);
        double a = g.gate(0).left();
        for (int i = 0; i < 90; i++) g.step();
        assertTrue(Math.abs(g.gate(0).left() - a) > 50);
    }

    @Test
    public void runnersAndZombiesCancel() {
        Level lv = new Level(1, new Gate[0], 30, 10, 0, 0, 0);
        Game g = play(lv, hold(30, 300), 0, 0);
        assertEquals(Game.State.WON, g.state);
        assertEquals(0, g.zn);
        // 30 runners against 10 zombies: 20 are left over and run off the top
        Level lv2 = new Level(1, new Gate[0], 10, 15, 0, 0, 0);
        Game g2 = play(lv2, hold(10, 300), 0, 0);
        assertEquals(Game.State.LOST, g2.state);
        assertEquals(Game.Lose.EMPTY, g2.lose);
        assertEquals(5, g2.zombieHpLeft());
    }

    @Test
    public void brutesTakeThreeHits() {
        Level lv = new Level(1, new Gate[0], 8, 0, 3, 0, 0);
        Game g = play(lv, hold(8, 300), 0, 0);
        assertEquals(Game.State.LOST, g.state);
        assertEquals(1, g.zombieHpLeft());
        Game g2 = play(new Level(1, new Gate[0], 9, 0, 3, 0, 0), hold(9, 300), 0, 0);
        assertEquals(Game.State.WON, g2.state);
    }

    @Test
    public void baseMustFallToo() {
        Level lv = new Level(1, new Gate[]{Gate.fixed(Gate.MUL, 4, 300, 0, 600)}, 30, 10, 0, 25, 240);
        Game g = play(lv, hold(30, 300), 0, 0);
        assertEquals(Game.State.WON, g.state);
        assertEquals(0, g.baseHp);
        // without enough runners the base keeps sending zombies
        Level weak = new Level(1, new Gate[0], 20, 10, 0, 25, 240);
        assertEquals(Game.State.LOST, play(weak, hold(20, 300), 0, 0).state);
    }

    @Test
    public void waitingTooLongLetsTheHordeThrough() {
        Level lv = Levels.get(3);
        Game g = play(lv, new int[]{300}, 0, 0);
        assertEquals(Game.State.LOST, g.state);
        assertEquals(Game.Lose.OVERRUN, g.lose);
        assertTrue(g.ammo > 0);
    }

    @Test
    public void nothingMovesBeforeTheFirstShot() {
        Game g = new Game(Levels.get(10));
        double y = g.zombieY(0);
        for (int i = 0; i < 600; i++) g.step();
        assertEquals(Game.State.READY, g.state);
        assertEquals(y, g.zombieY(0), 0);
        assertEquals(Levels.get(10).ammo, g.ammo);
    }

    @Test
    public void fireRateIsFixed() {
        Game g = new Game(Levels.get(2));
        // tapping fast doesn't fire faster than holding
        for (int i = 0; i < 120; i++) {
            g.input(300, i % 2 == 0);
            g.step();
        }
        assertEquals(Levels.get(2).ammo - 6, g.ammo);
    }
}
