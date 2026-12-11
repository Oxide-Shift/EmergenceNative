// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.TextView;

/** Design tokens ("The Breach": blackened iron, old bone, blood red) and small view helpers. */
final class Ui {
    static final int BG = 0xFF100E0E, SURFACE = 0xFF201B1A, RAISED = 0xFF302725, DIVIDER = 0xFF65554E;
    static final int TEXT = 0xFFF3E9D8, SECOND = 0xFFC9BDB0, MUTED = 0xFFB4A395;
    static final int BLOOD = 0xFFA52630, BLOOD_DARK = 0xFF851C26, BLOOD_HOT = 0xFFE0353F, CLOT = 0xFF592027;
    static final int EMBER = 0xFFFFB36B, ACCENT_TEXT = 0xFFFF9192, SELECTED = 0xFF3A1D1F;
    static final int OK = 0xFF8ED6A4, WARN = 0xFFF3C77C, ERR = 0xFFFF929A, INFO = 0xFF91C7F0;

    /** The display face: CGF Locust Resistance (Chris Garrett, free font) from assets, else condensed bold. */
    static Typeface DISPLAY = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    static boolean locust;
    static final Typeface BODY = Typeface.create("sans-serif", Typeface.NORMAL);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface MONO = Typeface.create("monospace", Typeface.NORMAL);

    /** Fast start, long settle: things arrive with weight and stop without bounce. */
    static final Interpolator OUT = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    static final Interpolator IN = new PathInterpolator(0.5f, 0f, 0.9f, 0.4f);
    static final Interpolator INOUT = new PathInterpolator(0.65f, 0f, 0.35f, 1f);

    private static float density = 2f;
    private static boolean still;
    /** The system's battery saver is on: ambient motion slows further and the lightest art is used. */
    static boolean saver;
    /**
     * Frames a second for everything the launcher draws itself (the player's choice in Settings, "Animation"; battery
     * saver caps it at 15). 60 by default: menus are meant to feel instant and glassy (owner, 2026-12-06). 30 and 15
     * are there for anyone who would rather save battery than have the motion.
     */
    static int fps = 60;
    /** When the player last pressed or touched anything (uptime, ms). Left alone for a while, the background rests. */
    static long lastInput = android.os.SystemClock.uptimeMillis();

    /** Preview aid: behave as if a controller were attached. */
    static boolean padForced;

