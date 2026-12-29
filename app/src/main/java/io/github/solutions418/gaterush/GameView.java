package io.github.solutions418.gaterush;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;

/**
 * Draws the lane, the gates, the runners and the horde, and turns touches into aim
 * and fire. The whole lane is always on screen, so you can see every gate and the
 * whole horde before you shoot.
 */
public class GameView extends View implements Game.Listener, Choreographer.FrameCallback {

    public interface Host {
        /** The level to play next. */
        int level();

        /** The highest level reached. */
        int best();

        void saveProgress(int level, int best);

        Sound sound();
    }

    enum Phase { TITLE, READY, PLAY, OVER }

    /** World area always on screen. */
    static final float VIEW_W = 640f, VIEW_Y0 = 18f, VIEW_Y1 = 1300f;
    /** Taps on the result screen are ignored this long. */
    static final float OVER_WAIT = 0.6f;
    /** Time from the last hit to the result screen. */
    static final float END_DELAY = 0.9f;

    // colours
    private static final int BG_TOP = 0xFF16202E, BG_BOTTOM = 0xFF223347;
    private static final int LANE = 0xFF2C3D55, LANE_EDGE = 0xFF3D5372, LANE_MARK = 0x22FFFFFF;
    private static final int GOOD = 0xFF2EA8FF, GOOD_DARK = 0xFF1572C0;
    private static final int BAD = 0xFFFF4D5E, BAD_DARK = 0xFFB52737;
    private static final int RUNNER = 0xFF4FC3FF, RUNNER_DARK = 0xFF1C6FB5, RUNNER_HEAD = 0xFFE6F6FF;
    private static final int ZOMBIE = 0xFF7CC75A, ZOMBIE_DARK = 0xFF3F7D2E, BRUTE = 0xFF4E9A3E, BRUTE_DARK = 0xFF24561C;
    private static final int EYE = 0xFFFF3B30;
    private static final int BASE = 0xFF6A3B5E, BASE_DARK = 0xFF43233B, BASE_LIGHT = 0xFF8E5480;
    private static final int ORANGE = 0xFFFF9500, TEXT = 0xFFFFFFFF, DIM = 0xB3FFFFFF;

    private Host host;
    private Phase phase = Phase.TITLE;
    private Game game;
    private int levelNo = 1, best = 1;
    /** The level picked on the title screen. */
    private int pick = 1;

    private int pointer = -1;
    private float touchX;
    private float clock, phaseAge, endAge, acc;
    private boolean running, attached;
    private long lastFrame;
    private int insetTop, insetBottom;

    // world → screen
    private float scale = 1, ox, oy;

    // per-gate looks
    private float[] gateFlash = new float[0], gateGone = new float[0];

    // particles, world units
    private static final int MAX_PARTS = 300;
    private final float[] px = new float[MAX_PARTS], py = new float[MAX_PARTS];
    private final float[] pvx = new float[MAX_PARTS], pvy = new float[MAX_PARTS];
    private final float[] plife = new float[MAX_PARTS], pmax = new float[MAX_PARTS], psize = new float[MAX_PARTS];
    private final int[] pcol = new int[MAX_PARTS];
    private int nextPart;
    private long fxSeed = 77;
    private float shake, recoil;
    private int hitsThisFrame, gatesThisFrame, badThisFrame;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final RectF leftArrow = new RectF(), rightArrow = new RectF();
    private final Typeface heavy = Typeface.create("sans-serif-black", Typeface.NORMAL);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private Shader bgShader;
    private int bgH = -1;

    public GameView(Context c) {
        this(c, null);
    }

    public GameView(Context c, AttributeSet a) {
        super(c, a);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
        setFocusable(true);
        setContentDescription(c.getString(R.string.game_description));
        load(1);
    }

    public void setHost(Host h) {
        host = h;
        best = Math.max(1, Math.min(Levels.count(), h.best()));
        levelNo = Math.max(1, Math.min(best, h.level()));
        pick = levelNo;
        load(levelNo);
        invalidate();
    }

    public void setInsets(int top, int bottom) {
        insetTop = top;
        insetBottom = bottom;
        requestLayout();
        invalidate();
    }

