// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Settings as six plates and a driver banner instead of one long list (owner, 2026-12-08: the list was "sort of
 * daunting for that small screen"). Each plate says how its part is set, so most players read the screen and never
 * open anything; inside a plate are a few large rows with the choices on them, and the rarely needed rows are folded
 * away. On a handheld with two screens the mechanism above follows the plate under the cursor (TopScene.focus).
 *
 * The plates draw themselves (Card): steel, a blood edge, a mark of their own behind the words, a stencilled
 * number and a reload bar whose marker runs to the sweet spot when the cursor lands. Nothing here animates while
 * nothing changes.
 */
final class SettingsHub {
    static final String PICTURE = "picture", SOUND = "sound", LOOK = "look", PLAYING = "playing", PLAYER = "player",
            HELP = "help", DRIVERS = "drivers", FIX = "fix", STORE_FREE = "store:free", STORE_SAVES = "store:saves";
    static final String[] ORDER = {PICTURE, SOUND, LOOK, PLAYING, PLAYER, HELP};
    private static final String FIX_PICTURE = "fix:picture", FIX_CLOSES = "fix:closes", FIX_SLOW = "fix:slow";

    private SettingsHub() {}

    static String title(String id) {
        switch (id) {
            case PICTURE: return T.t("Picture");
            case SOUND: return T.t("Sound");
            case LOOK: return T.t("Look");
            case PLAYING: return T.t("In game");
            case PLAYER: return T.t("Player");
            case HELP: return T.t("Help");
            case DRIVERS: return T.t("Graphics driver");
            case FIX: return T.t("Troubleshoot");
            case STORE_FREE: return T.t("Free up space");
            case STORE_SAVES: return T.t("Saves and backups");
            case FIX_PICTURE: return T.t("Broken picture");
            case FIX_CLOSES: return T.t("Game closes");
            default: return T.t("Runs slow");
        }
    }

    private static String onOff(boolean on) { return on ? T.t("On") : T.t("Off"); }

    private static String effects(SharedPreferences sp) {
        return sp.getBoolean(Prefs.REDUCE_MOTION, false) ? T.t("Still") : sp.getBoolean(Prefs.SIMPLE_ART, false) ? T.t("Simple") : T.t("Full");
    }

    private static String sharing(SharedPreferences sp) {
        boolean count = sp.getBoolean(Prefs.USAGE_COUNT, true), perf = sp.getBoolean(Prefs.PERF_REPORTS, true);
        return count && perf ? T.t("Everything") : count ? T.t("Count only") : perf ? T.t("Reports only") : T.t("Nothing");
    }

    private static String chip(Context c) {
        String g = Device.info(c).gpu;
        return g.isEmpty() ? T.t("unknown") : g.replace("(TM) ", "");
    }

    /** How many offered drivers were made for this device's chip. */
    private static int fitting(Context c) {
        int n = 0;
        for (Drivers.Offer f : Drivers.offers(c)) if (f.fits(c)) n++;
        return n;
    }

    static String fitName(String fit) {
        return "zoom".equals(fit) ? T.t("Zoom") : "stretch".equals(fit) ? T.t("Stretch") : T.t("Fit");
    }

    /** The two lines under a plate's name: how that part is set right now. */
    static String[] summary(MainActivity a, String id) {
        SharedPreferences sp = Prefs.get(a);
        switch (id) {
            case PICTURE: return new String[]{Graphics.label(a), T.t("Motion blur ") + onOff(sp.getBoolean(Prefs.CINEMATIC_BLUR, false)).toLowerCase(Locale.ROOT)};
            case SOUND: {
                boolean music = sp.getBoolean(Prefs.MENU_MUSIC, true);
                return new String[]{music ? T.t("Menu music ") + Prefs.musicVolume(a) + "%" : T.t("Menu music off"),
                        T.t("Rumble ") + onOff(sp.getBoolean(Prefs.UI_RUMBLE, true)).toLowerCase(Locale.ROOT)};
            }
            case LOOK: return new String[]{effects(sp) + T.t(" effects"), Ui.fps + " fps"};
            case PLAYING: return new String[]{sp.getBoolean(Prefs.OVERLAY_RIGHT, false) ? T.t("Overlay on the right") : T.t("Overlay on the left"),
                    a.dual || Screens.secondDisplay(a) ? (sp.getBoolean(Prefs.LOWER_BLACK, false) ? T.t("Lower screen goes black") : T.t("Lower screen dims")) : String.format(T.t("Quick keys on %s"), QuickKeysPage.name(QuickKeysPage.binds(a).get(org.emergencenative.host.QuickBinds.HOLD)))};
            case PLAYER: {
                String who = Prefs.cleanName(sp.getString(Prefs.PLAYER_NAME, ""));
                return new String[]{(who.isEmpty() ? T.t("No name yet") : who) + "  ·  " + Games.languageLabel(a), T.t("Sharing: ") + sharing(sp).toLowerCase(Locale.ROOT)};
            }
            case HELP: {
                int waiting = Packs.waiting(a);
                return new String[]{T.t("Fix or report"), waiting == 0 ? T.t("Up to date") : waiting == 1 ? T.t("1 update ready") : waiting + " " + T.t("updates ready")};
            }
            case FIX_PICTURE: return new String[]{T.t("Black, or wrong colours:"), T.t("try another driver")};
            case FIX_CLOSES: return new String[]{T.t("At the start, or while you play:"), T.t("a fix for each")};
            case FIX_SLOW: return new String[]{T.t("Lower the quality"), T.t("one step")};
            default: return new String[]{"", ""};
        }
    }

    /**
     * For a plate too small to say both lines whole (the lower screen's plates hold two rows; Russian, Spanish and
     * French run long): each line's shorter forms, in the order they are tried. "" leaves the line out, which gives
     * the other line both rows. Only texts the launcher already has. A line with no entry is always shown whole.
     */
    static String[][] shorter(MainActivity a, String id) {
        SharedPreferences sp = Prefs.get(a);
        switch (id) {
            // "High" for "Recommended: High"; the blur line goes when it is the one that overruns
            case PICTURE: return new String[][]{{Graphics.name(Graphics.effective(a))}, {""}};
            case SOUND: return new String[][]{null, {""}};
            case LOOK: return new String[][]{{effects(sp)}, null};
            case PLAYING: return new String[][]{null, {""}};
            case PLAYER: {
                String who = Prefs.cleanName(sp.getString(Prefs.PLAYER_NAME, ""));
                return new String[][]{{who.isEmpty() ? Games.languageLabel(a) : who}, {""}};
            }
            // whether updates wait is what this plate is read for: "Fix or report" gives way first
            case HELP: return new String[][]{{""}, null};
            default: return null;
        }
    }

    /** What the upper screen writes beside the mechanism for this plate: label, value, small note. */
    static String[][] readout(MainActivity a, String id) {
        SharedPreferences sp = Prefs.get(a);
        boolean second = a.dual || Screens.secondDisplay(a);
        switch (id) {
            case PICTURE: return new String[][]{
                    {T.t("Quality"), Graphics.name(Graphics.effective(a)), Graphics.AUTO.equals(Graphics.chosen(a)) ? T.t("recommended") : ""},
                    {T.t("Driver"), Drivers.name(a, Drivers.effective(a)), Drivers.AUTO.equals(Drivers.chosen(a)) ? T.t("recommended") : ""},
                    {T.t("Resolution"), T.t("Native"), "720p"},
                    {T.t("Screen fit"), fitName(Prefs.screenFit(a)), ""},
                    {T.t("Motion blur"), onOff(sp.getBoolean(Prefs.CINEMATIC_BLUR, false)), ""}};
            case DRIVERS: {
                int n = fitting(a);
                String[] use = {T.t("In use"), Drivers.name(a, Drivers.effective(a)), Drivers.AUTO.equals(Drivers.chosen(a)) ? T.t("recommended") : ""};
                String[] chip = {T.t("Your chip"), chip(a), ""};
                // None offered for this chip: a "0" there read as "nothing works for your chip" while the driver
                // that came with the launcher is in use and working. The row is only shown when it has something.
                if (n == 0) return new String[][]{use, chip};
                return new String[][]{use, chip, {T.t("Made for your chip"), String.valueOf(n), T.t("to download")}};
            }
            case SOUND: {
                boolean music = sp.getBoolean(Prefs.MENU_MUSIC, true);
                return new String[][]{
                        {T.t("Menu music"), music ? String.valueOf(Prefs.musicVolume(a)) : T.t("Off"), music ? "%" : ""},
                        {T.t("Interface sounds"), onOff(sp.getBoolean(Prefs.UI_SOUNDS, true)), ""},
                        {T.t("Controller rumble"), onOff(sp.getBoolean(Prefs.UI_RUMBLE, true)), ""}};
            }
            case LOOK: return new String[][]{
                    {T.t("Effects"), effects(sp), ""},
                    {T.t("Animation"), String.valueOf(Ui.fps), "fps"},
                    {T.t("Game artwork"), onOff(sp.getBoolean(Prefs.ONLINE_ART, true)), ""}};
            case PLAYING: {
                ArrayList<String[]> r = new ArrayList<>();
                r.add(new String[]{T.t("Overlay"), sp.getBoolean(Prefs.OVERLAY_RIGHT, false) ? T.t("Right") : T.t("Left"), ""});
                if (org.libsdl.app.GyroAim.available(a)) {
                    String g = Prefs.gyroAim(a);
                    r.add(new String[]{T.t("Gyro aim"), "off".equals(g) ? T.t("Off") : "aim".equals(g) ? T.t("While aiming") : T.t("Always"), ""});
                }
                if (second) {
                    r.add(new String[]{T.t("Lower screen"), sp.getBoolean(Prefs.LOWER_BLACK, false) ? T.t("Black") : T.t("Dims"), ""});
                    r.add(new String[]{T.t("Session controls"), sp.getBoolean(Prefs.LOWER_ALWAYS_CONTROLS, false) ? T.t("Always") : T.t("On touch"), ""});
                }
                int perf = PerfBar.level(a);
                if (perf > 0) r.add(new String[]{T.t("Performance overlay"), PerfBar.name(perf), ""});
                r.add(new String[]{T.t("Quick keys"), QuickKeysPage.name(QuickKeysPage.binds(a).get(org.emergencenative.host.QuickBinds.HOLD)), T.t("hold")});
                return r.toArray(new String[0][]);
            }
            case PLAYER: {
                String who = Prefs.cleanName(sp.getString(Prefs.PLAYER_NAME, ""));
                return new String[][]{
                        {T.t("Player name"), who.isEmpty() ? T.t("Not set") : who, ""},
                        {T.t("Language"), Games.languageLabel(a), ""},
                        {T.t("Sharing"), sharing(sp), ""}};
            }
            default: {
                int waiting = Packs.waiting(a);
                return new String[][]{
                        {T.t("Updates"), waiting == 0 ? T.t("None") : String.valueOf(waiting), waiting == 0 ? T.t("up to date") : T.t("ready")},
                        {T.t("Version"), a.version().replace("v", ""), ""}};
            }
        }
    }

