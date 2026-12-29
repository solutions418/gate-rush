package io.github.solutions418.gaterush;

/** One level: the gates, the horde, the zombie base (if any) and the cannon's runners. */
public final class Level {

    public final int number;
    final Gate[] gates;
    /** Runners in the cannon. */
    public final int ammo;
    /** Plain zombies (1 hit) and brutes (3 hits). */
    public final int zombies, brutes;
    /** Zombie base hit points (0 = no base) and steps between the zombies it sends out. */
    public final int baseHp, spawnSteps;

    Level(int number, Gate[] gates, int ammo, int zombies, int brutes, int baseHp, int spawnSteps) {
        this.number = number;
        this.gates = gates;
        this.ammo = ammo;
        this.zombies = zombies;
        this.brutes = brutes;
        this.baseHp = baseHp;
        this.spawnSteps = spawnSteps;
    }

    /** Hits it takes to clear the horde (not counting zombies the base sends out). */
    public int hordeHp() {
        return zombies + 3 * brutes;
    }

    public boolean hasMovingGates() {
        for (Gate g : gates) if (g.moving()) return true;
        return false;
    }

    public int gateCount() {
        return gates.length;
    }

    public Gate gate(int i) {
        return gates[i];
    }
}
