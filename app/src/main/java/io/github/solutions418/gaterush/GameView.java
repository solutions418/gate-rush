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

import java.util.Arrays;

/**
 * Draws the road in simple perspective (the squad near the bottom, the road
 * running away up the screen) and turns a drag into the squad's target spot.
 * Dragging is relative: move a finger anywhere and the squad moves the same way.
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

    /** Road distance shown: from a little behind the squad to where zombies wake. */
    static final float NEAR = -190f, FAR = 1150f;
    /** Perspective depth: bigger is flatter. */
    static final float DEPTH = 950f;
    /** Taps on the result screen are ignored this long. */
    static final float OVER_WAIT = 0.6f;
    /** Time from the last moment of a round to the result screen. */
    static final float END_DELAY = 0.9f;

    // colours
    private static final int GROUND = 0xFF1B2A1E, GROUND_FAR = 0xFF121C16;
    private static final int ROAD = 0xFF3A4150, ROAD_FAR = 0xFF2A303C, ROAD_EDGE = 0xFFE9EDF2, ROAD_MARK = 0x99FFFFFF;
    private static final int CURB_RED = 0xFFD8434F;
    private static final int GOOD = 0xFF2EA8FF, GOOD_DARK = 0xFF1572C0;
    private static final int BAD = 0xFFFF4D5E, BAD_DARK = 0xFFB52737;
    private static final int SOLDIER = 0xFF2F7DE0, SOLDIER_DARK = 0xFF1A4F96, HELMET = 0xFF4E6B3A, SKIN = 0xFFF1C9A5;
    private static final int ZOMBIE = 0xFF7CC75A, ZOMBIE_DARK = 0xFF3F7D2E, ZOMBIE_SHIRT = 0xFF6B5B8E;
    private static final int RUNNER = 0xFFA8D86A, BRUTE = 0xFF4E9A3E, BRUTE_DARK = 0xFF24561C, BOSS = 0xFF6C3B8F, BOSS_DARK = 0xFF3E1E57;
    private static final int EYE = 0xFFFF3B30;
    private static final int BARRIER = 0xFF8A919C, BARRIER_DARK = 0xFF5B616B, HAZARD = 0xFFFFC107;
    private static final int SAW = 0xFFC9CED6, SAW_DARK = 0xFF7D838C;
    private static final int[] BULLET = {0xFFFFE066, 0xFFFFA726, 0xFFFF5C8A, 0xFF7DF9FF};
    private static final int ORANGE = 0xFFFF9500, TEXT = 0xFFFFFFFF, DIM = 0xB3FFFFFF;

    private Host host;
    private Phase phase = Phase.TITLE;
    private Game game;
    private int levelNo = 1, best = 1;
    /** The level picked on the title screen. */
    private int pick = 1;

    private int pointer = -1;
    private float lastX;
    private double target;
    private float clock, phaseAge, endAge, acc;
    private boolean running, attached;
    private long lastFrame;
    private int insetTop, insetBottom;

    // world → screen
    private float s0 = 1, cx, bottom, horizon, top;

    // looks
    private float[] gateFlash = new float[0], gateFade = new float[0];
    private float[] crashFlash = new float[0];
    private float hurt, squadPulse, shake;
    private int shownN = -1;
    private float soundGap;

    // particles, world units
    private static final int MAX_PARTS = 260;
    private final float[] px = new float[MAX_PARTS], py = new float[MAX_PARTS], ph = new float[MAX_PARTS];
    private final float[] pvx = new float[MAX_PARTS], pvy = new float[MAX_PARTS], pvh = new float[MAX_PARTS];
    private final float[] plife = new float[MAX_PARTS], pmax = new float[MAX_PARTS], psize = new float[MAX_PARTS];
    private final int[] pcol = new int[MAX_PARTS];
    private int nextPart;
    private long fxSeed = 77;
    private int killsThisFrame, bitesThisFrame;

    // draw order, far to near
    private long[] order = new long[64];

    // formation, offsets from the squad's centre (x across, y along the road)
    private static final int MAX_SHOWN = 48;
    private final float[] fx = new float[MAX_SHOWN], fy = new float[MAX_SHOWN];
    private int formN = -1, formShown;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final RectF leftArrow = new RectF(), rightArrow = new RectF();
    private final Typeface heavy = Typeface.create("sans-serif-black", Typeface.NORMAL);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private Shader groundShader, roadShader;
    private int shaderH = -1;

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
        target = game.x;
        gateFlash = new float[game.level.gates()];
        gateFade = new float[game.level.gates()];
        crashFlash = new float[game.level.obstacles()];
        for (int i = 0; i < MAX_PARTS; i++) plife[i] = 0;
        acc = 0;
        endAge = 0;
        hurt = shake = squadPulse = 0;
        shownN = game.n;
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
        if (!r) pointer = -1; // a finger that was down will not tell us it lifted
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
        killsThisFrame = bitesThisFrame = 0;
        if (physics && phase == Phase.PLAY) {
            acc += dt;
            while (acc >= Game.DT) {
                acc -= Game.DT;
                game.input(target);
                game.step();
            }
        }
        if (phase == Phase.PLAY && game.over()) {
            endAge += dt;
            if (endAge >= END_DELAY) finishRound();
        }
        for (int i = 0; i < gateFlash.length; i++) {
            gateFlash[i] = Math.max(0, gateFlash[i] - dt * 3);
            if (game.taken[i] >= 0) gateFade[i] = Math.min(1, gateFade[i] + dt * 3);
        }
        for (int i = 0; i < crashFlash.length; i++) crashFlash[i] = Math.max(0, crashFlash[i] - dt * 3);
        hurt = Math.max(0, hurt - dt * 3);
        shake = Math.max(0, shake - dt * 3);
        squadPulse = Math.max(0, squadPulse - dt * 3);
        soundGap = Math.max(0, soundGap - dt);
        // the count on the squad catches up quickly
        if (shownN != game.n) {
            float d = game.n - shownN;
            int step = (int) Math.ceil(Math.abs(d) * Math.min(1, dt * 12));
            shownN += (int) Math.signum(d) * Math.max(1, step);
            if ((d > 0 && shownN > game.n) || (d < 0 && shownN < game.n)) shownN = game.n;
        }
        float drag = (float) Math.exp(-dt * 2.5);
        for (int i = 0; i < MAX_PARTS; i++) {
            if (plife[i] <= 0) continue;
            plife[i] -= dt;
            px[i] += pvx[i] * dt;
            py[i] += pvy[i] * dt - (phase == Phase.PLAY ? (float) Game.SCROLL * dt : 0);
            ph[i] += pvh[i] * dt;
            pvh[i] -= 700 * dt;
            if (ph[i] < 0) {
                ph[i] = 0;
                pvh[i] = 0;
            }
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
    public void shot() {
        if (host != null && soundGap <= 0) {
            host.sound().shot();
            soundGap = 0.12f;
        }
    }

    @Override
    public void gate(int pair, int side, boolean good) {
        gateFlash[pair] = 1;
        squadPulse = 1;
        int type = side == 0 ? game.level.lt[pair] : game.level.rt[pair];
        if (host != null) {
            if (good) host.sound().gate(type == Gate.MUL ? 2 : type == Gate.ADD ? 0 : 1);
            else host.sound().bad();
        }
        burst((float) game.x, 0, 40, good ? GOOD : BAD, 16, 160);
    }

    @Override
    public void killed(double x, double y, int kind) {
        killsThisFrame++;
        boolean big = kind == Level.BRUTE || kind == Level.BOSS;
        if (killsThisFrame <= 4 || big) {
            int col = kind == Level.BOSS ? BOSS : kind == Level.BRUTE ? BRUTE : ZOMBIE;
            burst((float) x, (float) y, 20, col, kind == Level.BOSS ? 50 : big ? 12 : 5, kind == Level.BOSS ? 320 : 140);
        }
        if (host != null) {
            if (kind == Level.BOSS) host.sound().thud();
            else if (killsThisFrame == 1) host.sound().splat();
        }
        if (kind == Level.BOSS) shake = 1;
    }

    @Override
    public void bitten(double x, double y, int lost) {
        bitesThisFrame++;
        hurt = 1;
        shake = Math.min(1, shake + 0.25f);
        if (bitesThisFrame <= 3) burst((float) x, (float) Game.front(game.n), 20, SOLDIER, Math.min(12, 2 + lost), 150);
        if (host != null && bitesThisFrame == 1) host.sound().thud();
    }

    @Override
    public void crashed(int obstacle, int lost) {
        crashFlash[obstacle] = 1;
        hurt = 1;
        shake = Math.min(1, shake + 0.4f);
        burst((float) game.x, 0, 20, SOLDIER, Math.min(16, 3 + lost), 170);
        if (host != null) {
            host.sound().thud();
            host.sound().bad();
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

    private void burst(float x, float y, float h, int col, int n, float speed) {
        for (int k = 0; k < n; k++) {
            int i = nextPart;
            nextPart = (nextPart + 1) % MAX_PARTS;
            double a = rnd() * Math.PI * 2;
            float v = speed * (0.3f + 0.7f * rnd());
            px[i] = x;
            py[i] = y;
            ph[i] = h;
            pvx[i] = (float) Math.cos(a) * v;
            pvy[i] = (float) Math.sin(a) * v;
            pvh[i] = 150 + 200 * rnd();
            pmax[i] = plife[i] = 0.4f + 0.35f * rnd();
            psize[i] = 3 + 4 * rnd();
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
                    // carry on with a finger still down
                    int other = idx == 0 ? 1 : 0;
                    pointer = e.getPointerId(other);
                    lastX = e.getX(other);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                pointer = -1;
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
        lastX = x;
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
                }
                break;
            case READY:
                setPhase(Phase.PLAY);
                break;
            case OVER: {
                if (phaseAge < OVER_WAIT) return;
                click();
                boolean won = game.state == Game.State.WON;
                boolean last = won && levelNo == Levels.count();
                load(won && !last ? levelNo + 1 : levelNo);
                pick = levelNo;
                setPhase(last ? Phase.TITLE : Phase.READY);
                break;
            }
            default:
                break;
        }
    }

    /** The finger moves to x (view pixels): the squad moves as far, the same way. */
    void move(float x) {
        float dx = x - lastX;
        lastX = x;
        if (phase == Phase.READY && Math.abs(dx) > 0) setPhase(Phase.PLAY);
        if (phase != Phase.PLAY || game.over()) return;
        layoutWorld();
        double hw = game.halfWidth();
        target = Math.max(hw, Math.min(Game.W - hw, target + dx / (s0 * f(0))));
    }

    private void click() {
        if (host != null) host.sound().click();
    }

    // ------------------------------------------------------------ projection

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        shaderH = -1;
    }

    private void layoutWorld() {
        float d = getResources().getDisplayMetrics().density;
        top = insetTop + 58 * d;
        bottom = getHeight() - insetBottom;
        float far = f(FAR);
        horizon = (top - far * bottom) / (1 - far);
        float avail = Math.max(1, bottom - top);
        s0 = Math.min(getWidth() / 620f, avail * 0.8f / 600f);
        cx = getWidth() / 2f;
    }

    /** Perspective shrink at road distance y: 1 at the bottom of the screen. */
    private static float f(double y) {
        return DEPTH / (DEPTH + (float) y - NEAR);
    }

    private float sx(double x, double y) {
        return cx + (float) (x - Game.MID) * s0 * f(y);
    }

    private float sy(double y) {
        return horizon + (bottom - horizon) * f(y);
    }

    private float s(double v, double y) {
        return (float) v * s0 * f(y);
    }

    // ------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        layoutWorld();
        float d = getResources().getDisplayMetrics().density;
        int w = getWidth(), h = getHeight();
        if (shaderH != h) {
            groundShader = new LinearGradient(0, top, 0, bottom, GROUND_FAR, GROUND, Shader.TileMode.CLAMP);
            roadShader = new LinearGradient(0, top, 0, bottom, ROAD_FAR, ROAD, Shader.TileMode.CLAMP);
            shaderH = h;
        }
        fill.setShader(groundShader);
        c.drawRect(0, 0, w, h, fill);
        fill.setShader(null);

        c.save();
        // the road stops below the level name and stats
        c.clipRect(0, top - 6 * d, w, h);
        if (shake > 0) {
            float k = shake * shake * 5 * d;
            c.translate((float) Math.sin(clock * 71) * k, (float) Math.cos(clock * 53) * k);
        }
        drawRoad(c);
        drawThings(c);
        drawBullets(c);
        drawSquad(c, d);
        drawParticles(c);
        c.restore();
        if (hurt > 0) {
            fill.setColor(withAlpha(0xFFFF2030, 0.22f * hurt));
            c.drawRect(0, 0, w, h, fill);
        }
        drawHud(c, d);

        if (phase == Phase.TITLE) drawTitle(c, d);
        else if (phase == Phase.READY) drawReady(c, d);
        else if (phase == Phase.OVER) drawOver(c, d);
    }

    private void quad(Canvas c, double x0, double x1, double y0, double y1) {
        path.reset();
        path.moveTo(sx(x0, y0), sy(y0));
        path.lineTo(sx(x1, y0), sy(y0));
        path.lineTo(sx(x1, y1), sy(y1));
        path.lineTo(sx(x0, y1), sy(y1));
        path.close();
        c.drawPath(path, fill);
    }

    private void drawRoad(Canvas c) {
        double p = game.progress();
        fill.setShader(roadShader);
        quad(c, -10, Game.W + 10, NEAR, FAR + 40);
        fill.setShader(null);
        // curbs: red and white blocks that move with the road
        double step = 60;
        double first = Math.floor((p + NEAR) / step) * step;
        for (double z = first; z - p < FAR + 40; z += step) {
            double y0 = Math.max(NEAR, z - p), y1 = z + step - p;
            if (y1 <= NEAR) continue;
            boolean red = ((long) Math.floor(z / step) & 1) == 0;
            fill.setColor(red ? CURB_RED : ROAD_EDGE);
            quad(c, -22, -6, y0, y1);
            quad(c, Game.W + 6, Game.W + 22, y0, y1);
        }
        // the middle line: dashes, where the gate pairs split
        fill.setColor(ROAD_MARK);
        double ds = 110;
        double df = Math.floor((p + NEAR) / ds) * ds;
        for (double z = df; z - p < FAR; z += ds) {
            double y0 = Math.max(NEAR, z - p), y1 = z + 50 - p;
            if (y1 <= NEAR) continue;
            quad(c, Game.MID - 3, Game.MID + 3, y0, y1);
        }
        // the finish: a band across the road at the end
        double fy = game.level.length - p;
        if (fy < FAR + 40 && fy > NEAR - 40) {
            for (int k = 0; k < 12; k++) {
                fill.setColor((k & 1) == 0 ? 0xCCFFFFFF : 0xCC20242C);
                quad(c, k * 50, k * 50 + 50, fy - 14, fy + 14);
            }
        }
    }

    /** Gates, obstacles and zombies, farthest first. */
    private void drawThings(Canvas c) {
        Level lv = game.level;
        double p = game.progress();
        int k = 0;
        int need = lv.gates() + lv.obstacles() + (game.wake - game.lo);
        if (order.length < need) order = new long[need + 32];
        for (int i = game.nextGate > 0 ? game.nextGate - 1 : 0; i < lv.gates(); i++) {
            double y = lv.gz[i] - p;
            if (y > FAR + 60) break;
            if (y < NEAR - 60 || gateFade[i] >= 1) continue;
            order[k++] = key(y, 0, i);
        }
        for (int i = 0; i < lv.obstacles(); i++) {
            double y = lv.oz[i] - p;
            if (y > FAR + 60 || y + lv.od[i] < NEAR - 40) continue;
            order[k++] = key(y, 1, i);
        }
        for (int i = game.lo; i < game.wake; i++) {
            if (!game.walking(i)) continue;
            order[k++] = key(game.zy[i], 2, i);
        }
        Arrays.sort(order, 0, k);
        text.setTypeface(heavy);
        for (int j = k - 1; j >= 0; j--) {
            long o = order[j];
            int kind = (int) ((o >> 16) & 0xF), i = (int) (o & 0xFFFF);
            if (kind == 0) drawGatePair(c, i);
            else if (kind == 1) drawObstacle(c, i);
            else drawZombie(c, i);
        }
    }

    private static long key(double y, int kind, int i) {
        long q = (long) ((y + 5000) * 16);
        return (q << 20) | ((long) kind << 16) | i;
    }

    private void drawGatePair(Canvas c, int i) {
        Level lv = game.level;
        double y = game.gateY(i);
        for (int side = 0; side < 2; side++) {
            int type = side == 0 ? lv.lt[i] : lv.rt[i];
            int val = side == 0 ? lv.lv[i] : lv.rv[i];
            boolean took = game.taken[i] == side;
            float alpha = game.taken[i] < 0 ? 1 : took ? 1 - gateFade[i] : (1 - gateFade[i]) * 0.5f;
            if (alpha <= 0) continue;
            double x0 = side == 0 ? 6 : Game.MID + 6, x1 = side == 0 ? Game.MID - 6 : Game.W - 6;
            boolean good = Gate.good(type);
            int col = good ? GOOD : BAD, dark = good ? GOOD_DARK : BAD_DARK;
            float l = sx(x0, y), r = sx(x1, y), b = sy(y);
            float hgt = s(120, y);
            float t = b - hgt;
            float flash = took ? gateFlash[i] : 0;
            fill.setColor(withAlpha(col, (0.38f + 0.35f * flash) * alpha));
            rect.set(l, t, r, b);
            c.drawRect(rect, fill);
            stroke.setColor(withAlpha(col, alpha));
            stroke.setStrokeWidth(Math.max(1.5f, s(4, y)));
            c.drawRect(rect, stroke);
            // posts
            fill.setColor(withAlpha(dark, alpha));
            float pw = Math.max(2, s(9, y));
            c.drawRect(l - pw / 2, t - s(8, y), l + pw / 2, b, fill);
            c.drawRect(r - pw / 2, t - s(8, y), r + pw / 2, b, fill);
            // the text
            String cap = Gate.caption(type);
            text.setColor(withAlpha(TEXT, alpha));
            float size = s(type == Gate.GUN || type == Gate.SPREAD ? 40 : 54, y) * (1 + 0.2f * flash);
            text.setTextSize(size);
            float mid = (l + r) / 2, cy = (t + b) / 2 - (cap != null ? s(10, y) : 0);
            c.drawText(Gate.label(type, val), mid, cy - (text.descent() + text.ascent()) / 2, text);
            if (cap != null) {
                text.setTextSize(s(20, y));
                text.setColor(withAlpha(0xDDFFFFFF, alpha));
                c.drawText(cap, mid, cy + s(40, y), text);
            }
        }
    }

    private void drawObstacle(Canvas c, int i) {
        Level lv = game.level;
        double y = game.obstacleY(i);
        double x0 = game.obstacleX0(i), x1 = game.obstacleX1(i), dep = lv.od[i];
        boolean sliding = lv.oamp[i] > 0;
        float alpha = game.spent[i] ? 0.45f : 1;
        float fl = crashFlash[i];
        float yb = Math.max(NEAR, (float) y);
        float l = sx(x0, yb), r = sx(x1, yb), b = sy(yb);
        float hgt = s(sliding ? 46 : 40, yb);
        if (sliding) {
            // a row of spinning blades on a rail
            fill.setColor(withAlpha(SAW_DARK, alpha));
            c.drawRect(l, b - hgt * 0.55f, r, b - hgt * 0.4f, fill);
            int blades = Math.max(2, (int) Math.round((x1 - x0) / 55));
            float bw = (r - l) / blades;
            float rad = Math.min(bw * 0.48f, hgt * 0.55f);
            for (int k = 0; k < blades; k++) {
                float bx = l + bw * (k + 0.5f), by = b - hgt * 0.48f;
                fill.setColor(withAlpha(fl > 0 ? BAD : SAW, alpha));
                path.reset();
                int teeth = 8;
                double rot = clock * 9 + k;
                for (int q = 0; q < teeth * 2; q++) {
                    double a = rot + q * Math.PI / teeth;
                    float rr = (q & 1) == 0 ? rad : rad * 0.72f;
                    float qx = bx + (float) Math.cos(a) * rr, qy = by + (float) Math.sin(a) * rr;
                    if (q == 0) path.moveTo(qx, qy);
                    else path.lineTo(qx, qy);
                }
                path.close();
                c.drawPath(path, fill);
                fill.setColor(withAlpha(SAW_DARK, alpha));
                c.drawCircle(bx, by, rad * 0.25f, fill);
            }
            // arrows: it slides
            stroke.setColor(withAlpha(HAZARD, 0.8f * alpha));
            stroke.setStrokeWidth(Math.max(1.5f, s(4, yb)));
            float ay = b - hgt * 1.25f;
            c.drawLine(l + s(8, yb), ay, l + s(24, yb), ay - s(9, yb), stroke);
            c.drawLine(l + s(8, yb), ay, l + s(24, yb), ay + s(9, yb), stroke);
            c.drawLine(r - s(8, yb), ay, r - s(24, yb), ay - s(9, yb), stroke);
            c.drawLine(r - s(8, yb), ay, r - s(24, yb), ay + s(9, yb), stroke);
            return;
        }
        // a concrete barrier: top, then front face with hazard stripes
        float yt = (float) Math.max(NEAR, y + dep);
        fill.setColor(withAlpha(BARRIER_DARK, alpha));
        path.reset();
        path.moveTo(l, b - hgt);
        path.lineTo(r, b - hgt);
        path.lineTo(sx(x1, yt), sy(yt) - s(40, yt));
        path.lineTo(sx(x0, yt), sy(yt) - s(40, yt));
        path.close();
        c.drawPath(path, fill);
        fill.setColor(withAlpha(fl > 0 ? BAD : BARRIER, alpha));
        c.drawRect(l, b - hgt, r, b, fill);
        c.save();
        c.clipRect(l, b - hgt * 0.75f, r, b - hgt * 0.2f);
        fill.setColor(withAlpha(HAZARD, alpha));
        float sw = s(22, yb);
        for (float sx0 = l - hgt; sx0 < r; sx0 += sw * 2) {
            path.reset();
            path.moveTo(sx0, b);
            path.lineTo(sx0 + sw, b);
            path.lineTo(sx0 + sw + hgt, b - hgt);
            path.lineTo(sx0 + hgt, b - hgt);
            path.close();
            c.drawPath(path, fill);
        }
        c.restore();
    }

    private void drawZombie(Canvas c, int i) {
        int kind = game.level.zk[i];
        double y = game.zy[i];
        if (y < NEAR - 80) return;
        double zr = Game.ZR[kind];
        float x = sx(game.zx[i], y), b = sy(y);
        float r = s(zr, y);
        float walk = (float) Math.sin(clock * (kind == Level.RUNNER ? 16 : 8) + i * 1.7);
        int body = kind == Level.BOSS ? BOSS : kind == Level.BRUTE ? BRUTE : kind == Level.RUNNER ? RUNNER : ZOMBIE;
        int dark = kind == Level.BOSS ? BOSS_DARK : kind == Level.BRUTE ? BRUTE_DARK : ZOMBIE_DARK;
        float hgt = r * 2.6f;
        // shadow
        fill.setColor(0x44000000);
        rect.set(x - r, b - r * 0.25f, x + r, b + r * 0.25f);
        c.drawOval(rect, fill);
        // legs
        stroke.setColor(dark);
        stroke.setStrokeWidth(r * 0.38f);
        c.drawLine(x - r * 0.3f, b - hgt * 0.38f, x - r * 0.3f + walk * r * 0.25f, b, stroke);
        c.drawLine(x + r * 0.3f, b - hgt * 0.38f, x + r * 0.3f - walk * r * 0.25f, b, stroke);
        // body
        fill.setColor(kind == Level.WALKER ? ZOMBIE_SHIRT : dark);
        rect.set(x - r * 0.62f, b - hgt * 0.8f, x + r * 0.62f, b - hgt * 0.32f);
        c.drawRoundRect(rect, r * 0.3f, r * 0.3f, fill);
        // arms reaching forward (toward the camera: down the screen)
        stroke.setColor(body);
        stroke.setStrokeWidth(r * 0.3f);
        c.drawLine(x - r * 0.6f, b - hgt * 0.7f, x - r * 0.75f, b - hgt * 0.5f + walk * r * 0.1f, stroke);
        c.drawLine(x + r * 0.6f, b - hgt * 0.7f, x + r * 0.75f, b - hgt * 0.5f - walk * r * 0.1f, stroke);
        // head
        fill.setColor(body);
        float hy = b - hgt * 0.86f, hr = r * 0.5f;
        c.drawCircle(x, hy, hr, fill);
        fill.setColor(EYE);
        c.drawCircle(x - hr * 0.4f, hy, hr * 0.2f, fill);
        c.drawCircle(x + hr * 0.4f, hy, hr * 0.2f, fill);
        if (kind == Level.BOSS) {
            // horns
            fill.setColor(0xFFE0D5C0);
            path.reset();
            path.moveTo(x - hr * 0.7f, hy - hr * 0.6f);
            path.lineTo(x - hr * 1.1f, hy - hr * 1.6f);
            path.lineTo(x - hr * 0.25f, hy - hr * 0.9f);
            path.close();
            path.moveTo(x + hr * 0.7f, hy - hr * 0.6f);
            path.lineTo(x + hr * 1.1f, hy - hr * 1.6f);
            path.lineTo(x + hr * 0.25f, hy - hr * 0.9f);
            path.close();
            c.drawPath(path, fill);
        }
        // health bar on the big ones, once hurt
        double full = game.level.zhp[i], left = game.hp[i];
        if ((kind == Level.BRUTE || kind == Level.BOSS) && (left < full || kind == Level.BOSS)) {
            float bw = r * 1.6f, bh = Math.max(3, r * (kind == Level.BOSS ? 0.14f : 0.18f));
            float by = hy - hr * (kind == Level.BOSS ? 2.0f : 1.5f);
            fill.setColor(0x99000000);
            rect.set(x - bw / 2, by - bh, x + bw / 2, by);
            c.drawRect(rect, fill);
            fill.setColor(BAD);
            rect.set(x - bw / 2, by - bh, x - bw / 2 + bw * (float) (left / full), by);
            c.drawRect(rect, fill);
            if (kind == Level.BOSS) {
                text.setColor(TEXT);
                text.setTextSize(Math.max(10, r * 0.32f));
                c.drawText(String.valueOf((int) Math.ceil(left)), x, by - bh - r * 0.08f, text);
            }
        }
    }

    private void drawBullets(Canvas c) {
        int col = BULLET[game.gun];
        stroke.setColor(col);
        for (int b = 0; b < game.bn; b++) {
            double y = game.by[b];
            float x0 = sx(game.bx[b], y), y0 = sy(y);
            double y2 = y - 22;
            float x1 = sx(game.bx[b] - game.bvx[b] * 22 / Game.BULLET_V, y2), y1 = sy(y2);
            stroke.setStrokeWidth(Math.max(1.5f, s(4 + 1.5 * game.gun, y)));
            c.drawLine(x0, y0, x1, y1, stroke);
        }
    }

    private void layoutFormation(int n) {
        if (n == formN) return;
        formN = n;
        int m = Math.min(Math.max(n, 0), MAX_SHOWN);
        formShown = m;
        if (m == 0) return;
        double hw = Game.halfWidth(n) * 0.9;
        int cols = Math.max(1, Math.min(m, (int) Math.round(Math.sqrt(m * 2.2))));
        double dx = cols == 1 ? 0 : 2 * hw / (cols - 1);
        double dy = Math.max(9, Math.min(18, dx * 0.9));
        double fr = Game.front(n);
        for (int i = 0; i < m; i++) {
            int row = i / cols, col = i % cols;
            int inRow = Math.min(cols, m - row * cols);
            double rdx = inRow == 1 ? 0 : (cols == 1 ? 0 : 2 * hw / (cols - 1));
            double offset = inRow == 1 ? 0 : -(inRow - 1) * rdx / 2;
            // a little stagger so it looks like a crowd, not a grid
            fx[i] = (float) (offset + col * rdx + ((row & 1) == 1 ? rdx * 0.25 : 0));
            fy[i] = (float) (fr * 0.5 - row * dy);
        }
    }

    private void drawSquad(Canvas c, float d) {
        if (game.n <= 0) return;
        layoutFormation(game.n);
        double sxw = game.x;
        float pulse = 1 + 0.15f * squadPulse;
        float bob = (float) Math.sin(clock * 10);
        for (int i = 0; i < formShown; i++) {
            double y = fy[i];
            float x = sx(sxw + fx[i], y), b = sy(y);
            float r = s(8.5, y) * pulse;
            float step = (i & 1) == 0 ? bob : -bob;
            fill.setColor(0x44000000);
            rect.set(x - r, b - r * 0.3f, x + r, b + r * 0.3f);
            c.drawOval(rect, fill);
            // legs
            stroke.setColor(SOLDIER_DARK);
            stroke.setStrokeWidth(r * 0.42f);
            c.drawLine(x - r * 0.3f, b - r * 1.2f, x - r * 0.3f, b - step * r * 0.15f, stroke);
            c.drawLine(x + r * 0.3f, b - r * 1.2f, x + r * 0.3f, b + step * r * 0.15f, stroke);
            // body
            fill.setColor(SOLDIER);
            rect.set(x - r * 0.62f, b - r * 2.5f, x + r * 0.62f, b - r * 1.05f);
            c.drawRoundRect(rect, r * 0.3f, r * 0.3f, fill);
            // gun pointing up the road
            stroke.setColor(0xFF2A2F38);
            stroke.setStrokeWidth(r * (0.28f + 0.07f * game.gun));
            c.drawLine(x + r * 0.45f, b - r * 1.8f, x + r * 0.45f, b - r * (3.1f + 0.25f * game.gun), stroke);
            // head with helmet
            fill.setColor(SKIN);
            c.drawCircle(x, b - r * 2.85f, r * 0.42f, fill);
            fill.setColor(HELMET);
            rect.set(x - r * 0.5f, b - r * 3.4f, x + r * 0.5f, b - r * 2.75f);
            c.drawArc(rect, 180, 180, true, fill);
        }
        // the count, on a badge above the squad
        float topY = sy(Game.front(game.n)) - s(60, 0);
        String label = String.valueOf(Math.max(0, shownN));
        text.setTypeface(heavy);
        text.setTextSize(19 * d);
        float tw = text.measureText(label);
        float bx = sx(sxw, 0);
        fill.setColor(hurt > 0 ? withAlpha(BAD, 0.6f + 0.4f * hurt) : 0xE61572C0);
        rect.set(bx - tw / 2 - 10 * d, topY - 22 * d, bx + tw / 2 + 10 * d, topY + 4 * d);
        c.drawRoundRect(rect, 12 * d, 12 * d, fill);
        text.setColor(TEXT);
        c.drawText(label, bx, topY - 3.5f * d, text);
    }

    private void drawParticles(Canvas c) {
        for (int i = 0; i < MAX_PARTS; i++) {
            if (plife[i] <= 0) continue;
            float k = plife[i] / pmax[i];
            double y = py[i];
            fill.setColor(withAlpha(pcol[i], k));
            c.drawCircle(sx(px[i], y), sy(y) - s(ph[i], y), Math.max(1, s(psize[i], y) * (0.5f + 0.5f * k)), fill);
        }
    }

    private String gunName() {
        return getContext().getString(new int[]{R.string.gun_0, R.string.gun_1, R.string.gun_2, R.string.gun_3}[game.gun]);
    }

    private void drawHud(Canvas c, float d) {
        float mid = getWidth() / 2f;
        float y = insetTop + 24 * d;
        text.setTypeface(heavy);
        text.setColor(TEXT);
        text.setTextSize(18 * d);
        c.drawText(getContext().getString(R.string.level_n, levelNo), mid, y, text);
        // progress along the road, boss or horde at the end
        float bw = Math.min(getWidth() - 120 * d, 220 * d), by = y + 10 * d;
        float frac = (float) Math.max(0, Math.min(1, game.progress() / game.level.length));
        fill.setColor(0x55FFFFFF);
        rect.set(mid - bw / 2, by, mid + bw / 2, by + 5 * d);
        c.drawRoundRect(rect, 3 * d, 3 * d, fill);
        fill.setColor(ORANGE);
        rect.set(mid - bw / 2, by, mid - bw / 2 + bw * frac, by + 5 * d);
        c.drawRoundRect(rect, 3 * d, 3 * d, fill);
        fill.setColor(game.level.boss ? BOSS : BAD);
        c.drawCircle(mid + bw / 2 + 6 * d, by + 2.5f * d, 5 * d, fill);
        // what the squad carries
        text.setTypeface(medium);
        text.setTextSize(12 * d);
        text.setColor(DIM);
        String spread = getContext().getString(new int[]{R.string.spread_0, R.string.spread_1, R.string.spread_2}[game.spread]);
        String stats = getContext().getString(R.string.stats, gunName(), spread,
                String.format(java.util.Locale.getDefault(), "%.1f", game.rate * Game.BASE_RATE));
        c.drawText(stats, mid, by + 21 * d, text);
    }

    private void dim(Canvas c, float a) {
        fill.setColor(withAlpha(0xFF0B111A, a));
        c.drawRect(0, 0, getWidth(), getHeight(), fill);
    }

    private void drawTitle(Canvas c, float d) {
        dim(c, 0.78f);
        float mx = getWidth() / 2f, cy = getHeight() * 0.33f;
        text.setTypeface(heavy);
        text.setTextSize(52 * d);
        text.setColor(ORANGE);
        c.drawText(getContext().getString(R.string.title_1), mx, cy, text);
        text.setColor(TEXT);
        c.drawText(getContext().getString(R.string.title_2), mx, cy + 54 * d, text);
        text.setTypeface(medium);
        text.setTextSize(15 * d);
        text.setColor(DIM);
        c.drawText(getContext().getString(R.string.tagline_1), mx, cy + 92 * d, text);
        c.drawText(getContext().getString(R.string.tagline_2), mx, cy + 114 * d, text);

        // level picker
        float py = cy + 180 * d;
        text.setTypeface(heavy);
        text.setTextSize(26 * d);
        text.setColor(TEXT);
        c.drawText(getContext().getString(R.string.level_n, pick), mx, py, text);
        float aw = 30 * d;
        leftArrow.set(mx - 150 * d - aw, py - 40 * d, mx - 90 * d + aw, py + 22 * d);
        rightArrow.set(mx + 90 * d - aw, py - 40 * d, mx + 150 * d + aw, py + 22 * d);
        drawArrow(c, mx - 120 * d, py - 9 * d, -1, pick > 1, d);
        drawArrow(c, mx + 120 * d, py - 9 * d, 1, pick < best, d);
        text.setTypeface(medium);
        text.setTextSize(13 * d);
        text.setColor(DIM);
        c.drawText(getContext().getString(game.level.boss ? R.string.ends_boss : R.string.ends_horde), mx, py + 26 * d, text);
        c.drawText(getContext().getString(R.string.reached, best, Levels.count()), mx, py + 46 * d, text);

        float pulse = 0.6f + 0.4f * (float) Math.sin(clock * 3);
        text.setTypeface(heavy);
        text.setTextSize(18 * d);
        text.setColor(withAlpha(TEXT, pulse));
        c.drawText(getContext().getString(R.string.tap_to_play), mx, py + 96 * d, text);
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
        float mx = getWidth() / 2f, y = sy(330);
        text.setTypeface(heavy);
        text.setTextSize(20 * d);
        float pulse = 0.65f + 0.35f * (float) Math.sin(clock * 4);
        text.setColor(withAlpha(TEXT, pulse));
        c.drawText(getContext().getString(R.string.drag_to_move), mx, y, text);
        text.setTypeface(medium);
        text.setTextSize(13 * d);
        text.setColor(DIM);
        c.drawText(getContext().getString(R.string.tip), mx, y + 22 * d, text);
        // a hand-drawn left/right hint
        stroke.setColor(withAlpha(ORANGE, pulse));
        stroke.setStrokeWidth(3 * d);
        float ay = y + 46 * d, off = (float) Math.sin(clock * 3) * 20 * d;
        c.drawLine(mx - 60 * d + off, ay, mx + 60 * d + off, ay, stroke);
        c.drawLine(mx - 60 * d + off, ay, mx - 48 * d + off, ay - 8 * d, stroke);
        c.drawLine(mx - 60 * d + off, ay, mx - 48 * d + off, ay + 8 * d, stroke);
        c.drawLine(mx + 60 * d + off, ay, mx + 48 * d + off, ay - 8 * d, stroke);
        c.drawLine(mx + 60 * d + off, ay, mx + 48 * d + off, ay + 8 * d, stroke);
    }

    private void drawOver(Canvas c, float d) {
        boolean won = game.state == Game.State.WON;
        dim(c, Math.min(0.55f, phaseAge * 2));
        float mx = getWidth() / 2f, cy = getHeight() * 0.42f;
        text.setTypeface(heavy);
        text.setTextSize(40 * d);
        String head, sub, tap;
        boolean last = won && levelNo == Levels.count();
        if (won) {
            text.setColor(ORANGE);
            head = getContext().getString(last ? R.string.all_clear : R.string.cleared);
            sub = last ? getContext().getString(R.string.all_clear_sub)
                    : getContext().getString(R.string.cleared_sub, levelNo, game.n);
            tap = getContext().getString(last ? R.string.tap_title : R.string.tap_next, levelNo + 1);
        } else {
            text.setColor(BAD);
            boolean boss = game.lose == Game.Lose.BOSS;
            head = getContext().getString(boss ? R.string.boss_won : R.string.overrun);
            int pct = (int) Math.floor(100 * Math.min(1, game.progress() / game.level.length));
            sub = boss ? getContext().getString(R.string.boss_won_sub) : getContext().getString(R.string.overrun_sub, pct);
            tap = getContext().getString(R.string.tap_retry);
        }
        c.drawText(head, mx, cy, text);
        text.setTypeface(medium);
        text.setTextSize(15 * d);
        text.setColor(DIM);
        c.drawText(sub, mx, cy + 34 * d, text);
        if (phaseAge >= OVER_WAIT) {
            text.setTypeface(heavy);
            text.setTextSize(18 * d);
            float pulse = 0.6f + 0.4f * (float) Math.sin(clock * 3);
            text.setColor(withAlpha(TEXT, pulse));
            c.drawText(tap, mx, cy + 90 * d, text);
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

    /** Sets where the squad heads, in road units, as a drag would. */
    void targetForTest(double x) {
        target = x;
    }

    double targetOfDrag() {
        return target;
    }

    RectF rightArrowForTest() {
        return rightArrow;
    }
}