    private void load(int n) {
        levelNo = n;
        game = new Game(Levels.get(n));
        game.listener = this;
        gateFlash = new float[game.gateCount()];
        gateGone = new float[game.gateCount()];
        for (int i = 0; i < MAX_PARTS; i++) plife[i] = 0;
        acc = 0;
        endAge = 0;
        shake = 0;
        pointer = -1;
    }

    private void setPhase(Phase p) {
        phase = p;
        phaseAge = 0;
        invalidate();
    }

    // ------------------------------------------------------------ frame loop

    public void setRunning(boolean r) {
        if (r == running) return;
        running = r;
        lastFrame = 0;
        if (!r) {
            pointer = -1; // a finger that was down will not tell us it lifted
            game.release();
        }
        if (r && attached) Choreographer.getInstance().postFrameCallback(this);
        if (!r) Choreographer.getInstance().removeFrameCallback(this);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (running) Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        Choreographer.getInstance().removeFrameCallback(this);
        super.onDetachedFromWindow();
    }

    @Override
    public void doFrame(long nanos) {
        if (!running) return;
        float dt = lastFrame == 0 ? 0f : (nanos - lastFrame) / 1e9f;
        lastFrame = nanos;
        advance(dt);
        invalidate();
        Choreographer.getInstance().postFrameCallback(this);
    }

    void advance(float dt) {
        advance(dt, true);
    }

    /** With physics false only the looks move on: for tests that step the game themselves. */
    void advance(float dt, boolean physics) {
        dt = Math.min(dt, 0.05f);
        clock += dt;
        phaseAge += dt;
        hitsThisFrame = gatesThisFrame = badThisFrame = 0;
        if (!physics) {
            // nothing
        } else if (phase != Phase.TITLE) {
            acc += dt;
            while (acc >= Game.DT) {
                acc -= Game.DT;
                game.step();
            }
        } else {
            // the gates keep sliding behind the title, but nothing else moves
            acc += dt;
            while (acc >= Game.DT && game.state == Game.State.READY && !game.holding()) {
                acc -= Game.DT;
                game.step();
            }
        }
        if (phase == Phase.READY && game.state != Game.State.READY) setPhase(Phase.PLAY);
        if (phase == Phase.PLAY && game.over()) {
            endAge += dt;
            if (endAge >= END_DELAY) finishRound();
        }
        for (int i = 0; i < gateFlash.length; i++) {
            gateFlash[i] = Math.max(0, gateFlash[i] - dt * 4);
            if (!game.gate(i).active()) gateGone[i] = Math.min(1, gateGone[i] + dt * 2.5f);
        }
        shake = Math.max(0, shake - dt * 3);
        recoil = Math.max(0, recoil - dt * 8);
        float drag = (float) Math.exp(-dt * 3);
        for (int i = 0; i < MAX_PARTS; i++) {
            if (plife[i] <= 0) continue;
            plife[i] -= dt;
            px[i] += pvx[i] * dt;
            py[i] += pvy[i] * dt;
            pvx[i] *= drag;
            pvy[i] *= drag;
        }
    }

    private void finishRound() {
        boolean won = game.state == Game.State.WON;
        if (won) {
            int next = Math.min(Levels.count(), levelNo + 1);
            best = Math.max(best, next);
            if (host != null) host.saveProgress(next, best);
        }
        setPhase(Phase.OVER);
    }

    // ------------------------------------------------------------ game events

    @Override
    public void shot(double x) {
        recoil = 1;
        if (host != null) host.sound().shot();
    }

    @Override
    public void gate(Gate g, double x, int change) {
        for (int i = 0; i < game.gateCount(); i++) if (game.gate(i) == g) gateFlash[i] = 1;
        boolean good = change > 0;
        if (good) gatesThisFrame++;
        else badThisFrame++;
        if (host != null) {
            if (good && gatesThisFrame == 1) host.sound().gate(g.type == Gate.ADD ? 2 : Math.min(2, g.value - 2));
            if (!good && badThisFrame == 1) host.sound().bad();
        }
        if (good && g.type == Gate.ADD) burst((float) x, (float) g.y, GOOD, 14, 160);
    }

