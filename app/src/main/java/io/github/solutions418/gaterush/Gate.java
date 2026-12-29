package io.github.solutions418.gaterush;

/** What a gate does to the squad that walks through it. Gates come in left/right pairs. */
final class Gate {

    private Gate() {
    }

    static final int ADD = 0, SUB = 1, MUL = 2, FIRE_UP = 3, FIRE_DOWN = 4, GUN = 5, SPREAD = 6;

    static boolean good(int type) {
        return type == ADD || type == MUL || type == FIRE_UP || type == GUN || type == SPREAD;
    }

    /** Short text on the gate. */
    static String label(int type, int value) {
        switch (type) {
            case ADD: return "+" + value;
            case SUB: return "−" + value;
            case MUL: return "×" + value;
            case FIRE_UP: return "+" + value + "%";
            case FIRE_DOWN: return "−" + value + "%";
            case GUN: return "GUN";
            default: return "SPREAD";
        }
    }

    /** Small second line on the gate, or null. */
    static String caption(int type) {
        switch (type) {
            case FIRE_UP:
            case FIRE_DOWN: return "FIRE RATE";
            case GUN: return "UPGRADE";
            case SPREAD: return "SHOT";
            default: return null;
        }
    }
}