    /** Whether a game controller is attached (a handheld's own counts): the screens then name its buttons. */
    static boolean pad() {
        if (padForced) return true;
        try {
            for (int id : android.view.InputDevice.getDeviceIds()) {
                android.view.InputDevice d = android.view.InputDevice.getDevice(id);
                if (d != null && !d.isVirtual() && (d.getSources() & android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD) return true;
            }
        } catch (RuntimeException ignored) {}
        return false;
    }
    /** Frames a second for ambient motion right now: the chosen rate, less on battery saver, least when nobody is there. */
    static int ambient() {
        int rate = saver ? Math.min(15, fps) : fps;
        long idle = android.os.SystemClock.uptimeMillis() - lastInput;
        // Nobody has touched it for three minutes: stop drawing the background altogether until they do.
        return idle > 180000 ? 0 : idle > 45000 ? Math.min(rate, 15) : rate;
    }

    static void init(Context c) {
        density = c.getResources().getDisplayMetrics().density;
        if (!locust) try { DISPLAY = Typeface.createFromAsset(c.getAssets(), "locust.ttf"); locust = true; } catch (RuntimeException ignored) {}
        Art.loadDeviceArt(c);
        float scale = Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        android.os.PowerManager pm = c.getSystemService(android.os.PowerManager.class);
        saver = pm != null && pm.isPowerSaveMode();
        fps = Prefs.get(c).getInt(Prefs.ANIM_FPS, 60);
        if (fps != 15 && fps != 30 && fps != 120) fps = 60;
        still = scale == 0f || Prefs.get(c).getBoolean(Prefs.REDUCE_MOTION, false);
    }

    /** True when the system or the player asked for no motion: art is drawn once, transitions are instant. */
    static boolean still() { return still; }

    /** Asks for v's next frame at the chosen rate: on the display's own beat at 60 and up, otherwise spaced out. */
    static void nextFrame(View v) { nextFrame(v, fps); }
    static void nextFrame(View v, int rate) {
        if (saver) rate = Math.min(15, rate);
        if (rate >= 60) v.postInvalidateOnAnimation(); else v.postInvalidateDelayed(1000 / Math.max(15, rate));
    }
    static int dp(float v) { return Math.round(v * density); }
    static float dpf(float v) { return v * density; }
    static long ms(long v) { return still ? 0 : v; }

    static int alpha(int color, float a) {
        return (Math.round(Math.max(0f, Math.min(1f, a)) * (color >>> 24)) << 24) | (color & 0xFFFFFF);
    }

    static int mix(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int aa = a >>> 24, ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255;
        int ba = b >>> 24, br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
        return Math.round(aa + (ba - aa) * t) << 24 | Math.round(ar + (br - ar) * t) << 16
                | Math.round(ag + (bg - ag) * t) << 8 | Math.round(ab + (bb - ab) * t);
    }

    static TextView text(Context c, CharSequence s, float sp, int color) {
        TextView v = new TextView(c);
        v.setText(s);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        v.setTypeface(BODY);
        v.setIncludeFontPadding(false);
        v.setLineSpacing(0, 1.18f);
        return v;
    }

    static TextView medium(Context c, CharSequence s, float sp, int color) {
        TextView v = text(c, s, sp, color);
        v.setTypeface(MEDIUM);
        return v;
    }

    /** Punctuation the Locust face has no drawing for (it leaves a gap): set in the plain face inside display text. */
    static boolean plain(char ch) {
        // Also characters it draws as something else: its '!' looks like a '1' ("Free Baird!" read "FREEBAIRD1",
        // owner, 2026-12-10); ':', '/' and '-' were found missing earlier.
        return locust && (ch == '!' || ch == ':' || ch == '/' || ch == '-' || ch == '&' || ch == '"' || ch == '(' || ch == ')' || ch == '.' || ch == ',' || ch == '…' || ch == '\'' || ch == '’' || ch == '¡' || ch == '¿' || ch == '«' || ch == '»'
                || ch == '—' || ch == '–' || ch == '“' || ch == '”' || ch == '„' || ch == ' ');
    }

    // ---- Accents for the Locust face ----
    // The face has the bare Latin letters only. An accented letter is drawn as its bare letter in the face
    // with the mark painted on by hand, blocky like the face itself, so Spanish, Portuguese, French and
    // Polish headings keep the look instead of falling back to a plain face.

    private static final String MARKS = "̧̨́̀̂̃̈̇";   // acute grave circumflex tilde diaeresis dot cedilla ogonek

    /** The bare letter and the mark of an accented letter this face can be given ("É" is 'E' and acute), or null. */
    static char[] accented(char ch) {
        if (ch == 'Ł') return new char[]{'L', '/'};
        if (ch == 'ł') return new char[]{'l', '/'};
        if (ch < 0xC0 || ch > 0x17F) return null;
        String d = java.text.Normalizer.normalize(String.valueOf(ch), java.text.Normalizer.Form.NFD);
        if (d.length() != 2 || MARKS.indexOf(d.charAt(1)) < 0) return null;
        char base = d.charAt(0);
        return (base >= 'A' && base <= 'Z') || (base >= 'a' && base <= 'z') ? new char[]{base, d.charAt(1)} : null;
    }

    /** True when the Locust face can show this text once accents are painted on: Latin letters, with or without marks. */
    static boolean locustCan(CharSequence t) {
        if (!locust) return false;
        for (int i = 0; i < t.length(); i++) { char ch = t.charAt(i); if (ch >= 0x80 && !plain(ch) && accented(ch) == null) return false; }
        return true;
    }

    /** One accented letter: the bare letter in the Locust face and its mark painted over or under it. */
    private static final class Accent extends android.text.style.ReplacementSpan {
        private final String base;
        private final char mark;
        private final android.graphics.Path path = new android.graphics.Path();
        private final android.graphics.Rect box = new android.graphics.Rect();
        Accent(char base, char mark) { this.base = String.valueOf(base); this.mark = mark; }

        @Override public int getSize(android.graphics.Paint p, CharSequence text, int start, int end, android.graphics.Paint.FontMetricsInt fm) {
            if (fm != null) {
                android.graphics.Paint.FontMetricsInt own = p.getFontMetricsInt();
                p.getTextBounds("H", 0, 1, box);
                // Room above the capitals for the mark, so a single line does not cut it off.
                int need = -(int) Math.ceil(box.height() * 1.42f);
                fm.ascent = Math.min(own.ascent, need); fm.top = Math.min(own.top, need);
                fm.descent = own.descent; fm.bottom = own.bottom; fm.leading = own.leading;
            }
            return Math.round(p.measureText(base));
        }

        @Override public void draw(android.graphics.Canvas c, CharSequence text, int start, int end, float x, int top, int y, int bottom, android.graphics.Paint p) {
            c.drawText(base, x, y, p);
            drawMark(c, mark, x, y, p.measureText(base), p, path, box);
        }
    }

    /** Paints one accent over or under a letter already drawn at x, y (its baseline) and w wide. */
    static void drawMark(android.graphics.Canvas c, char mark, float x, float y, float w, android.graphics.Paint p,
                         android.graphics.Path path, android.graphics.Rect box) {
        {
            p.getTextBounds("H", 0, 1, box);
            float h = box.height(), cx = x + w / 2f, s = h * 0.15f, up = y - h - h * 0.11f;
            android.graphics.Paint.Style style = p.getStyle();
            float width = p.getStrokeWidth();
            android.graphics.Paint.Cap cap = p.getStrokeCap();
            p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(s); p.setStrokeCap(android.graphics.Paint.Cap.BUTT);
            path.rewind();
            switch (mark) {
                case '́': path.moveTo(cx - h * 0.10f, up); path.lineTo(cx + h * 0.16f, up - h * 0.24f); break;
                case '̀': path.moveTo(cx + h * 0.10f, up); path.lineTo(cx - h * 0.16f, up - h * 0.24f); break;
                case '̂': path.moveTo(cx - h * 0.22f, up); path.lineTo(cx, up - h * 0.22f); path.lineTo(cx + h * 0.22f, up); break;
                case '̃': path.moveTo(cx - h * 0.26f, up - h * 0.04f); path.lineTo(cx - h * 0.10f, up - h * 0.18f);
                    path.lineTo(cx + h * 0.10f, up - h * 0.04f); path.lineTo(cx + h * 0.26f, up - h * 0.18f); break;
                case '̈': path.moveTo(cx - h * 0.24f, up - s / 2f); path.lineTo(cx - h * 0.24f + s, up - s / 2f);
                    path.moveTo(cx + h * 0.24f - s, up - s / 2f); path.lineTo(cx + h * 0.24f, up - s / 2f); break;
                case '̇': path.moveTo(cx - s / 2f, up - s / 2f); path.lineTo(cx + s / 2f, up - s / 2f); break;
                case '̧': path.moveTo(cx, y); path.lineTo(cx, y + h * 0.14f); path.lineTo(cx - h * 0.16f, y + h * 0.26f); break;
                case '̨': path.moveTo(x + w * 0.72f, y - s / 2f); path.lineTo(x + w * 0.60f, y + h * 0.14f); path.lineTo(x + w * 0.84f, y + h * 0.24f); break;
                default: path.moveTo(x + w * 0.02f, y - h * 0.32f); path.lineTo(x + w * 0.62f, y - h * 0.64f);   // the stroke of Ł
            }
            c.drawPath(path, p);
            p.setStyle(style); p.setStrokeWidth(width); p.setStrokeCap(cap);
        }
    }

    /** Text for the Locust face with its accents painted on and the punctuation it lacks taken from the plain face. */
    static CharSequence locustText(String t) {
        android.text.SpannableString out = null;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            char[] a = ch >= 0x80 ? accented(ch) : null;
            if (a == null && !plain(ch)) continue;
            if (out == null) out = new android.text.SpannableString(t);
            out.setSpan(a != null ? new Accent(a[0], a[1]) : new android.text.style.TypefaceSpan(MEDIUM), i, i + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out == null ? t : out;
    }

    /** The heading face for text the Locust face cannot draw: accented letters and every other alphabet. */
    static final Typeface DISPLAY_PLAIN = Typeface.create("sans-serif-condensed", Typeface.BOLD);

    /**
     * True when the Locust face can draw this text. It has the unaccented Latin letters and digits; one
     * accented letter or a word in another alphabet sends the whole heading to the plain heading face, so a
     * title never mixes two faces inside a word.
     */
    static boolean locustHas(CharSequence t) {
        if (!locust) return false;
        for (int i = 0; i < t.length(); i++) { char ch = t.charAt(i); if (ch >= 0x80 && !plain(ch)) return false; }
        return true;
    }

    /** Width of a line drawn with {@link #drawDisplay}. */
    static float measureDisplay(String s, android.text.TextPaint p) {
        if (p.getTypeface() != DISPLAY) return p.measureText(s);
        if (!locustHas(s)) { p.setTypeface(DISPLAY_PLAIN); float plainWidth = p.measureText(s); p.setTypeface(DISPLAY); return plainWidth; }
        float w = 0;
        Typeface face = p.getTypeface();
        for (int i = 0, j; i < s.length(); i = j) {
            boolean pl = plain(s.charAt(i));
            for (j = i + 1; j < s.length() && plain(s.charAt(j)) == pl; j++) { }
            p.setTypeface(pl ? MEDIUM : face);
            w += p.measureText(s, i, j);
        }
        p.setTypeface(face);
        return w;
    }

    /** Draws one line in the display face, with the punctuation that face lacks taken from the plain one. */
    static void drawDisplay(android.graphics.Canvas c, String s, float x, float baseline, android.text.TextPaint p) {
        if (p.getTypeface() != DISPLAY) { c.drawText(s, x, baseline, p); return; }
        if (!locustHas(s)) { p.setTypeface(DISPLAY_PLAIN); c.drawText(s, x, baseline, p); p.setTypeface(DISPLAY); return; }
        Typeface face = p.getTypeface();
        for (int i = 0, j; i < s.length(); i = j) {
            boolean pl = plain(s.charAt(i));
            for (j = i + 1; j < s.length() && plain(s.charAt(j)) == pl; j++) { }
            p.setTypeface(pl ? MEDIUM : face);
            c.drawText(s, i, j, x, baseline, p);
            x += p.measureText(s, i, j);
        }
        p.setTypeface(face);
    }

    // ---- Wear for headings in other alphabets ----
    // Russian, Korean and Chinese headings cannot use the Locust face, so they are set in the plain heavy face
    // and painted through a chipped, scratched stencil: the same battered surface, on letters the device
    // already has. One small tile per colour, made once and repeated.

    private static final android.util.SparseArray<android.graphics.Shader> WORN = new android.util.SparseArray<>();

    static void worn(TextView v, int color) {
        android.graphics.Shader s = WORN.get(color);
        if (s == null) {
            int n = dp(112);
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(b);
            c.drawColor(color);
            android.graphics.Paint cut = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            cut.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
            java.util.Random r = new java.util.Random(1911);
            float u = dpf(1);
            for (int i = 0; i < 150; i++) {            // pitting
                float x = r.nextFloat() * n, y = r.nextFloat() * n, w = u * (0.5f + r.nextFloat() * 1.3f), h = u * (0.4f + r.nextFloat() * 1.0f);
                c.drawRect(x, y, x + w, y + h, cut);
            }
            cut.setStyle(android.graphics.Paint.Style.STROKE);
            for (int i = 0; i < 16; i++) {             // scratches, all leaning the same way
                float x = r.nextFloat() * n, y = r.nextFloat() * n, len = u * (5 + r.nextFloat() * 16);
                double a = Math.toRadians(-38 + r.nextFloat() * 22);
                cut.setStrokeWidth(u * (0.45f + r.nextFloat() * 0.5f));
                c.drawLine(x, y, x + (float) Math.cos(a) * len, y + (float) Math.sin(a) * len, cut);
            }
            cut.setStyle(android.graphics.Paint.Style.FILL);
            android.graphics.Path chip = new android.graphics.Path();
            for (int i = 0; i < 9; i++) {              // a few larger chips with ragged edges
                float x = r.nextFloat() * n, y = r.nextFloat() * n, k = u * (1.6f + r.nextFloat() * 1.8f);
                chip.rewind();
                chip.moveTo(x, y); chip.lineTo(x + k, y - k * 0.3f); chip.lineTo(x + k * 1.3f, y + k * 0.5f);
                chip.lineTo(x + k * 0.5f, y + k * 0.9f); chip.lineTo(x - k * 0.2f, y + k * 0.5f); chip.close();
                c.drawPath(chip, cut);
            }
            s = new android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT);
            WORN.put(color, s);
        }
        v.getPaint().setShader(s);
    }

    /** Heavy condensed capitals: the title and identity voice. Never used for body copy. */
    static TextView display(Context c, CharSequence s, float sp, int color) {
        // In the Locust face capitals are clean and lower case is the same letters worn and chipped:
        // big titles get the worn set. Its question mark is a logo glyph this app does not use, so that
        // character is never drawn in the display face.
        DisplayText v = new DisplayText(c, sp, color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        v.setIncludeFontPadding(false);
        boolean own = !locust || locustCan(s);
        v.setTypeface(own ? DISPLAY : DISPLAY_PLAIN);
        v.setLetterSpacing(locust && own ? 0f : 0.035f);
        v.setLineSpacing(0, !locust ? 0.98f : own ? 1.12f : 1.02f);
        v.setText(s);
        return v;
    }

    /**
     * A heading. Whatever text it is given, now or later, is put into the face's case, accents are painted
     * onto Locust letters, and a text in another alphabet moves the whole heading to the plain heavy face
     * with its wear. Setting the text again (a counter, a stage name) therefore never shows a gap.
     */
    static final class DisplayText extends TextView {
        private final float sp;
        private final int color;
        private boolean ready;
        DisplayText(Context c, float sp, int color) { super(c); this.sp = sp; this.color = color; ready = true; }

        @Override public void setText(CharSequence text, BufferType type) {
            // (The constructor of TextView sets an empty text before this object's own fields exist.)
            if (!ready || text == null || !locust) {
                super.setText(text == null || locust || !ready ? text : text.toString().toUpperCase(java.util.Locale.ROOT), type);
                return;
            }
            String t = text.toString();
            Typeface now = getTypeface();
            boolean ours = now == DISPLAY || now == DISPLAY_PLAIN || now == null;
            if (!locustCan(t)) {
                // Another alphabet: the plain heading face, in capitals where the script has them.
                if (ours) setTypeface(DISPLAY_PLAIN);
                if (sp >= 13 && ours) worn(this, color); // small labels stay clean: wear would only make them hard to read
                super.setText(t.toUpperCase(java.util.Locale.ROOT), type);
                return;
            }
            if (ours) { setTypeface(DISPLAY); getPaint().setShader(null); }
            t = t.replace("?", "");
            t = sp >= 22 ? t.toLowerCase(java.util.Locale.ROOT) : t.toUpperCase(java.util.Locale.ROOT);
            super.setText(ours ? locustText(t) : t, type);
        }
    }

    /** Small tracked label above a block ("YOUR LIBRARY"). */
    static TextView eyebrow(Context c, CharSequence s, int color) {
        TextView v = display(c, s, locust ? 10.5f : 12.5f, color);
        v.setLetterSpacing(v.getTypeface() == DISPLAY && locust ? 0.1f : 0.16f);
        return v;
    }

    static ViewGroup.MarginLayoutParams margins(View v, int l, int t, int r, int b) {
        ViewGroup.MarginLayoutParams p = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    /** Children rise into place one after another. */
    static void stagger(ViewGroup group, long startDelay) {
        int n = 0;
        for (int i = 0; i < group.getChildCount(); i++) {
            View v = group.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            rise(v, startDelay + 30L * n++);
        }
    }

    static void rise(View v, long delay) {
        if (still) { v.setAlpha(1f); v.setTranslationY(0); return; }
        v.setAlpha(0f);
        v.setTranslationY(dp(18));
        v.animate().alpha(1f).translationY(0).setStartDelay(delay).setDuration(300).setInterpolator(OUT).start();
    }

    static ValueAnimator animator(float from, float to, long ms, Interpolator i) {
        ValueAnimator a = ValueAnimator.ofFloat(from, to);
        a.setDuration(Ui.ms(ms));
        a.setInterpolator(i);
        return a;
    }

    /** Full screen like a console dashboard; a swipe from the edge brings the system bars back briefly. */
    static void immersive(android.view.Window w) {
        android.view.WindowInsetsController ic = w.getDecorView().getWindowInsetsController();
        if (ic == null) return;
        ic.hide(android.view.WindowInsets.Type.systemBars());
        ic.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    /**
     * A menu does not need a 120 Hz panel unless the player chose that. Asking for 60 halves what the screen and the compositor do on
     * handhelds that run faster; games choose their own rate in their own window.
     */
    static void calm(android.view.Window w) {
        if (w == null) return;
        android.view.WindowManager.LayoutParams lp = w.getAttributes();
        float want = fps > 60 ? 120f : 60f;   // only the 120 setting asks the panel for more
        lp.preferredRefreshRate = want;
        // Some panels (the Thor's lower screen) ignore the plain rate request; naming the mode itself is honoured.
        android.view.Display d = w.getDecorView().getDisplay();
        if (d == null) d = w.getContext().getDisplay();
        if (d != null) {
            android.view.Display.Mode now = d.getMode();
            for (android.view.Display.Mode m : d.getSupportedModes())
                if (m.getPhysicalWidth() == now.getPhysicalWidth() && m.getPhysicalHeight() == now.getPhysicalHeight()
                        && Math.abs(m.getRefreshRate() - want) < 2f) lp.preferredDisplayModeId = m.getModeId();
        }
        w.setAttributes(lp);
    }

    private Ui() {}
}
