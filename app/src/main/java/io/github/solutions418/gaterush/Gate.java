package io.github.solutions418.gaterush;

/**
 * A gate across part of the lane. Runners going up through it are changed:
 * <ul>
 * <li>MUL (×N): every runner through it comes out as N runners.</li>
 * <li>ADD (+N): the first runner to touch it lets out N more runners, then the gate is used up.</li>
 * <li>SUB (−N): swallows the next N runners through it, then it is gone.</li>
 * <li>DIV (÷N): only one in every N runners gets through.</li>
 * </ul>
 * Some gates slide side to side: offset = amp × sin(2π t / period + phase).
 */
public final class Gate {

    public static final int MUL = 0, ADD = 1, SUB = 2, DIV = 3;

    public final int type, value;
    /** The line runners cross, and the gate's span across the lane at rest. */
    public final double y, x0, x1;
    public final double amp, period, phase;

    /** SUB: runners still to swallow. DIV: runners seen so far. */
    int counter;
    /** ADD: already let its runners out. */
    boolean used;
    /** Current sideways offset. */
    double off;

    Gate(int type, int value, double y, double x0, double x1, double amp, double period, double phase) {
        this.type = type;
        this.value = value;
        this.y = y;
        this.x0 = x0;
        this.x1 = x1;
        this.amp = amp;
        this.period = period;
        this.phase = phase;
        this.counter = type == SUB ? value : 0;
    }

    static Gate fixed(int type, int value, double y, double x0, double x1) {
        return new Gate(type, value, y, x0, x1, 0, 1, 0);
    }

    Gate copy() {
        Gate g = new Gate(type, value, y, x0, x1, amp, period, phase);
        g.counter = counter;
        g.used = used;
        g.off = off;
        return g;
    }

    public boolean good() {
        return type == MUL || type == ADD;
    }

    public boolean moving() {
        return amp > 0;
    }

    /** Still does something. */
    public boolean active() {
        if (type == SUB) return counter > 0;
        if (type == ADD) return !used;
        return true;
    }

    /** The offset at time t (seconds). */
    double offsetAt(double t) {
        return amp == 0 ? 0 : amp * StrictMath.sin(2 * Math.PI * t / period + phase);
    }

    public double left() {
        return x0 + off;
    }

    public double right() {
        return x1 + off;
    }

    /** What to print on the gate. */
    public String label() {
        switch (type) {
            case MUL: return "×" + value;
            case ADD: return "+" + value;
            case SUB: return "−" + counter;
            default: return "÷" + value;
        }
    }
}