    // ---- The marks ----

    /** A plate's own mark, drawn in a box of 100 by 100. Our own drawings: nothing from the games. */
    static Path motif(String id) {
        Path p = new Path();
        switch (id) {
            case PICTURE:   // a reticle
                p.addCircle(50, 50, 38, Path.Direction.CW); p.addCircle(50, 50, 15, Path.Direction.CW);
                line(p, 50, 2, 50, 28); line(p, 50, 72, 50, 98); line(p, 2, 50, 28, 50); line(p, 72, 50, 98, 50);
                break;
            case SOUND: {   // a level meter
                float[] top = {38, 26, 14, 34, 20, 42, 32};
                for (int i = 0; i < top.length; i++) line(p, 8 + i * 14, 100 - top[i], 8 + i * 14, top[i]);
                break;
            }
            case LOOK:      // a flame
                p.moveTo(50, 6); p.cubicTo(56, 24, 76, 32, 76, 56); p.cubicTo(76, 92, 24, 92, 24, 56);
                p.cubicTo(24, 44, 32, 40, 34, 28); p.cubicTo(40, 34, 42, 40, 42, 46); p.cubicTo(48, 36, 50, 22, 50, 6); p.close();
                p.moveTo(50, 60); p.cubicTo(54, 66, 58, 68, 58, 76); p.cubicTo(58, 88, 42, 88, 42, 76); p.cubicTo(42, 70, 46, 68, 50, 60); p.close();
                break;
            case PLAYING:   // saw teeth over a rail
                p.moveTo(4, 78);
                for (int i = 0; i < 12; i++) p.lineTo(12 + i * 8, i % 2 == 0 ? 56 : 78);
                line(p, 4, 40, 96, 40); line(p, 4, 28, 96, 28); line(p, 70, 20, 70, 48); line(p, 84, 20, 84, 48);
                break;
            case PLAYER: {  // a tag on its chain
                Matrix m = new Matrix();
                Path tag = new Path();
                tag.addRoundRect(24, 6, 76, 94, 14, 14, Path.Direction.CW);
                tag.addCircle(50, 20, 5, Path.Direction.CW);
                line(tag, 34, 44, 66, 44); line(tag, 34, 58, 66, 58); line(tag, 34, 72, 56, 72);
                m.setRotate(14, 50, 50);
                tag.transform(m);
                p.addPath(tag);
                break;
            }
            case DRIVERS:   // a chip
                p.addRect(28, 28, 72, 72, Path.Direction.CW);
                for (int i = 0; i < 3; i++) {
                    float at = 38 + i * 12;
                    line(p, at, 10, at, 28); line(p, at, 72, at, 90); line(p, 10, at, 28, at); line(p, 72, at, 90, at);
                }
                break;
            case STORE_FREE:    // a crate, and what leaves it
                p.addRect(14, 40, 86, 92, Path.Direction.CW); line(p, 14, 58, 86, 58);
                line(p, 50, 4, 50, 30); line(p, 38, 18, 50, 30); line(p, 62, 18, 50, 30);
                break;
            case STORE_SAVES:   // a save card
                p.moveTo(14, 10); p.lineTo(70, 10); p.lineTo(86, 26); p.lineTo(86, 90); p.lineTo(14, 90); p.close();
                p.addRect(30, 10, 62, 34, Path.Direction.CW); p.addRect(28, 54, 72, 90, Path.Direction.CW);
                break;
            case FIX_PICTURE:   // a dead screen
                p.addRect(6, 14, 94, 74, Path.Direction.CW); line(p, 6, 14, 94, 74); line(p, 94, 14, 6, 74); line(p, 30, 92, 70, 92);
                break;
            case FIX_CLOSES:    // a struck box
                p.addRect(14, 14, 86, 86, Path.Direction.CW); line(p, 34, 34, 66, 66); line(p, 66, 34, 34, 66);
                break;
            case FIX_SLOW:      // a stopwatch
                p.addCircle(50, 56, 38, Path.Direction.CW); line(p, 50, 56, 28, 40); line(p, 38, 8, 62, 8); line(p, 50, 8, 50, 18);
                break;
            default:        // a field dressing cross
                p.moveTo(38, 8); p.lineTo(62, 8); p.lineTo(62, 38); p.lineTo(92, 38); p.lineTo(92, 62); p.lineTo(62, 62);
                p.lineTo(62, 92); p.lineTo(38, 92); p.lineTo(38, 62); p.lineTo(8, 62); p.lineTo(8, 38); p.lineTo(38, 38); p.close();
        }
        return p;
    }

    private static void line(Path p, float x0, float y0, float x1, float y1) { p.moveTo(x0, y0); p.lineTo(x1, y1); }

    // ---- The plate ----

    /** One plate of the hub. Draws everything itself, so the words, the mark and the light move together. */
    static final class Card extends View {
        private final MainActivity a;
        final String id;
        private final String title, number;
        private String[] lines;
        /** Per line, its shorter forms in order, for a plate too small for the whole (see fit()); null: none. */
        private String[][] shorter;
        private String cta;                 // the banner's call on its right edge, or null
        private final boolean banner;
        private final Path mark, placed = new Path(), shape = new Path();
        private final Matrix m = new Matrix();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private float f, sheen = -1f;        // how far the cursor's light has come up; the band of light crossing
        private ValueAnimator glide, sweep;
        private long spinFrom;

        Card(MainActivity a, String id, String number, boolean banner) {
            super(a.ui);
            this.a = a; this.id = id; this.number = number; this.banner = banner;
            title = title(id);
            lines = summary(a, id);
            shorter = shorter(a, id);
            mark = motif(id);
            setBackground(new Plate(Plate.CARD).cut(banner ? 12 : 14));
            Kit.pressable(this);
            setContentDescription(title + ", " + lines[0] + (lines.length > 1 && !lines[1].isEmpty() ? ", " + lines[1] : ""));
            setMinimumHeight(Ui.dp(banner ? 60 : 106));
        }

        private boolean quiet;
        /** A plate outside Settings: the mechanism above does not follow it. */
        Card quiet() { quiet = true; return this; }
        Card lines(String a, String b) { lines = new String[]{a, b}; shorter = null; rows = null; return this; }
        Card cta(String label) { cta = label; return this; }

        @Override protected void onMeasure(int w, int h) {
            int min = getSuggestedMinimumHeight();
            int hm = MeasureSpec.getMode(h);
            int height = hm == MeasureSpec.EXACTLY ? MeasureSpec.getSize(h) : hm == MeasureSpec.AT_MOST ? Math.min(min, MeasureSpec.getSize(h)) : min;
            setMeasuredDimension(MeasureSpec.getSize(w), height);
        }

        @Override protected void onFocusChanged(boolean gain, int direction, android.graphics.Rect previous) {
            super.onFocusChanged(gain, direction, previous);
            light(gain);
            if (gain && !quiet) a.settingsFocus(id);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            // A finger has no cursor: the plate lights while it is held, and the screen above follows it.
            if (e.getAction() == MotionEvent.ACTION_DOWN) { light(true); if (!quiet) a.settingsFocus(id); }
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) { if (!isFocused()) light(false); }
            return super.onTouchEvent(e);
        }

        private void light(boolean on) {
            if (glide != null) glide.cancel();
            if (Ui.still()) { f = on ? 1f : 0f; invalidate(); return; }
            glide = Ui.animator(f, on ? 1f : 0f, on ? 320 : 220, Ui.OUT);
            glide.addUpdateListener(v -> { f = (float) v.getAnimatedValue(); setTranslationY(-Ui.dpf(3) * f); invalidate(); });
            glide.start();
            if (on) { sweep(0); spinFrom = SystemClock.uptimeMillis(); }
        }