    @Override
    public void hit(double x, double y, boolean brute, boolean fell) {
        hitsThisFrame++;
        if (hitsThisFrame <= 3) burst((float) x, (float) y, fell ? (brute ? BRUTE : ZOMBIE) : RUNNER, fell ? 4 : 2, 120);
        if (host != null && hitsThisFrame == 1) host.sound().splat();
    }

    @Override
    public void baseHit(double x, double y) {
        hitsThisFrame++;
        shake = Math.min(1, shake + 0.08f);
        if (hitsThisFrame <= 3) burst((float) x, (float) y, BASE_LIGHT, 3, 140);
        if (host != null && hitsThisFrame == 1) host.sound().thud();
        if (game.baseHp == 0) {
            burst(300, (float) ((Game.BASE_Y0 + Game.BASE_Y1) / 2), BASE_LIGHT, 40, 320);
            shake = 1;
        }
    }

    @Override
    public void ended(boolean won) {
        if (host != null) {
            if (won) host.sound().win();
            else host.sound().lose();
        }
    }

    private float rnd() {
        fxSeed = fxSeed * 6364136223846793005L + 1442695040888963407L;
        return ((fxSeed >>> 40) & 0xFFFFFF) / (float) 0x1000000;
    }

    private void burst(float x, float y, int col, int n, float speed) {
        for (int k = 0; k < n; k++) {
            int i = nextPart;
            nextPart = (nextPart + 1) % MAX_PARTS;
            double a = rnd() * Math.PI * 2;
            float v = speed * (0.3f + 0.7f * rnd());
            px[i] = x;
            py[i] = y;
            pvx[i] = (float) Math.cos(a) * v;
            pvy[i] = (float) Math.sin(a) * v;
            pmax[i] = plife[i] = 0.35f + 0.35f * rnd();
            psize[i] = 3 + 3 * rnd();
            pcol[i] = col;
        }
    }

    // ------------------------------------------------------------ input

