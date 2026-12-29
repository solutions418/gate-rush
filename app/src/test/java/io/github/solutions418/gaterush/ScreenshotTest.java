package io.github.solutions418.gaterush;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

/** Drives the real screen off-device and writes PNGs to app/build/screenshots/. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-port-xxhdpi")
public class ScreenshotTest {

    private static final float FRAME = (float) (Game.FIRE_STEPS * Game.DT) / 4; // 4 frames a shot

    @Before
    public void setUp() {
        Locale.setDefault(Locale.US);
        prefs().edit().clear().commit();
    }

    private static android.content.SharedPreferences prefs() {
        return RuntimeEnvironment.getApplication().getSharedPreferences(MainActivity.PREFS, 0);
    }

    private MainActivity start() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ShadowLooper.idleMainLooper();
        return a;
    }

    private static void run(GameView v, float seconds) {
        for (float t = 0; t < seconds; t += FRAME) v.advance(FRAME);
    }

    /** Plays the bot's shots through the real screen (touches in screen pixels) for this many shots. */
    private static int playShots(GameView v, int[] plan, int from, int count) {
        int i = from;
        boolean down = false;
        for (; i < plan.length && i < from + count; i++) {
            int x = plan[i];
            if (x >= 0) {
                float sx = v.screenXForTest(x);
                if (!down) v.down(sx, 2400);
                else v.move(sx);
                down = true;
            } else if (down) {
                v.up();
                down = false;
            }
            // exactly the bot's aim, then one shot's worth of steps
            Game g = v.gameForTest();
            if (x >= 0) g.input(x, true);
            for (int k = 0; k < Game.FIRE_STEPS; k++) {
                g.step();
                if (k % 5 == 4) v.advance((float) (5 * Game.DT), false);
            }
        }
        if (down) v.up();
        return i;
    }

    @Test
    public void playThrough() throws Exception {
        MainActivity a = start();
        GameView v = a.gameView();
        run(v, 1.0f);
        assertEquals(GameView.Phase.TITLE, v.phase());
        render(a, "1_title");

        // tap: ready, but that tap doesn't fire
        v.down(500, 2400);
        v.up();
        assertEquals(GameView.Phase.READY, v.phase());
        assertEquals(Levels.get(1).ammo, v.gameForTest().ammo);
        run(v, 0.3f);
        render(a, "2_ready");

        int[] plan = Plans.get(1);
        int at = playShots(v, plan, 0, 9);
        assertEquals(GameView.Phase.PLAY, v.phase());
        render(a, "3_firing");
        at = playShots(v, plan, at, plan.length);
        for (int k = 0; k < 600 && v.phase() != GameView.Phase.OVER; k++) v.advance(FRAME);
        assertEquals(GameView.Phase.OVER, v.phase());
        assertEquals(Game.State.WON, v.gameForTest().state);
        assertEquals(2, a.level());
        assertEquals(2, a.best());
        run(v, 1.0f);
        render(a, "4_cleared");

        // next level
        v.down(500, 2400);
        v.up();
        assertEquals(GameView.Phase.READY, v.phase());
        assertEquals(2, v.levelForTest());

        // lose level 2 on purpose: fire everything into the bad side
        v.down(v.screenXForTest(300), 2400);
        for (int k = 0; k < 600 && v.phase() != GameView.Phase.OVER; k++) v.advance(FRAME);
        v.up();
        assertEquals(GameView.Phase.OVER, v.phase());
        assertEquals(Game.State.LOST, v.gameForTest().state);
        v.down(500, 2400); // too soon: ignored
        assertEquals(GameView.Phase.OVER, v.phase());
        run(v, 1.0f);
        render(a, "5_lost");
        v.down(500, 2400);
        v.up();
        assertEquals(GameView.Phase.READY, v.phase());
        assertEquals(2, v.levelForTest());
        assertEquals(2, a.best());

        // back to the title, back again leaves
        assertTrue(v.back());
        assertEquals(GameView.Phase.TITLE, v.phase());
        assertTrue(!v.back());
    }

    /** Takes a picture in the middle of a level, playing the bot's winning shots. */
    private void midLevel(int n, int shots, float extra, String name) throws Exception {
        prefs().edit().putInt(MainActivity.KEY_LEVEL, n).putInt(MainActivity.KEY_BEST, n).commit();
        MainActivity a = start();
        GameView v = a.gameView();
        assertEquals(n, v.levelForTest());
        v.down(500, 2400);
        v.up();
        int[] plan = Plans.get(n);
        int at = playShots(v, plan, 0, shots);
        render(a, name);
        // and it still wins from here
        playShots(v, plan, at, plan.length);
        for (int k = 0; k < 4000 && v.phase() != GameView.Phase.OVER; k++) v.advance(FRAME);
        assertEquals(Game.State.WON, v.gameForTest().state);
        if (extra > 0) {
            run(v, extra);
            render(a, name + "_end");
        }
    }

    @Test
    public void level7() throws Exception {
        midLevel(7, 30, 0, "6_level7");
    }

    @Test
    public void level16Base() throws Exception {
        midLevel(16, 45, 0, "7_level16_base");
    }

    @Test
    public void level36() throws Exception {
        midLevel(36, 55, 1f, "8_level36");
    }

    @Test
    public void pickALevel() throws Exception {
        prefs().edit().putInt(MainActivity.KEY_LEVEL, 3).putInt(MainActivity.KEY_BEST, 5).commit();
        MainActivity a = start();
        GameView v = a.gameView();
        run(v, 0.2f);
        render(a, "9_pick"); // lays out the arrows
        assertEquals(3, v.pickForTest());
        RectF r = v.rightArrowForTest();
        v.down(r.centerX(), r.centerY());
        v.up();
        v.down(r.centerX(), r.centerY());
        v.up();
        assertEquals(5, v.pickForTest());
        v.down(r.centerX(), r.centerY()); // can't go past the best
        v.up();
        assertEquals(5, v.pickForTest());
        assertEquals(GameView.Phase.TITLE, v.phase());
        render(a, "9_pick");
        assertEquals(5, v.levelForTest());
    }

    /** Android 16 may ignore the portrait lock on tablets: it still plays. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    public void wideScreen() throws Exception {
        MainActivity a = start();
        GameView v = a.gameView();
        render(a, "10_wide_title");
        v.down(500, 500);
        v.up();
        playShots(v, Plans.get(1), 0, 12);
        render(a, "11_wide");
    }

    @Test
    public void soundSwitch() throws Exception {
        MainActivity a = start();
        View s = a.findViewById(R.id.sound);
        assertTrue(s.getAlpha() < 0.6f);
        assertTrue(!a.muted());
        s.performClick();
        assertTrue(a.muted());
        assertEquals(a.getString(R.string.sound_on), s.getContentDescription());
        s.performClick();
        assertTrue(!a.muted());
    }

    @Test
    public void soundsAreValidWav() {
        byte[] w = Sound.wav(Sound.bell(523.25, 0.5, 0.3));
        assertEquals(44 + 2 * Sound.knock(200, 0.1).length, Sound.wav(Sound.knock(200, 0.1)).length);
        assertTrue(Sound.whoosh(0.1, 150).length > 0);
        assertTrue(Sound.buzz().length > 0);
        assertEquals('R', w[0]);
        assertEquals('W', w[8]);
        assertEquals(44 + 44100 / 2 * 2, w.length);
    }

    @Test
    public void aboutBox() throws Exception {
        MainActivity a = start();
        View info = a.findViewById(R.id.about);
        assertTrue(info.getAlpha() < 0.6f);
        info.performClick();
        ShadowLooper.idleMainLooper();
        AlertDialog d = a.aboutDialog();
        assertTrue(d.isShowing());
        TextView tv = findText(d.getWindow().getDecorView());
        String s = tv.getText().toString();
        assertTrue(s, s.contains("Version " + BuildConfig.VERSION_NAME));
        assertTrue(s, s.contains("github.com/solutions418/gate-rush"));
        renderDialog(d, "12_about");
    }

    @Test
    public void noPermissions() throws Exception {
        PackageInfo pi = RuntimeEnvironment.getApplication().getPackageManager().getPackageInfo(
                RuntimeEnvironment.getApplication().getPackageName(), PackageManager.GET_PERMISSIONS);
        assertNull(pi.requestedPermissions);
    }

    @Test
    public void icon() throws Exception {
        Drawable icon = RuntimeEnvironment.getApplication().getDrawable(R.mipmap.ic_launcher);
        int size = 432;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        icon.setBounds(0, 0, size, size);
        icon.draw(new Canvas(bmp));
        save(bmp, "icon");
        // a ring of orange shows inside the launcher's mask, round the face
        int px = bmp.getPixel(12, size / 2);
        assertEquals(0xFF, (px >> 16) & 0xFF);
        assertEquals(0x95, (px >> 8) & 0xFF);
    }

    private static TextView findText(View v) {
        if (v instanceof TextView && ((TextView) v).getText().toString().contains("Version")) return (TextView) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView t = findText(g.getChildAt(i));
                if (t != null) return t;
            }
        }
        return null;
    }

    private void render(android.app.Activity a, String name) throws Exception {
        ShadowLooper.idleMainLooper();
        View root = a.getWindow().getDecorView();
        Bitmap bmp = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(a.getColor(R.color.background));
        root.draw(c);
        save(bmp, name);
    }

    private void renderDialog(AlertDialog d, String name) throws Exception {
        View root = d.getWindow().getDecorView();
        Bitmap bmp = Bitmap.createBitmap(Math.max(1, root.getWidth()), Math.max(1, root.getHeight()),
                Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bmp));
        save(bmp, name);
    }

    private static void save(Bitmap bmp, String name) throws Exception {
        File dir = new File("build/screenshots");
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