        /** A band of light across the steel: once as the plate arrives, and each time the cursor lands. */
        void sweep(long delay) {
            if (Ui.still()) return;
            if (sweep != null) sweep.cancel();
            sweep = ValueAnimator.ofFloat(-0.35f, 1.35f);
            sweep.setDuration(620); sweep.setStartDelay(delay); sweep.setInterpolator(Ui.INOUT);
            sweep.addUpdateListener(v -> { sheen = (float) v.getAnimatedValue(); invalidate(); });
            sweep.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator x) { sheen = -1f; invalidate(); }
            });
            sweep.start();
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (glide != null) glide.cancel();
            if (sweep != null) sweep.cancel();
        }

        private void display(float size) {
            text.setTypeface(Ui.DISPLAY); text.setTextSize(size); text.setLetterSpacing(Ui.locust ? 0.03f : 0.06f);
        }

        private void body(float size) {
            text.setTypeface(Ui.BODY); text.setTextSize(size); text.setLetterSpacing(0f);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), pad = Ui.dpf(banner ? 14 : 15), one = Ui.dpf(1);
            float cut = Ui.dpf(banner ? 12 : 14);
            Plate.outline(shape, 0, 0, w, h, cut);
            c.save();
            c.clipPath(shape);

            // Light from the upper left, and the heat of the cursor coming up from below.
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, w * 0.55f, h * 0.8f, 0x1EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            if (f > 0) {
                p.setShader(new LinearGradient(0, h, 0, h * 0.25f, Ui.alpha(Ui.BLOOD_HOT, 0.26f * f), 0x00E0353F, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
            }
            p.setShader(null);

            // The mark behind the words. On the banner it is the one cog of the screen, and it turns under the cursor.
            float size = banner ? h * 1.9f : Math.min(h * 0.74f, w * 0.5f);
            float mx = banner ? w * 0.56f : w - size * 0.94f - Ui.dpf(4) * f, my = banner ? h * 0.5f - size / 2f : h - size * 0.96f - Ui.dpf(4) * f;
            m.reset();
            m.setScale(size / 100f, size / 100f);
            if (banner) {
                float turn = Ui.still() ? 0f : (SystemClock.uptimeMillis() - spinFrom) / 1000f * 14f * f;
                m.postRotate(turn, size / 2f, size / 2f);
            } else m.postRotate(-6f * f, size / 2f, size / 2f);
            m.postTranslate(mx, my);
            placed.rewind();
            (banner ? cog() : mark).transform(m, placed);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(size * (banner ? 0.012f : 0.03f)); p.setStrokeJoin(Paint.Join.MITER);
            p.setColor(Ui.alpha(Ui.mix(Ui.TEXT, Ui.BLOOD_HOT, f), 0.1f + 0.3f * f));
            c.drawPath(placed, p);

            // The blood edge, thicker under the cursor.
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, 0, h, Ui.BLOOD_HOT, Ui.BLOOD, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, Ui.dpf(3) + Ui.dpf(3) * f, h, p);
            p.setShader(null);

            // The tile with the mark again, small: bone on the dark, white on blood under the cursor.
            float tile = Ui.dpf(banner ? 38 : 30), tx = pad + Ui.dpf(4), ty = banner ? (h - tile) / 2f - Ui.dpf(2) : pad - Ui.dpf(2);
            Path t = new Path();
            Plate.outline(t, tx, ty, tx + tile, ty + tile, Ui.dpf(6));
            p.setColor(Ui.mix(0x8C100E0E, Ui.BLOOD, f));
            c.drawPath(t, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(one);
            p.setColor(Ui.alpha(Ui.BLOOD_HOT, 0.6f + 0.4f * f));
            c.drawPath(t, p);
            m.reset();
            float in = tile * 0.6f;
            m.setScale(in / 100f, in / 100f);
            m.postTranslate(tx + (tile - in) / 2f, ty + (tile - in) / 2f);
            placed.rewind();
            mark.transform(m, placed);
            p.setStrokeWidth(Ui.dpf(1.6f)); p.setColor(Ui.mix(Ui.ACCENT_TEXT, 0xFFFFFFFF, f));
            c.drawPath(placed, p);
            p.setStyle(Paint.Style.FILL);

            if (banner) drawBanner(c, w, h, tx + tile + Ui.dpf(14), pad);
            else drawPlate(c, w, h, pad, ty + tile);

            // Two rivets.
            p.setColor(0xFF6E6059);
            c.drawCircle(w - cut - Ui.dpf(2), Ui.dpf(7), Ui.dpf(2), p);
            c.drawCircle(Ui.dpf(13), h - Ui.dpf(7), Ui.dpf(2), p);
            p.setColor(0x66000000);
            c.drawCircle(w - cut - Ui.dpf(2) + one, Ui.dpf(7) + one, Ui.dpf(1), p);
            c.drawCircle(Ui.dpf(13) + one, h - Ui.dpf(7) + one, Ui.dpf(1), p);

            if (sheen > -0.35f && sheen < 1.35f) {
                float x = w * sheen, band = w * 0.2f;
                p.setShader(new LinearGradient(x - band, 0, x + band, h, new int[]{0, 0x30FFF0DC, 0}, null, Shader.TileMode.CLAMP));
                c.drawRect(x - band, 0, x + band, h, p);
                p.setShader(null);
            }
            c.restore();
            // The banner's cog keeps turning for as long as the cursor rests on it, at the ambient rate.
            if (banner && f > 0.02f && !Ui.still() && Ui.ambient() > 0 && isShown()) Ui.nextFrame(this, Ui.ambient());
        }

        private Path cogPath;
        private Path cog() {
            if (cogPath != null) return cogPath;
            Path g = new Path();
            int teeth = 16;
            for (int i = 0; i < teeth * 4; i++) {
                double ang = Math.PI * 2 * i / (teeth * 4);
                float r = (i % 4 < 2) ? 50f : 42f;
                float x = 50 + (float) Math.cos(ang) * r, y = 50 + (float) Math.sin(ang) * r;
                if (i == 0) g.moveTo(x, y); else g.lineTo(x, y);
            }
            g.close();
            g.addCircle(50, 50, 30, Path.Direction.CW);
            g.addCircle(50, 50, 9, Path.Direction.CW);
            return cogPath = g;
        }

        private void drawPlate(Canvas c, float w, float h, float pad, float under) {
            // On a short plate (the lower screen of two) the name stands beside the tile and the number goes down to
            // the reload bar, so the two lines and the bar still fit; a tall plate stacks them.
            boolean low = h < Ui.dpf(124);
            float left = pad + Ui.dpf(4);
            display(Ui.dpf(Ui.locust ? (low ? 9.5f : 10.5f) : (low ? 12 : 13)));
            text.setTextAlign(Paint.Align.RIGHT);
            text.setColor(Ui.mix(Ui.alpha(Ui.MUTED, 0.5f), Ui.ACCENT_TEXT, f));
            Ui.drawDisplay(c, number, w - pad - Ui.dpf(low ? 2 : 6), low ? h - Ui.dpf(8) : pad + Ui.dpf(13), text);
            text.setTextAlign(Paint.Align.LEFT);

            float tileW = Ui.dpf(30), nameLeft = low ? left + tileW + Ui.dpf(10) : left, room = w - nameLeft - pad;
            String name = title.toUpperCase(Locale.ROOT);
            float size = Ui.dpf(Ui.locust ? 14.5f : 18);
            display(size);
            float tw = Ui.measureDisplay(name, text);
            if (tw > room) { size *= room / tw; display(size); }
            text.setColor(Ui.TEXT);
            float y = low ? under - tileW / 2f + size * 0.36f : under + Ui.dpf(21);
            Ui.drawDisplay(c, name, nameLeft, y, text);
            if (low) y = under + Ui.dpf(1);
            room = w - left - pad;

            body(Ui.dpf(13));
            text.setColor(Ui.SECOND);
            // The lines are fitted, never cut and never in the bar's place (Thor, 2026-12-24: Russian lines ended in
            // dots, and a third row stood where the reload bar belongs). The plate has a budget of rows that leaves
            // the bar its room: two on the lower screen. A long line may take a second row at a space; when the whole
            // does not fit the budget, the line that overruns gives way to its shorter form or is left out (fit()).
            float step = Ui.dpf(17.5f);
            int budget = Math.max(1, (int) ((h - Ui.dpf(19) - y) / step));
            if (rows == null || rowsRoom != room || rowsBudget != budget) {
                rows = fit(room, budget);
                rowsRoom = room; rowsBudget = budget;
            }
            body(Ui.dpf(13) * rowsScale);
            for (String row : rows) {
                y += step;
                c.drawText(row, left, y, text);
            }

            // The reload bar: the marker runs to the sweet spot as the cursor lands, and goes green there.
            float bx0 = left, bx1 = w * 0.6f, by = h - Ui.dpf(11), bh = Ui.dpf(3);
            if (by - bh > y + Ui.dpf(5)) {
                p.setColor(0x8C000000);
                c.drawRect(bx0, by - bh, bx1, by, p);
                float s0 = bx0 + (bx1 - bx0) * 0.58f, s1 = bx0 + (bx1 - bx0) * 0.72f;
                p.setColor(Ui.alpha(Ui.TEXT, 0.42f));
                c.drawRect(s0, by - bh, s1, by, p);
                float at = bx0 + (bx1 - bx0) * 0.65f * f;
                p.setColor(f > 0.92f ? Ui.OK : Ui.TEXT);
                c.drawRect(at - Ui.dpf(1.5f), by - bh - Ui.dpf(2), at + Ui.dpf(1.5f), by + Ui.dpf(2), p);
            }
        }

        // ---- Fitting the lines ----

        private java.util.List<String> rows;
        private float rowsRoom, rowsScale = 1f;
        private int rowsBudget;

        /** One line broken into rows at spaces (anywhere when it has none: Chinese, one very long word). */
        private void wrap(String line, float room, java.util.List<String> out) {
            String rest = line.trim();
            while (!rest.isEmpty()) {
                if (text.measureText(rest) <= room) { out.add(rest); return; }
                int n = Math.max(1, text.breakText(rest, true, room, null));
                int cut = n < rest.length() && rest.charAt(n) == ' ' ? n : rest.lastIndexOf(' ', n - 1);
                if (cut <= 0) cut = n;
                out.add(rest.substring(0, cut).trim());
                rest = rest.substring(cut).trim();
            }
        }

        /**
         * The rows to draw, within the budget, measured with the real letters so it holds in every language. First
         * every line whole, wrapped. Over budget: the line taking the most rows steps down to its next shorter form
         * (see shorter(); the last of them is usually "leave it out"), and again, until it fits. A plate without
         * shorter forms that still overruns gets smaller letters, and only past that are its rows cut.
         */
        private java.util.List<String> fit(float room, int budget) {
            int n = lines.length;
            String[] use = lines.clone();
            int[] at = new int[n];
            java.util.ArrayList<String> out = new java.util.ArrayList<>();
            int[] took = new int[n];
            rowsScale = 1f;
            for (int guard = 0; guard < 24; guard++) {
                body(Ui.dpf(13) * rowsScale);
                out.clear();
                for (int i = 0; i < n; i++) {
                    int before = out.size();
                    if (use[i] != null && !use[i].isEmpty()) wrap(use[i], room, out);
                    took[i] = out.size() - before;
                }
                if (out.size() <= budget) return out;
                int pick = -1;
                for (int i = 0; i < n; i++) {
                    boolean more = shorter != null && i < shorter.length && shorter[i] != null && at[i] < shorter[i].length;
                    if (more && (pick < 0 || took[i] >= took[pick])) pick = i;
                }
                if (pick >= 0) { use[pick] = shorter[pick][at[pick]++]; continue; }
                if (rowsScale > 0.8f) { rowsScale -= 0.06f; continue; }
                break;
            }
            // Past every other means: the rows that fit, the last one cut.
            java.util.ArrayList<String> cut = new java.util.ArrayList<>(out.subList(0, Math.min(budget, out.size())));
            if (out.size() > budget && !cut.isEmpty()) {
                StringBuilder rest = new StringBuilder();
                for (int i = budget - 1; i < out.size(); i++) rest.append(i == budget - 1 ? "" : " ").append(out.get(i));
                cut.set(budget - 1, android.text.TextUtils.ellipsize(rest, text, room, android.text.TextUtils.TruncateAt.END).toString());
            }
            return cut;
        }

        private void drawBanner(Canvas c, float w, float h, float left, float pad) {
            // Hazard stripes along the foot.
            float sh = Ui.dpf(4), step = Ui.dpf(12);
            c.save();
            c.clipRect(0, h - sh, w, h);
            p.setColor(Ui.alpha(Ui.BLOOD_HOT, 0.55f + 0.35f * f));
            Path stripe = new Path();
            for (float x = -step; x < w + step; x += step * 2) {
                stripe.rewind();
                stripe.moveTo(x, h); stripe.lineTo(x + step, h); stripe.lineTo(x + step + sh, h - sh); stripe.lineTo(x + sh, h - sh); stripe.close();
                c.drawPath(stripe, p);
            }
            c.restore();

            float right = w - pad;
            if (cta != null) {
                display(Ui.dpf(Ui.locust ? 10.5f : 13.5f));
                String label = cta.toUpperCase(Locale.ROOT);
                float cw = Ui.measureDisplay(label, text) + Ui.dpf(30), ch = Ui.dpf(40);
                float cx = right - cw, cy = (h - ch) / 2f - Ui.dpf(1);
                Path pill = new Path();
                Plate.outline(pill, cx, cy, right, cy + ch, Ui.dpf(7));
                p.setShader(new LinearGradient(0, cy, 0, cy + ch, Ui.mix(0xFFB92C37, Ui.BLOOD_HOT, f), Ui.BLOOD_DARK, Shader.TileMode.CLAMP));
                c.drawPath(pill, p);
                p.setShader(null);
                text.setColor(0xFFFFFFFF);
                Ui.drawDisplay(c, label, cx + Ui.dpf(15), cy + ch / 2f + text.getTextSize() * 0.36f, text);
                right = cx - Ui.dpf(14);
            }
            float room = right - left;
            String name = title.toUpperCase(Locale.ROOT);
            float size = Ui.dpf(Ui.locust ? 14.5f : 18);
            display(size);
            float tw = Ui.measureDisplay(name, text);
            if (tw > room) { size *= room / tw; display(size); }
            text.setColor(Ui.TEXT);
            Ui.drawDisplay(c, name, left, h / 2f - Ui.dpf(4), text);
            body(Ui.dpf(13.5f));
            text.setColor(Ui.SECOND);
            String line = lines[0] + (lines.length > 1 && !lines[1].isEmpty() ? "   ·   " + lines[1] : "");
            c.drawText(android.text.TextUtils.ellipsize(line, text, room, android.text.TextUtils.TruncateAt.END).toString(), left, h / 2f + Ui.dpf(16), text);
        }
    }

    // ---- The hub ----

    /** The Settings section's first page. */
    static View home(final Screens.Screen s, final MainActivity a) {
        ScrollView[] scroll = new ScrollView[1];
        LinearLayout col = s.page(scroll);
        col.addView(s.header(null, T.t("Settings")));
        a.settingsFocus(null);

        // Updates waiting stay the loudest thing on the page (owner, 2026-12-04).
        int waiting = Packs.waiting(a);
        View first = null;
        if (waiting > 0) {
            View up = Kit.button(a.ui, (waiting == 1 ? T.t("1 update ready") : waiting + " " + T.t("updates ready")) + "  ·  " + T.t("Update now"),
                    Plate.PRIMARY, v -> a.go(new UpdatesScreen(a)));
            Kit.add(col, up, -1, Ui.dp(60), 12);
            first = up;
        }

        // Drivers are the first thing a player with a broken picture needs: one wide plate above the rest.
        int more = fitting(a);
        final Card driver = new Card(a, DRIVERS, "", true)
                .lines(T.t("In use: ") + Drivers.name(a, Drivers.effective(a)), T.t("Your chip: ") + chip(a))
                .cta(more > 0 ? more + " " + T.t("more for your chip") : T.t("Choose"));
        driver.setOnClickListener(v -> a.go(new DriverPage(a)));
        // The update list recommends a driver for this chip and it is not on the device yet: the plate gets it in
        // one press, and says whose it is (it is not ours). The page with every driver moves to a row underneath.
        final Drivers.Offer get = Drivers.wanted(a);
        if (get != null) {
            driver.lines(T.t("Recommended for your chip, by {0}").replace("{0}", get.author), T.t("In use: ") + Drivers.name(a, Drivers.effective(a)))
                    .cta(T.t("Get {0}").replace("{0}", get.name));
            driver.setContentDescription(T.t("Get {0}").replace("{0}", get.name) + ", " + T.t("Recommended for your chip, by {0}").replace("{0}", get.author));
            driver.setOnClickListener(v -> Screens.getDriver(a, get, pct -> { driver.cta(pct + "%"); driver.invalidate(); }, null));
        }
        Kit.add(col, driver, -1, -2, 10);
        if (get != null)
            Kit.add(col, Kit.row(a.ui, null, T.t("All drivers"), T.t("Every driver for your chip, and this device's own"), null, v -> a.go(new DriverPage(a))), -1, -2, 7);
        if (first == null) first = driver;
        driver.sweep(120);

        int across = a.wide || a.dual ? 3 : 2;
        LinearLayout row = null;
        for (int i = 0; i < ORDER.length; i++) {
            final String id = ORDER[i];
            if (i % across == 0) {
                row = new LinearLayout(a.ui);
                row.setClipChildren(false);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, 0, 1);
                rp.topMargin = Ui.dp(8);
                col.addView(row, rp);
            }
            Card card = new Card(a, id, "0" + (i + 1), false);
            card.setOnClickListener(v -> a.go(new Page(a, id)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            if (i % across > 0) lp.leftMargin = Ui.dp(10);
            row.addView(card, lp);
            row.setMinimumHeight(Ui.dp(106));
            card.sweep(200 + i * 70L);
        }

        // Under the plates, one slim strip of the same iron: the way to the guided fixes, named for what it does
        // (owner, 2026-12-08: the loose line of text there "isn't good wording, and isn't good flow").
        LinearLayout fix = new LinearLayout(a.ui);
        fix.setGravity(Gravity.CENTER_VERTICAL);
        fix.setBackground(new Plate(Plate.ROW));
        fix.setPadding(Ui.dp(14), Ui.dp(4), Ui.dp(12), Ui.dp(4));
        fix.setMinimumHeight(Ui.dp(42));
        Kit.Glyph cross = new Kit.Glyph(a.ui, Art.ALERT, Ui.ACCENT_TEXT);
        fix.addView(cross, new LinearLayout.LayoutParams(Ui.dp(18), Ui.dp(18)));
        TextView name = Ui.medium(a.ui, T.t("Troubleshoot"), 15, Ui.TEXT);
        name.setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
        fix.addView(name);
        TextView what = Ui.text(a.ui, T.t("Broken picture, a game closing, slow play"), 13.5f, Ui.MUTED);
        what.setMaxLines(2);   // a long translation takes a second line instead of being cut (Russian, 2026-12-24)
        what.setEllipsize(android.text.TextUtils.TruncateAt.END);
        fix.addView(what, new LinearLayout.LayoutParams(0, -2, 1));
        fix.addView(new Kit.Glyph(a.ui, Art.CHEVRON, Ui.MUTED), new LinearLayout.LayoutParams(Ui.dp(16), Ui.dp(16)));
        fix.setContentDescription(T.t("Troubleshoot") + ", " + T.t("Broken picture, a game closing, slow play"));
        Kit.pressable(fix);
        fix.setOnClickListener(v -> a.go(new FixPage(a)));
        Kit.add(col, fix, -1, -2, 8);

        s.focus = first;
        Ui.stagger(col, 40);
        return scroll[0];
    }

    /**
     * On one wide screen a page of rows does not run the full width: the rows keep a readable measure on the left
     * and the picture behind stays in view on the right. (On two screens the lower one is narrow already.)
     */
    static void measure(MainActivity a, LinearLayout col) {
        if (!a.wide || a.dual) return;
        int width = a.ui.getResources().getDisplayMetrics().widthPixels;
        int spare = width - col.getPaddingLeft() - col.getPaddingRight() - Ui.dp(700);
        if (spare > 0) col.setPadding(col.getPaddingLeft(), col.getPaddingTop(), col.getPaddingRight() + spare, col.getPaddingBottom());
    }

    // ---- A plate's page ----

    /** Which pages have their rarely needed rows unfolded, for as long as the app runs. */
    private static final java.util.HashSet<String> UNFOLDED = new java.util.HashSet<>();
    /** Preview aid: the performance overlay's level to show on the In game page the next time it is built; 0 for the setting. */
    static int previewHud;

    static final class Page extends Screens.Screen {
        private final String id;
        private LinearLayout col;
        private View first;
        private int rows;

        Page(MainActivity a, String id) { super(a); this.id = id; }
        @Override Screens.Screen fresh() { return new Page(a, id); }
        @Override void scene(BreachView b) { b.scene(0.97f, 1.1f, 130, 0.5f, 0f, Art.TALONS, Ui.BLOOD); }

        private void add(View v) {
            Kit.add(col, v, -1, -2, rows++ == 0 ? 14 : 7);
            if (first == null && v.isFocusable()) first = v;
        }

        /**
     * The performance overlay: the choice, and under it the overlay itself with made-up readings, moving as it does
     * in a game, so the player sees what each choice looks like before starting one.
     */
    private void perfRow(SharedPreferences sp) {
        // Preview aid (--es screen ingame --es hud 1..3): that level's preview, in view, without touching the setting.
        final int forced = previewHud;   // stays for as long as the app runs: the page is built more than once
        int mode = forced > 0 ? forced : PerfBar.level(a);
        add(Kit.choice(a.ui, T.t("Performance overlay"), T.t("The frame rate in the top left corner of the game. Lite adds a trace, the frame time, the graphics chip's load and clock, and the temperature, in one line. Full view is a panel with a small moving graph for each reading, and can cost a little speed. Also in the overlay during play"),
                new String[]{T.t("Off"), T.t("Frame rate"), T.t("Lite"), T.t("Full view")}, mode,
                i -> { sp.edit().putInt(Prefs.PERF_HUD, i).apply(); a.refresh(); }));
        if (mode == 0) return;
        android.widget.FrameLayout stage = new android.widget.FrameLayout(a.ui);
        stage.setBackgroundColor(0xFF0B0808);
        stage.setPadding(Ui.dp(12), Ui.dp(12), Ui.dp(12), Ui.dp(12));
        org.emergencenative.host.PerfHud hud = new org.emergencenative.host.PerfHud(a.ui, a.selected == null ? 30 : FrameRates.chosen(a, a.selected.id));
        stage.addView(hud, new android.widget.FrameLayout.LayoutParams(-2, -2));
        hud.setMode(mode);
        if (!Ui.still()) hud.demo(); else hud.demoStill();
        stage.setContentDescription(T.t("Performance overlay"));
        Kit.add(col, stage, -1, -2, 4);
        if (forced > 0) stage.postDelayed(() -> stage.requestRectangleOnScreen(new android.graphics.Rect(0, -Ui.dp(150), stage.getWidth(), stage.getHeight() + Ui.dp(24)), true), 900);
    }

    private void toggle(String title, String sub, String pref, boolean def, Runnable changed) {
            add(Kit.toggle(a.ui, title, sub, pref, def, () -> { if (changed != null) changed.run(); a.settingsFocus(id); }));
        }

        @Override View build() {
            ScrollView[] s = new ScrollView[1];
            col = page(s);
            measure(a, col);
            col.addView(header(T.t("Settings"), title(id)));
            a.settingsFocus(id);
            final SharedPreferences sp = Prefs.get(a);
            final boolean second = a.dual || Screens.secondDisplay(a);
            ArrayList<View> rare = new ArrayList<>();
            switch (id) {
                case PICTURE: {
                    final String[] levels = {Graphics.AUTO, Graphics.LOW, Graphics.MEDIUM, Graphics.HIGH};
                    int at = 0;
                    for (int i = 0; i < levels.length; i++) if (levels[i].equals(Graphics.chosen(a))) at = i;
                    add(Kit.choice(a.ui, T.t("Quality"), T.t("Lower runs smoother. Auto picks for this device: ") + Graphics.name(Graphics.recommended(a)),
                            new String[]{T.t("Auto"), T.t("Low"), T.t("Medium"), T.t("High")}, at,
                            i -> { sp.edit().putString(Prefs.GRAPHICS, levels[i]).apply(); a.refresh(); }));
                    add(Kit.row(a.ui, null, T.t("Graphics driver"), T.t("Picture broken, or a game closes? Try another"), Drivers.label(a), v -> a.go(new DriverPage(a))));
                    add(Kit.toggle(a.ui, T.t("Cinematic motion blur"), T.t("The games' own blur in cutscenes, never while you play. Used from the next start"), Prefs.CINEMATIC_BLUR, false, () -> a.settingsFocus(id)));
                    final String[] fits = {"fit", "zoom", "stretch"};
                    int fat = 0;
                    for (int i = 0; i < fits.length; i++) if (fits[i].equals(Prefs.screenFit(a))) fat = i;
                    add(Kit.choice(a.ui, T.t("Screen fit"), T.t("For screens wider or taller than the games' 16:9. Fit shows the whole picture with bars, Zoom fills more and trims the edges, Stretch fills the screen. Used from the next start"),
                            new String[]{T.t("Fit"), T.t("Zoom"), T.t("Stretch")}, fat,
                            i -> { sp.edit().putString(Prefs.SCREEN_FIT, fits[i]).apply(); a.refresh(); }));
                    add(Kit.row(a.ui, null, T.t("Resolution"), T.t("Every game draws at its own 720p, as on the console"), T.t("Native"), null));
                    // 40 and 60 fps are chosen on each game's own Details page now (owner, 2026-12-24: here it was "really
                    // out of the way"). This row stays for whoever looks here first, and takes them there.
                    final Games.Game frameGame = a.selected;
                    if (frameGame != null && org.emergencenative.host.FrameRate.requested(frameGame.id, "40") == 40)
                        add(Kit.row(a.ui, null, frameGame.title + " · " + T.t("Frame rate"), T.t("Chosen on each game's Details page, under Game settings"),
                                FrameRates.chosen(a, frameGame.id) + " fps", v -> a.go(new Screens.GameOptions(a, frameGame))));
                    rare.add(Kit.row(a.ui, null, T.t("Clear shader cache"), T.t("For every game: the next start of each prepares its shaders again"), null, v -> Screens.clearShadersDialog(a, null)));
                    break;
                }
                case SOUND:
                    toggle(T.t("Menu music"), Music.COLLECTION + T.t(", kept quiet. Y on a controller switches it from anywhere"), Prefs.MENU_MUSIC, true, a::musicChanged);
                    add(Screens.volumeRow(a));
                    toggle(T.t("Interface sounds"), T.t("Soft sounds for moving, selecting and going back with a controller"), Prefs.UI_SOUNDS, true,
                            () -> { if (sp.getBoolean(Prefs.UI_SOUNDS, true)) UiFeedback.preview(a); });
                    toggle(T.t("Controller rumble"), T.t("A light rumble as you move and select in the menus"), Prefs.UI_RUMBLE, true,
                            () -> { if (sp.getBoolean(Prefs.UI_RUMBLE, true)) UiFeedback.preview(a); });
                    break;
                case LOOK: {
                    int at = sp.getBoolean(Prefs.REDUCE_MOTION, false) ? 2 : sp.getBoolean(Prefs.SIMPLE_ART, false) ? 1 : 0;
                    add(Kit.choice(a.ui, T.t("Effects"), T.t("Full: embers, dust and film grain. Simple: fewer of them. Still: no motion at all"),
                            new String[]{T.t("Full"), T.t("Simple"), T.t("Still")}, at, i -> {
                                sp.edit().putBoolean(Prefs.SIMPLE_ART, i >= 1).putBoolean(Prefs.REDUCE_MOTION, i == 2).apply();
                                Ui.init(a.ui); MainActivity.reopen = LOOK; a.recreate();
                            }));
                    add(Kit.choice(a.ui, T.t("Interface size"), T.t("How large the launcher's cards, menus and words are. Auto fits tablets and large screens by itself"),
                            new String[]{T.t("Auto"), "100%", "120%", "140%", "160%", "180%"}, Math.max(0, Math.min(5, sp.getInt(Prefs.INTERFACE_SIZE, 0))), i -> {
                                if (i == sp.getInt(Prefs.INTERFACE_SIZE, 0)) return;
                                sp.edit().putInt(Prefs.INTERFACE_SIZE, i).apply();
                                MainActivity.reopen = LOOK;
                                a.recreate();   // the size is set as the window is built
                            }));
                    add(Kit.row(a.ui, null, T.t("Animation"), T.t("How smoothly the menus move. Lower is easier on the battery"), Ui.fps + " fps", v -> Screens.rateDialog(a)));
                    toggle(T.t("Game artwork from IGDB"), T.t("One picture per game is downloaded once from IGDB.com and kept on this device. Off: the art from your own game files."),
                            Prefs.ONLINE_ART, true, () -> a.onlineArtChanged());
                    if (!OnlineArt.sgdbKey(a).isEmpty() || OnlineArt.needsKey(a))
                        rare.add(Kit.row(a.ui, null, T.t("SteamGridDB key"), T.t("Used only when IGDB cannot provide a picture"),
                                OnlineArt.sgdbKey(a).isEmpty() ? T.t("Not set") : T.t("Set"), v -> a.askSteamGridKey()));
                    rare.add(Kit.row(a.ui, null, T.t("Artwork for other launchers"), T.t("hero.png, icon.png and logo.png, in Pictures > ") + BrandKit.FOLDER, null, v -> Screens.brandKit(a)));
                    break;
                }
                case PLAYING:
                    if (org.emergencenative.host.TouchConfig.screen(a))
                        add(Kit.row(a.ui, null, T.t("Touch controls"), T.t("Play with the screen: layout, opacity and sensitivity"), null, v -> TouchSettings.show(a)));
                    // Bot teammates in Horde, per game, for the games whose library can do it (owner, 2026-12-23).
                    if (a.selected != null && org.emergencenative.host.GameHostActivity.HORDE_BOTS.containsKey(a.selected.id))
                        add(Kit.toggle(a.ui, a.selected.title + " \u00b7 " + T.t("Horde bot teammates"),
                                T.t("Fills your Horde squad to five with the game's own bots, on your team. They fight, and the wave goes on while any of them lives. Used from the next start"),
                                Prefs.HORDE_BOTS + a.selected.id, false, null));
                    add(Kit.choice(a.ui, T.t("Overlay side"), T.t("Where the in-game overlay swings in from"), new String[]{T.t("Left"), T.t("Right")},
                            sp.getBoolean(Prefs.OVERLAY_RIGHT, false) ? 1 : 0, i -> { sp.edit().putBoolean(Prefs.OVERLAY_RIGHT, i == 1).apply(); a.refresh(); }));
                    // Gyro aim: only where there is a gyroscope; off until the player turns it on.
                    if (org.libsdl.app.GyroAim.available(a)) {
                        final String[] modes = {"off", "aim", "always"};
                        int gm = java.util.Arrays.asList(modes).indexOf(Prefs.gyroAim(a));
                        add(Kit.choice(a.ui, T.t("Gyro aim"), T.t("Turn the device to aim, on top of the right stick. While aiming: only while you aim down the sights (left trigger held). Also in the overlay during play"),
                                new String[]{T.t("Off"), T.t("While aiming"), T.t("Always")}, Math.max(0, gm),
                                i -> { sp.edit().putString(Prefs.GYRO_AIM, modes[i]).apply(); a.refresh(); }));
                        if (!"off".equals(Prefs.gyroAim(a))) {
                            final String[] sens = {"low", "medium", "high"};
                            int gs = java.util.Arrays.asList(sens).indexOf(sp.getString(Prefs.GYRO_SENS, "medium"));
                            add(Kit.choice(a.ui, T.t("Gyro sensitivity"), T.t("How far the camera turns for each turn of the device"),
                                    new String[]{T.t("Low"), T.t("Medium"), T.t("High")}, Math.max(0, gs),
                                    i -> { sp.edit().putString(Prefs.GYRO_SENS, sens[i]).remove(Prefs.GYRO_LEVEL).apply(); a.refresh(); }));
                        }
                    }
                    rare.add(Kit.toggle(a.ui, T.t("Split-screen with a second controller"), T.t("Co-op and local Versus in Gears of War 1. Connect both controllers, then start the game. Turn it off to play alone"),
                            Prefs.SPLIT_PADS, false, null));
                    if (second) {
                        add(Kit.choice(a.ui, T.t("Lower screen"), T.t("What the second screen does during a game"), new String[]{T.t("Dims"), T.t("Goes black")},
                                sp.getBoolean(Prefs.LOWER_BLACK, false) ? 1 : 0, i -> { sp.edit().putBoolean(Prefs.LOWER_BLACK, i == 1).apply(); a.refresh(); }));
                        toggle(T.t("Always show session controls"), T.t("Keep Return, Controller and End session visible"), Prefs.LOWER_ALWAYS_CONTROLS, false, null);
                    }
                    add(Kit.row(a.ui, null, T.t("Buttons"), ButtonsPage.line(a), null, v -> a.go(new ButtonsPage(a))));
                    add(Kit.row(a.ui, null, T.t("Quick keys"), QuickKeysPage.line(a), null, v -> a.go(new QuickKeysPage(a))));
                    perfRow(sp);
                    rare.add(Kit.row(a.ui, null, T.t("Preview the in-game overlay"), T.t("Swings in over a game on the Home button or Back"), null, v -> Screens.previewOverlay(a, a.selected)));
                    rare.add(Kit.row(a.ui, null, T.t("Preview an achievement unlock"), T.t("The card and its sound, as they appear when you earn one"), null, v -> a.previewUnlock()));
                    rare.add(Kit.row(a.ui, null, T.t("Preview an install"), T.t("A pretend install. Nothing is read or copied"), null, v -> a.previewInstall(a.selected)));
                    if (second) rare.add(Kit.row(a.ui, null, T.t("Preview the lower screen"), T.t("Shows on the second display when there is one"), null, v -> Screens.previewLower(a, a.selected, false)));
                    rare.add(Kit.row(a.ui, null, T.t("Start a game from another launcher"), T.t("Home-screen icons, and the setting for ES-DE, Daijisho or Beacon"), null, v -> Screens.otherLaunchers(a)));
                    break;
                case PLAYER: {
                    final String who = Prefs.cleanName(sp.getString(Prefs.PLAYER_NAME, ""));
                    add(Kit.row(a.ui, Art.PERSON, T.t("Player name"), T.t("Your name in every game's profile and menus"), who.isEmpty() ? T.t("Not set") : who, v -> a.askName()));
                    View lang = Kit.row(a.ui, null, T.t("Language"), T.t("Emergence Native, and the text in every game that has this language"),
                            Games.languageLabel(a), v -> Screens.languageDialog(a));
                    lang.setTag("tour:language");
                    add(lang);
                    boolean count = sp.getBoolean(Prefs.USAGE_COUNT, true), perf = sp.getBoolean(Prefs.PERF_REPORTS, true);
                    add(Kit.choice(a.ui, T.t("Help improve the ports"), T.t("Anonymous. Everything: a player count, and after you play frame rates, slow moments and your chip. Count only: the player count. No account, no saves, no names."),
                            new String[]{T.t("Everything"), T.t("Count only"), T.t("Nothing")}, count && perf ? 0 : count ? 1 : 2, i -> {
                                sp.edit().putBoolean(Prefs.USAGE_COUNT, i <= 1).putBoolean(Prefs.PERF_REPORTS, i == 0).apply();
                                if (i != 0) a.reports.dropSessions();
                                a.refresh();
                            }));
                    rare.add(Kit.row(a.ui, null, T.t("Show a performance report"), T.t("Exactly what would be sent for your last session of the selected game"), null, v -> Screens.perfPreview(a)));
                    rare.add(Kit.row(a.ui, null, T.t("Crash reports"), T.t("You are asked every time. Nothing is sent without Send."), T.t("Ask"), v -> Screens.crashDialog(a, a.selected)));
                    break;
                }
                default: {
                    int waiting = Packs.waiting(a);
                    add(Kit.row(a.ui, null, T.t("Troubleshoot"), T.t("Broken picture, a game closing, slow play: pick one and get a fix"), null, v -> a.go(new FixPage(a))));
                    add(Kit.row(a.ui, null, T.t("Rate and share ideas"), T.t("Three quick ratings and what you would want next"), null, v -> Feedback.open(a, false)));
                    add(Kit.row(a.ui, null, T.t("Report a problem"), T.t("Tell us what went wrong. Your note goes with the logs and device details we need to fix it"), null, v -> PlayerReport.open(a, a.selected.id)));
                    View upd = Kit.row(a.ui, null, T.t("Updates"), T.t("Updates for Emergence Native, game code, the engine and the graphics driver"),
                            waiting == 0 ? T.t("Up to date") : waiting + " " + T.t("ready"), v -> a.go(new UpdatesScreen(a)));
                    upd.setTag("tour:updates");
                    add(upd);
                    add(Kit.toggle(a.ui, T.t("Automatic downloads"), T.t("Game code, the engine, drivers and Emergence Native itself update on their own, never during a game. Off: they wait for you here"),
                            Prefs.AUTO_DOWNLOADS, true, () -> {
                                if (Prefs.get(a).getBoolean(Prefs.AUTO_DOWNLOADS, true)) { Prefs.get(a).edit().putBoolean(Prefs.UPDATE_NEVER_ASK, false).apply(); AutoPacks.kick(a); }
                            }));
                    add(Kit.row(a.ui, null, T.t("Saves and backups"), T.t("Bring saves in, take them out, choose a backup folder"), null, v -> a.go(new SavesScreen(a))));
                    rare.add(Kit.row(a.ui, null, T.t("Quick start"), T.t("Welcome to Delta: a short tour of your library and game setup"), null, v -> a.startTour()));
                    rare.add(Kit.row(a.ui, null, "Emergence Native", T.t("A home for native Android ports of four games you already own"), a.version(), null));
                    rare.add(Kit.row(a.ui, null, T.t("Licences and credits"), T.t("GPL-3.0. Built on the rexglue SDK."), null,
                            v -> Screens.info(a, T.t("Licences and credits"), T.t("Emergence Native is free software under the GNU General Public License v3. It is built on the rexglue static recompilation SDK and Mesa's Turnip driver. It is an independent project and is not affiliated with or endorsed by the games' publisher. No game files are included."))));
                }
            }
            if (rare.size() == 1) Kit.add(col, rare.get(0), -1, -2, 7);   // nothing to fold away
            else if (!rare.isEmpty()) {
                final boolean open = UNFOLDED.contains(id);
                TextView fold = Ui.medium(a.ui, (open ? T.t("Hide the rarely needed settings") : rare.size() + " " + T.t("rarely needed settings")) + (open ? "" : "  ›"), 14.5f, Ui.MUTED);
                fold.setBackground(new Plate(Plate.GHOST));
                fold.setGravity(Gravity.CENTER_VERTICAL);
                fold.setPadding(Ui.dp(16), Ui.dp(8), Ui.dp(16), Ui.dp(8));
                fold.setMinHeight(Ui.dp(46));
                Kit.pressable(fold);
                fold.setOnClickListener(v -> { if (open) UNFOLDED.remove(id); else UNFOLDED.add(id); a.refresh(); });
                Kit.add(col, fold, -1, -2, 10);
                if (open) for (View v : rare) Kit.add(col, v, -1, -2, 7);
            }
            focus = first;
            Ui.stagger(col, 30);
            return s[0];
        }
    }

    // ---- Drivers ----

    private static boolean otherChips;

    /** Every driver choice on one page, with the ones to download right there (owner: "make it really easy"). */
    static final class DriverPage extends Screens.Screen {
        /** Why the player was sent here from Troubleshoot, said at the top of the page; null when they came by themselves. */
        private final String hint;
        DriverPage(MainActivity a) { this(a, null); }
        DriverPage(MainActivity a, String hint) { super(a); this.hint = hint; }
        @Override Screens.Screen fresh() { return new DriverPage(a, hint); }
        @Override void scene(BreachView b) { b.scene(0.97f, 1.1f, 130, 0.5f, 0f, Art.TALONS, Ui.BLOOD); }

        private void choose(String d) {
            Prefs.get(a).edit().putString(Prefs.DRIVER, d).apply();
            a.refresh();
        }

        private View offer(final Drivers.Offer f, boolean have) {
            return offer(f, have, (f.author.isEmpty() ? "" : f.author + "  ·  ") + Math.max(1, Math.round(f.size / 1048576f)) + " MB" + (f.notes.isEmpty() ? "" : "  ·  " + f.notes));
        }

        /**
         * The driver the list recommends for this chip, or our own experimental build: its mark over its name, and
         * under it who made it. For our build that line also names whose work it is built from.
         */
        private View marked(final Drivers.Offer f, boolean mine) {
            String sub = Drivers.credit(f) + "  ·  " + (mine ? T.t("Downloaded") : Math.max(1, Math.round(f.size / 1048576f)) + " MB")
                    + (f.ours || f.notes.isEmpty() ? "" : "  ·  " + f.notes);
            LinearLayout row = mine ? Kit.row(a.ui, null, f.name + (f.version.isEmpty() ? "" : " " + f.version), sub,
                    Drivers.CUSTOM.equals(Drivers.effective(a)) ? T.t("In use") : T.t("Use"), v -> choose(Drivers.CUSTOM)) : (LinearLayout) offer(f, false, sub);
            if (f.recommended || f.experimental) {
                TextView mark = f.recommended ? Kit.chip(a.ui, T.t("Recommended"), Ui.OK) : Kit.chip(a.ui, T.t("Experimental"), Ui.WARN);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.bottomMargin = Ui.dp(5);
                ((LinearLayout) row.getChildAt(0)).addView(mark, 0, lp);
            }
            return row;
        }

        private View offer(final Drivers.Offer f, boolean have, String sub) {
            final LinearLayout[] row = new LinearLayout[1];
            row[0] = Kit.row(a.ui, null, f.name + (f.version.isEmpty() ? "" : " " + f.version), sub, have ? T.t("In use") : T.t("Download"), v -> {
                if (Screens.gettingDriver) return;
                Screens.gettingDriver = true;
                final TextView value = row[0].getChildAt(1) instanceof TextView ? (TextView) row[0].getChildAt(1) : null;
                if (value != null) value.setText(T.t("Downloading"));
                new Thread(() -> {
                    final String err = Drivers.download(a, f, (done, total) -> a.runOnUiThread(() -> {
                        if (value != null && total > 0) value.setText(Math.min(99, done * 100 / total) + "%");
                    }));
                    a.runOnUiThread(() -> {
                        Screens.gettingDriver = false;
                        if (a.isFinishing()) return;
                        Screens.driverGot(a, f, err);
                    });
                }, "driver-download").start();
            });
            return row[0];
        }

        @Override View build() {
            ScrollView[] s = new ScrollView[1];
            LinearLayout col = page(s);
            measure(a, col);
            col.addView(header(T.t("Settings"), T.t("Graphics driver")));
            a.settingsFocus(DRIVERS);
            final String now = Drivers.chosen(a), inUse = T.t("In use");
            if (hint != null) {
                TextView why = Ui.medium(a.ui, hint, 14.5f, Ui.TEXT);
                why.setBackground(new Plate(Plate.DANGER));
                why.setPadding(Ui.dp(16), Ui.dp(10), Ui.dp(14), Ui.dp(11));
                Kit.add(col, why, -1, -2, 12);
            }
            Kit.add(col, Ui.text(a.ui, T.t("Your chip: ") + chip(a) + ".  " + T.t("Used from the next game start. Picture broken, or a game closes? Try another."), 14, Ui.MUTED), -1, -2, hint != null ? 8 : 12);
            View first = null, top = null;
            final String have = Drivers.hasCustom(a) ? Drivers.customOffer(a) : "";
            // First on the page: the driver the list recommends for this chip, then our own experimental build for it.
            // The three standing choices follow, so this device's own stays one press away.
            final Drivers.Offer pick = Drivers.recommendedOffer(a);
            final java.util.List<Drivers.Offer> offers = Drivers.offers(a);
            final java.util.HashSet<String> shown = new java.util.HashSet<>();
            for (int pass = 0; pass < 2; pass++) for (Drivers.Offer f : offers) {
                boolean picked = pick != null && f.id.equals(pick.id);
                if (pass == 0 ? !picked : picked || !f.fits(a) || !(f.ours || f.experimental)) continue;
                View o = marked(f, f.id.equals(have));
                Kit.add(col, o, -1, -2, shown.isEmpty() ? 10 : 7);
                shown.add(f.id);
                if (f.id.equals(have) && Drivers.CUSTOM.equals(now)) top = o;
            }
            View r = Kit.row(a.ui, null, T.t("Recommended"), T.t("Picks for this device: ") + Drivers.name(a, Drivers.recommended(a)), Drivers.AUTO.equals(now) ? inUse : null, v -> choose(Drivers.AUTO));
            Kit.add(col, r, -1, -2, 10);
            first = r;
            if (Drivers.nexusFits(a)) {
            r = Kit.row(a.ui, null, "Nexus", T.t("by OxideShift  \u00b7  for Adreno 6xx and 7xx  \u00b7  tuned for these games; some fixes need it"), Drivers.EMERGENCE.equals(now) ? inUse : null, v -> choose(Drivers.EMERGENCE));
            Kit.add(col, r, -1, -2, 7);
            if (Drivers.EMERGENCE.equals(now)) first = r;
            }
            // "Best on Adreno 8xx" is not said where the list recommends another driver for this chip.
            r = Kit.row(a.ui, null, T.t("This device's own"), pick != null || !Drivers.nexusFits(a) ? T.t("The driver built into your device") : T.t("The driver built into your device; best on Adreno 8xx"), Drivers.DEVICE.equals(now) ? inUse : null, v -> choose(Drivers.DEVICE));
            Kit.add(col, r, -1, -2, 7);
            if (Drivers.DEVICE.equals(now)) first = r;
            if (Drivers.hasCustom(a) && have.isEmpty()) {
                r = Kit.row(a.ui, null, Drivers.customName(a).isEmpty() ? T.t("Your driver") : Drivers.customName(a), T.t("The driver you added"), Drivers.CUSTOM.equals(now) ? inUse : null, v -> choose(Drivers.CUSTOM));
                Kit.add(col, r, -1, -2, 7);
                if (Drivers.CUSTOM.equals(now)) first = r;
            }

            boolean headed = false;
            int others = 0;
            for (Drivers.Offer f : offers) {
                if (shown.contains(f.id)) continue;
                boolean fits = f.fits(a), mine = f.id.equals(have);
                if (!fits && !mine) { others++; continue; }
                if (!headed) { Kit.add(col, Ui.eyebrow(a.ui, shown.isEmpty() ? T.t("Made for your chip") : T.t("Other drivers for your chip"), Ui.ACCENT_TEXT), -2, -2, 18); headed = true; }
                View o = mine ? Kit.row(a.ui, null, f.name, T.t("Downloaded") + (f.author.isEmpty() ? "" : "  ·  " + f.author), Drivers.CUSTOM.equals(now) ? inUse : T.t("Use"), v -> choose(Drivers.CUSTOM)) : offer(f, false);
                Kit.add(col, o, -1, -2, 7);
                if (mine && Drivers.CUSTOM.equals(now)) first = o;
            }
            if (others > 0) {
                TextView fold = Ui.medium(a.ui, otherChips ? T.t("Hide the drivers for other chips") : others + " " + T.t("for other chips") + "  ›", 14.5f, Ui.MUTED);
                fold.setBackground(new Plate(Plate.GHOST));
                fold.setGravity(Gravity.CENTER_VERTICAL);
                fold.setPadding(Ui.dp(16), Ui.dp(8), Ui.dp(16), Ui.dp(8));
                fold.setMinHeight(Ui.dp(46));
                Kit.pressable(fold);
                fold.setOnClickListener(v -> { otherChips = !otherChips; a.refresh(); });
                Kit.add(col, fold, -1, -2, 10);
                if (otherChips) for (Drivers.Offer f : offers) if (!f.fits(a) && !f.id.equals(have)) Kit.add(col, offer(f, false), -1, -2, 7);
            }
            Kit.add(col, Kit.row(a.ui, null, Drivers.hasCustom(a) ? T.t("Replace with a zip of your own") : T.t("Add a zip of your own"), T.t("A driver zip made for Android emulators"), null, v ->
                    a.pickFile(uri -> new Thread(() -> {
                        final String err = Drivers.add(a, uri);
                        a.runOnUiThread(() -> {
                            android.widget.Toast.makeText(a, err == null ? T.t("Driver added and chosen. It is used from the next game start.") : err, android.widget.Toast.LENGTH_LONG).show();
                            a.refresh();
                        });
                    }, "driver-add").start())), -1, -2, 16);
            if (Drivers.hasCustom(a))
                Kit.add(col, Kit.row(a.ui, null, T.t("Remove the added driver"), T.t("Back to Recommended"), null, v -> { Drivers.removeCustom(a); a.refresh(); }), -1, -2, 7);
            focus = top != null ? top : first;
            Ui.stagger(col, 30);
            return s[0];
        }
    }

    // ---- Fix a problem ----

    /** Three plain problems, each with one thing to try. Nothing changes until the player presses the button. */
    static final class FixPage extends Screens.Screen {
        FixPage(MainActivity a) { super(a); }
        @Override Screens.Screen fresh() { return new FixPage(a); }
        @Override void scene(BreachView b) { b.scene(0.97f, 1.1f, 130, 0.5f, 0f, Art.TALONS, Ui.BLOOD); }

        @Override View build() {
            ScrollView[] s = new ScrollView[1];
            LinearLayout col = page(s);
            col.addView(header(T.t("Settings"), T.t("Troubleshoot")));
            a.settingsFocus(HELP);
            Kit.add(col, Ui.text(a.ui, T.t("What is going wrong? Pick one. Nothing changes until you say so."), 14, Ui.MUTED), -1, -2, 12);
            LinearLayout row = new LinearLayout(a.ui);
            row.setClipChildren(false);
            row.setOrientation(a.wide || a.dual ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            String[] ids = {FIX_PICTURE, FIX_CLOSES, FIX_SLOW};
            View first = null;
            for (int i = 0; i < ids.length; i++) {
                final String id = ids[i];
                Card card = new Card(a, id, "0" + (i + 1), false);
                card.setMinimumHeight(Ui.dp(150));
                card.setOnClickListener(v -> propose(id));
                LinearLayout.LayoutParams lp = row.getOrientation() == LinearLayout.HORIZONTAL ? new LinearLayout.LayoutParams(0, Ui.dp(170), 1) : new LinearLayout.LayoutParams(-1, Ui.dp(132));
                if (i > 0) { if (row.getOrientation() == LinearLayout.HORIZONTAL) lp.leftMargin = Ui.dp(10); else lp.topMargin = Ui.dp(10); }
                row.addView(card, lp);
                card.sweep(160 + i * 80L);
                if (first == null) first = card;
            }
            Kit.add(col, row, -1, -2, 14);
            Kit.add(col, Kit.row(a.ui, null, T.t("Something else"), T.t("Tell us what went wrong. Your note goes with the logs we need to fix it"), null, v -> PlayerReport.open(a, a.selected.id)), -1, -2, 16);
            focus = first;
            Ui.stagger(col, 30);
            return s[0];
        }

        private void propose(String id) {
            final SharedPreferences sp = Prefs.get(a);
            String title, body, act, other = T.t("Not now");
            Runnable run, otherRun = null;
            if (FIX_PICTURE.equals(id)) {
                // One cause, one place to fix it: straight to the drivers, with why at the top of that page.
                a.go(new DriverPage(a, T.t("A black or broken picture is nearly always the driver. Pick another one below, then start the game again.")));
                return;
            } else if (FIX_CLOSES.equals(id)) {
                title = T.t("When does it close?");
                body = T.t("As it starts: that is often the graphics driver, so try another one.") + "\n\n" + T.t("Later, while you play: send us a report. It carries the logs we need to find it.");
                act = T.t("Try another driver");
                run = () -> a.go(new DriverPage(a, T.t("A game that closes as it starts is often the driver. Pick another one below, then start the game again.")));
                other = T.t("Send a report");
                otherRun = () -> PlayerReport.open(a, a.selected.id);
            } else {
                final String level = Graphics.effective(a);
                final String lower = Graphics.HIGH.equals(level) ? Graphics.MEDIUM : Graphics.LOW;
                if (Graphics.LOW.equals(level)) {
                    title = T.t("Quality is already at Low");
                    body = T.t("There is no lower step. Close other apps, let the device cool, and send us a performance report from Help so we can see where it slows.");
                    act = T.t("Report it");
                    run = () -> PlayerReport.open(a, a.selected.id);
                } else {
                    title = T.t("Lower the quality one step");
                    body = T.t("Now: ") + Graphics.name(level) + ". " + T.t("This sets ") + Graphics.name(lower) + T.t(" for the next game start. Picture > Quality puts it back whenever you like.");
                    act = T.t("Set ") + Graphics.name(lower);
                    run = () -> { sp.edit().putString(Prefs.GRAPHICS, lower).apply(); android.widget.Toast.makeText(a, T.t("Quality: ") + Graphics.name(lower) + ". " + T.t("Used from the next game start."), android.widget.Toast.LENGTH_LONG).show(); a.refresh(); };
                }
            }
            LinearLayout p = Screens.panel(a, title(id), title, body);
            LinearLayout foot = new LinearLayout(a.ui);
            foot.setGravity(Gravity.END);
            final Runnable go = run, alt = otherRun;
            View no = Kit.button(a.ui, other, Plate.SECONDARY, v -> { a.closeDialog(); if (alt != null) alt.run(); });
            View yes = Kit.button(a.ui, act, Plate.PRIMARY, v -> { a.closeDialog(); go.run(); });
            foot.addView(no);
            foot.addView(yes);
            Ui.margins(yes, 12, 0, 0, 0);
            Kit.add(p, foot, -1, -2, 20);
            a.dialog(p, yes);
        }
    }
}