    /** Back: from a round to the title (true), from the title out of the app (false). */
    boolean back() {
        if (phase == Phase.TITLE) return false;
        load(levelNo);
        pick = levelNo;
        setPhase(Phase.TITLE);
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        switch (a) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int idx = e.getActionIndex();
                pointer = e.getPointerId(idx);
                down(e.getX(idx), e.getY(idx));
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                int idx = e.findPointerIndex(pointer);
                if (idx >= 0) move(e.getX(idx));
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                int idx = e.getActionIndex();
                if (e.getPointerId(idx) == pointer) {
                    // hand the aim to a finger still down
                    int other = idx == 0 ? 1 : 0;
                    pointer = e.getPointerId(other);
                    move(e.getX(other));
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                pointer = -1;
                up();
                if (a == MotionEvent.ACTION_UP) performClick();
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    /** A finger goes down at (x, y) in view pixels. */
    void down(float x, float y) {
        touchX = x;
        switch (phase) {
            case TITLE:
                if (leftArrow.contains(x, y)) {
                    if (pick > 1) {
                        pick--;
                        load(pick);
                        click();
                    }
                } else if (rightArrow.contains(x, y)) {
                    if (pick < best) {
                        pick++;
                        load(pick);
                        click();
                    }
                } else {
                    click();
                    setPhase(Phase.READY);
                    // this touch doesn't fire: lift and hold to start
                    pointer = -1;
                }
                break;
            case OVER: {
                if (phaseAge < OVER_WAIT) return;
                click();
                boolean won = game.state == Game.State.WON;
                boolean last = won && levelNo == Levels.count();
                load(won && !last ? levelNo + 1 : levelNo);
                pick = levelNo;
                setPhase(last ? Phase.TITLE : Phase.READY);
                pointer = -1;
                break;
            }
            default:
                aimAt(x, true);
        }
    }

    void move(float x) {
        touchX = x;
        if (phase == Phase.READY || phase == Phase.PLAY) aimAt(x, true);
    }

    void up() {
        if (phase == Phase.READY || phase == Phase.PLAY) game.input(game.aim(), false);
    }

    private void aimAt(float sx, boolean hold) {
        if (game.over()) return;
        game.input((sx - ox) / scale, hold);
    }

    private void click() {
        if (host != null) host.sound().click();
    }

    // ------------------------------------------------------------ drawing

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        bgH = -1;
    }

    private void layoutWorld() {
        float d = getResources().getDisplayMetrics().density;
        float top = insetTop + 52 * d;
        float bottom = getHeight() - insetBottom - 6 * d;
        float avail = Math.max(1, bottom - top);
        scale = Math.min(getWidth() / VIEW_W, avail / (VIEW_Y1 - VIEW_Y0));
        ox = (getWidth() - (float) Game.W * scale) / 2;
        // the lane sits at the bottom, just above the navigation bar
        oy = bottom + VIEW_Y0 * scale;
    }

    private float sx(double x) {
        return ox + (float) x * scale;
    }

    private float sy(double y) {
        return oy - (float) y * scale;
    }

    private float s(double v) {
        return (float) v * scale;
    }

    @Override
    protected void onDraw(Canvas c) {
        layoutWorld();
        float d = getResources().getDisplayMetrics().density;
        int w = getWidth(), h = getHeight();
        if (bgH != h) {
            bgShader = new LinearGradient(0, 0, 0, h, BG_TOP, BG_BOTTOM, Shader.TileMode.CLAMP);
            bgH = h;
        }
        fill.setShader(bgShader);
        c.drawRect(0, 0, w, h, fill);
        fill.setShader(null);

        c.save();
        if (shake > 0) {
            float k = shake * shake * 6 * d;
            c.translate((float) Math.sin(clock * 71) * k, (float) Math.cos(clock * 53) * k);
        }
        drawLane(c);
        drawGates(c);
        drawBase(c);
        drawZombies(c);
        drawRunners(c);
        drawParticles(c);
        drawCannon(c);
        c.restore();
        drawHud(c, d);

        if (phase == Phase.TITLE) drawTitle(c, d);
        else if (phase == Phase.READY) drawReady(c, d);
        else if (phase == Phase.OVER) drawOver(c, d);
    }

    private void drawLane(Canvas c) {
        fill.setColor(LANE_EDGE);
        c.drawRect(sx(-12), sy(Game.TOP), sx(Game.W + 12), sy(VIEW_Y0), fill);
        fill.setColor(LANE);
        c.drawRect(sx(0), sy(Game.TOP), sx(Game.W), sy(VIEW_Y0), fill);
        // faint lane marks
        fill.setColor(LANE_MARK);
        for (double y = 140; y < Game.TOP; y += 90) {
            c.drawRect(sx(198), sy(y + 36), sx(202), sy(y), fill);
            c.drawRect(sx(398), sy(y + 36), sx(402), sy(y), fill);
        }
        // the line the horde must not cross
        stroke.setShader(null);
        stroke.setColor(0x55FF4D5E);
        stroke.setStrokeWidth(s(3));
        c.drawLine(sx(6), sy(Game.LOSE_Y), sx(Game.W - 6), sy(Game.LOSE_Y), stroke);
    }

    private void drawGates(Canvas c) {
        text.setTypeface(heavy);
        for (int i = 0; i < game.gateCount(); i++) {
            Gate g = game.gate(i);
            float gone = gateGone[i];
            if (gone >= 1) continue;
            float alpha = 1 - gone;
            boolean good = g.good();
            int col = good ? GOOD : BAD, dark = good ? GOOD_DARK : BAD_DARK;
            float l = sx(g.left()), r = sx(g.right()), t = sy(g.y + 15), b = sy(g.y - 15);
            float flash = gateFlash[i];
            fill.setColor(withAlpha(col, (0.42f + 0.3f * flash) * alpha));
            rect.set(l + s(3), t, r - s(3), b);
            c.drawRoundRect(rect, s(6), s(6), fill);
            stroke.setColor(withAlpha(col, alpha));
            stroke.setStrokeWidth(s(3));
            c.drawRoundRect(rect, s(6), s(6), stroke);
            // posts
            fill.setColor(withAlpha(dark, alpha));
            c.drawRect(l, t - s(6), l + s(7), b + s(2), fill);
            c.drawRect(r - s(7), t - s(6), r, b + s(2), fill);
            if (g.moving()) {
                // little arrows: this one slides
                stroke.setColor(withAlpha(0xFFFFFFFF, 0.5f * alpha));
                stroke.setStrokeWidth(s(2.5));
                float my = sy(g.y);
                c.drawLine(l + s(14), my, l + s(22), my - s(6), stroke);
                c.drawLine(l + s(14), my, l + s(22), my + s(6), stroke);
                c.drawLine(r - s(14), my, r - s(22), my - s(6), stroke);
                c.drawLine(r - s(14), my, r - s(22), my + s(6), stroke);
            }
            text.setColor(withAlpha(TEXT, alpha));
            text.setTextSize(s(30) * (1 + 0.15f * flash));
            float cy = sy(g.y) - (text.descent() + text.ascent()) / 2;
            c.drawText(g.label(), (l + r) / 2, cy, text);
        }
    }

    private void drawBase(Canvas c) {
        if (game.level.baseHp <= 0) return;
        if (game.baseHp <= 0) {
            // rubble
            fill.setColor(BASE_DARK);
            for (int k = 0; k < 6; k++) {
                float x = sx(Game.BASE_X0 + 10 + k * 22), y = sy(Game.BASE_Y0 + 8 + (k % 2) * 8);
                c.drawCircle(x, y, s(10 + (k % 3) * 3), fill);
            }
            return;
        }
        float l = sx(Game.BASE_X0), r = sx(Game.BASE_X1), t = sy(Game.BASE_Y1), b = sy(Game.BASE_Y0);
        fill.setColor(BASE_DARK);
        c.drawRect(l - s(4), t - s(4), r + s(4), b + s(4), fill);
        fill.setColor(BASE);
        c.drawRect(l, t, r, b, fill);
        // battlements
        fill.setColor(BASE_LIGHT);
        float bw = (r - l) / 7;
        for (int k = 0; k < 7; k += 2) c.drawRect(l + k * bw, t - s(12), l + (k + 1) * bw, t, fill);
        // gate
        fill.setColor(0xFF1A0F17);
        rect.set((l + r) / 2 - s(18), b - s(34), (l + r) / 2 + s(18), b);
        c.drawRoundRect(rect, s(14), s(14), fill);
        // health
        float frac = game.baseHp / (float) game.level.baseHp;
        fill.setColor(0x88000000);
        rect.set(l, t - s(30), r, t - s(20));
        c.drawRoundRect(rect, s(4), s(4), fill);
        fill.setColor(BAD);
        rect.set(l, t - s(30), l + (r - l) * frac, t - s(20));
        c.drawRoundRect(rect, s(4), s(4), fill);
        text.setTypeface(heavy);
        text.setColor(TEXT);
        text.setTextSize(s(22));
        c.drawText(String.valueOf(game.baseHp), (l + r) / 2, (t + b) / 2 + s(4), text);
    }

    private void drawZombies(Canvas c) {
        for (int i = 0; i < game.zn; i++) {
            float x = sx(game.zombieX(i)), y = sy(game.zombieY(i));
            boolean big = game.zombieBig(i);
            float r = s(big ? Game.BRUTE_R : Game.ZOMBIE_R);
            float bob = (float) Math.sin(clock * 6 + i * 1.7) * s(1.2);
            fill.setColor(big ? BRUTE_DARK : ZOMBIE_DARK);
            c.drawCircle(x, y + bob, r, fill);
            fill.setColor(big ? BRUTE : ZOMBIE);
            c.drawCircle(x, y + bob - r * 0.12f, r * 0.82f, fill);
            fill.setColor(EYE);
            c.drawCircle(x - r * 0.33f, y + bob, r * 0.17f, fill);
            c.drawCircle(x + r * 0.33f, y + bob, r * 0.17f, fill);
            if (big && game.zombieHp(i) < 3) {
                fill.setColor(0xCCFFFFFF);
                for (int k = 0; k < game.zombieHp(i); k++) c.drawCircle(x - s(5) + k * s(10), y - r - s(4), s(2.5), fill);
            }
        }
    }

    private void drawRunners(Canvas c) {
        float r = s(Game.RUNNER_R);
        fill.setColor(RUNNER_DARK);
        for (int i = 0; i < game.rn; i++) c.drawCircle(sx(game.runnerX(i)), sy(game.runnerY(i)), r, fill);
        fill.setColor(RUNNER);
        for (int i = 0; i < game.rn; i++) c.drawCircle(sx(game.runnerX(i)), sy(game.runnerY(i)) + r * 0.1f, r * 0.78f, fill);
        fill.setColor(RUNNER_HEAD);
        for (int i = 0; i < game.rn; i++) c.drawCircle(sx(game.runnerX(i)), sy(game.runnerY(i)) - r * 0.25f, r * 0.33f, fill);
    }

    private void drawParticles(Canvas c) {
        for (int i = 0; i < MAX_PARTS; i++) {
            if (plife[i] <= 0) continue;
            float k = plife[i] / pmax[i];
            fill.setColor(withAlpha(pcol[i], k));
            c.drawCircle(sx(px[i]), sy(py[i]), s(psize[i]) * (0.5f + 0.5f * k), fill);
        }
    }

    private void drawCannon(Canvas c) {
        double ax = game.aim();
        float x = sx(ax), y = sy(Game.CANNON_Y);
        // aim line up to the last gate
        if (phase == Phase.READY || phase == Phase.PLAY) {
            stroke.setColor(game.holding() ? 0x55FFFFFF : 0x30FFFFFF);
            stroke.setStrokeWidth(s(2.5));
            for (double yy = Game.SPAWN_Y + 20; yy < game.homeY; yy += 28) {
                c.drawLine(x, sy(yy), x, sy(yy + 12), stroke);
            }
        }
        float back = recoil * s(6);
        // barrel
        fill.setColor(0xFF8FA3BF);
        rect.set(x - s(9), y - s(40) + back, x + s(9), y + back);
        c.drawRoundRect(rect, s(4), s(4), fill);
        fill.setColor(ORANGE);
        rect.set(x - s(11), y - s(44) + back, x + s(11), y - s(36) + back);
        c.drawRoundRect(rect, s(3), s(3), fill);
        // body
        fill.setColor(0xFF1C6FB5);
        c.drawCircle(x, y + s(6), s(24), fill);
        fill.setColor(RUNNER);
        c.drawCircle(x, y + s(4), s(19), fill);
        // runners left
        text.setTypeface(heavy);
        text.setColor(TEXT);
        text.setTextSize(s(20));
        c.drawText(String.valueOf(game.ammo), x, y + s(11), text);
    }

    private void drawHud(Canvas c, float d) {
        float cx = getWidth() / 2f;
        float y = insetTop + 30 * d;
        text.setTypeface(heavy);
        text.setColor(TEXT);
        text.setTextSize(20 * d);
        c.drawText(getContext().getString(R.string.level_n, levelNo), cx, y, text);
        text.setTypeface(medium);
        text.setTextSize(13 * d);
        text.setColor(DIM);
        int left = game.zombieHpLeft();
        String s = game.level.baseHp > 0
                ? getContext().getString(R.string.horde_base, left, Math.max(0, game.baseHp))
                : getContext().getString(R.string.horde, left);
        c.drawText(s, cx, y + 18 * d, text);
    }

    private void dim(Canvas c, float a) {
        fill.setColor(withAlpha(0xFF0B111A, a));
        c.drawRect(0, 0, getWidth(), getHeight(), fill);
    }

    private void drawTitle(Canvas c, float d) {
        dim(c, 0.8f);
        float cx = getWidth() / 2f, cy = getHeight() * 0.36f;
        text.setTypeface(heavy);
        text.setTextSize(52 * d);
        text.setColor(ORANGE);
        c.drawText(getContext().getString(R.string.title_1), cx, cy, text);
        text.setColor(TEXT);
        c.drawText(getContext().getString(R.string.title_2), cx, cy + 54 * d, text);
        text.setTypeface(medium);
        text.setTextSize(15 * d);
        text.setColor(DIM);
        c.drawText(getContext().getString(R.string.tagline_1), cx, cy + 92 * d, text);
        c.drawText(getContext().getString(R.string.tagline_2), cx, cy + 114 * d, text);

        // level picker
        float py = cy + 180 * d;
        text.setTypeface(heavy);
        text.setTextSize(26 * d);
        text.setColor(TEXT);
        c.drawText(getContext().getString(R.string.level_n, pick), cx, py, text);
        float aw = 30 * d;
        leftArrow.set(cx - 150 * d - aw, py - 40 * d, cx - 90 * d + aw, py + 22 * d);
        rightArrow.set(cx + 90 * d - aw, py - 40 * d, cx + 150 * d + aw, py + 22 * d);
        drawArrow(c, cx - 120 * d, py - 9 * d, -1, pick > 1, d);
        drawArrow(c, cx + 120 * d, py - 9 * d, 1, pick < best, d);
        text.setTypeface(medium);
        text.setTextSize(13 * d);
        text.setColor(DIM);
        c.drawText(getContext().getString(R.string.reached, best, Levels.count()), cx, py + 26 * d, text);

        float pulse = 0.6f + 0.4f * (float) Math.sin(clock * 3);
        text.setTypeface(heavy);
        text.setTextSize(18 * d);
        text.setColor(withAlpha(TEXT, pulse));
        c.drawText(getContext().getString(R.string.tap_to_play), cx, py + 80 * d, text);
    }

    private void drawArrow(Canvas c, float x, float y, int dir, boolean on, float d) {
        fill.setColor(on ? ORANGE : 0x33FFFFFF);
        path.reset();
        path.moveTo(x + dir * 12 * d, y);
        path.lineTo(x - dir * 8 * d, y - 14 * d);
        path.lineTo(x - dir * 8 * d, y + 14 * d);
        path.close();
        c.drawPath(path, fill);
    }

    private void drawReady(Canvas c, float d) {
        float cx = getWidth() / 2f, y = sy(Game.CANNON_Y + 150);
        text.setTypeface(heavy);
        text.setTextSize(18 * d);
        float pulse = 0.65f + 0.35f * (float) Math.sin(clock * 4);
        text.setColor(withAlpha(TEXT, pulse));
        c.drawText(getContext().getString(R.string.hold_to_fire), cx, y, text);
        text.setTypeface(medium);
        text.setTextSize(13 * d);
        text.setColor(DIM);
        c.drawText(getContext().getString(R.string.tip, game.level.ammo), cx, y + 22 * d, text);
    }

    private void drawOver(Canvas c, float d) {
        boolean won = game.state == Game.State.WON;
        dim(c, Math.min(0.55f, phaseAge * 2));
        float cx = getWidth() / 2f, cy = getHeight() * 0.42f;
        text.setTypeface(heavy);
        text.setTextSize(40 * d);
        String head, sub, tap;
        boolean last = won && levelNo == Levels.count();
        if (won) {
            text.setColor(ORANGE);
            head = getContext().getString(last ? R.string.all_clear : R.string.cleared);
            sub = getContext().getString(last ? R.string.all_clear_sub : R.string.cleared_sub, levelNo);
            tap = getContext().getString(last ? R.string.tap_title : R.string.tap_next, levelNo + 1);
        } else {
            text.setColor(BAD);
            head = getContext().getString(game.lose == Game.Lose.OVERRUN ? R.string.overrun : R.string.out);
            sub = getContext().getString(game.lose == Game.Lose.OVERRUN ? R.string.overrun_sub : R.string.out_sub,
                    game.zombieHpLeft() + Math.max(0, game.baseHp));
            tap = getContext().getString(R.string.tap_retry);
        }
        c.drawText(head, cx, cy, text);
        text.setTypeface(medium);
        text.setTextSize(15 * d);
        text.setColor(DIM);
        c.drawText(sub, cx, cy + 34 * d, text);
        if (phaseAge >= OVER_WAIT) {
            text.setTypeface(heavy);
            text.setTextSize(18 * d);
            float pulse = 0.6f + 0.4f * (float) Math.sin(clock * 3);
            text.setColor(withAlpha(TEXT, pulse));
            c.drawText(tap, cx, cy + 90 * d, text);
        }
    }

    private static int withAlpha(int col, float a) {
        int al = Math.round(((col >>> 24) & 0xFF) * Math.max(0, Math.min(1, a)));
        return (al << 24) | (col & 0xFFFFFF);
    }

    // ------------------------------------------------------------ tests

    Phase phase() {
        return phase;
    }

    Game gameForTest() {
        return game;
    }

    int levelForTest() {
        return levelNo;
    }

    int bestForTest() {
        return best;
    }

    int pickForTest() {
        return pick;
    }

    /** Screen x for a world x, to aim from tests. */
    float screenXForTest(double x) {
        layoutWorld();
        return sx(x);
    }

    RectF rightArrowForTest() {
        return rightArrow;
    }
}
