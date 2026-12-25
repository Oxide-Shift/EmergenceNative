// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * A found collectible's text as a page to read (owner, 2026-12-10: inline under its row was "a little tough to read
 * on the lower screen"). A sheet of worn paper: what it is and where it was found in red at the head, the game's own
 * title, then the text in a serif face at reading size, scrolling inside the sheet when it is long. On a handheld
 * with two screens the launcher shows the same page large on the upper screen instead (TopScene); this view is for
 * one screen, and for the lower screen beside a running game.
 */
final class CollectiblePage {
    private CollectiblePage() {}

    static final int INK = 0xFF2A2018, INK_SOFT = 0xFF4A3C30, RED = 0xFF8A1E24;

    /** How the thing itself looks: written by hand, typed or printed, or a COG tag (steel, not paper). */
    static final int HAND = 0, TYPED = 1, TAG = 2, PLATE = 3, BLUEPRINT = 4, OBJECT = 5;

    /**
     * What a thing is, from the game's own identifier for it (owner, 2026-12-10/11: "not all collectibles are notes.
     * Some are items in Gears 3"): something engraved (a plaque, a memorial, a sign, a tombstone, tablets), a drawn
     * plan, or an object with a shape of its own. Returns the shape for an object, "stone" or "metal" for a plate.
     */
    static String shape(CollectibleLore.Entry e) {
        String id = e.key.toLowerCase(java.util.Locale.ROOT);
        if (id.contains("championshipring")) return "ring";
        if (id.contains("bayonet")) return "blade";
        if (id.contains("locusthammer")) return "hammer";
        if (id.contains("medal")) return "medal";
        if (id.contains("tokens")) return "coins";
        if (id.contains("moneystack")) return "notes";
        if (id.contains("painting")) return "frame";
        if (id.contains("tombstone") || id.contains("tablets")) return "stone";
        if (id.contains("plaque") || id.contains("memorial") || id.contains("airraidsign") || id.contains("queensymbol")) return "metal";
        if (id.contains("schematics") || id.contains("assaultplans") || id.contains("defplans") || id.contains("invmap")) return "plan";
        return "";
    }

    /** A journal, letter, note or diary is in someone's hand; a tag is a tag; anything else was typed or printed. */
    static int kind(Collectibles.Item it, CollectibleLore.Entry e) {
        // The game's own identifier says best what it is ("Hanover_Journal", "Tower_CogTag"); then our name for it.
        String id = e.key.toLowerCase(java.util.Locale.ROOT), what = (it.name + " " + e.title).toLowerCase(java.util.Locale.ROOT);
        if (it.tag || id.endsWith("cogtag") || what.contains("cog tag")) return TAG;
        String shape = shape(e);
        if (shape.equals("stone") || shape.equals("metal")) return PLATE;
        if (shape.equals("plan")) return BLUEPRINT;
        if (!shape.isEmpty()) return OBJECT;
        if ((id + " " + what).matches(".*(journal|jornal|letter|note|diary|scroll|tombstone|marks|message|list|captlog|drnote).*")) return HAND;
        // Signed at the foot ("--Dom"): someone wrote it, whatever it is filed as (a note round a banknote, a form
        // with a complaint scrawled on it).
        String foot = e.body.substring(Math.max(0, e.body.length() - 48));
        if (foot.matches("(?s).*\\n\\s*[-–—]{1,2}\\s?\\p{L}[^\\n]{0,40}\\s*")) return HAND;
        return TYPED;
    }

    /**
     * The face for it, from the ones every Android carries: a hand ("casual") or a typewriter ("serif-monospace").
     * Where a device lacks one it falls back to its plain face, and other alphabets to their own.
     */
    static Typeface face(int kind, boolean strong) {
        return Typeface.create(kind == HAND ? "casual" : kind == TYPED ? "serif-monospace" : "sans-serif-condensed",
                strong ? Typeface.BOLD : Typeface.NORMAL);
    }

    /** The sheet. */
    static final class Paper extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Shader fill, worn;

        @Override protected void onBoundsChange(Rect b) {
            fill = new LinearGradient(b.left, b.top, b.right, b.bottom, 0xFFE8DCC2, 0xFFCFBF9C, Shader.TileMode.CLAMP);
            worn = new RadialGradient(b.exactCenterX(), b.exactCenterY(), Math.max(1f, Math.max(b.width(), b.height()) * 0.72f),
                    new int[]{0x00503018, 0x00503018, 0x55503018}, new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (fill == null) return;
            p.setShader(fill); c.drawRect(b, p);
            p.setShader(worn); c.drawRect(b, p);
            p.setShader(null);
            p.setColor(0x33000000);
            c.drawRect(b.left, b.bottom - Ui.dpf(2), b.right, b.bottom, p);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /**
     * The hand and the typewriter faces are hairline thin (owner, 2026-12-10 and -11: "too hard to see", "hard to
     * read"): every page sets them with their strokes thickened, here as on the upper screen.
     */
    private static void heavy(TextView t) {
        t.getPaint().setStyle(Paint.Style.FILL_AND_STROKE);
        t.getPaint().setStrokeJoin(Paint.Join.ROUND);
        t.getPaint().setStrokeWidth(t.getTextSize() * 0.038f);
    }

    /** The tag of a page that {@link #over} has put up: whoever handles Back finds it by this and presses it shut. */
    static final String OVER = "collectible-page";

    /** The page for this item. {@code close} is what its Close button does; the button is returned in out[0]. */
    static LinearLayout sheet(Context c, Collectibles.Item it, CollectibleLore.Entry e, int roomDp, final Runnable close, View[] out) {
        // A COG tag is metal, a plaque is engraved, an object is an object: told on an iron panel, not written on paper.
        final int what = kind(it, e);
        final boolean tag = what == TAG || what == PLATE || what == OBJECT;
        LinearLayout sheet = Kit.column(c);
        sheet.setBackground(tag ? new Plate(Plate.PANEL) : new Paper());
        sheet.setPadding(Ui.dp(22), Ui.dp(18), Ui.dp(22), Ui.dp(16));
        TextView eye = Ui.eyebrow(c, tag ? (what == TAG ? T.t("COG tag recovered") : T.t("Recovered")) + (it.chapterName.isEmpty() ? "" : "  ·  " + it.chapterName)
                : it.name + (it.chapterName.isEmpty() ? "" : "  ·  " + it.chapterName), tag ? Ui.ACCENT_TEXT : RED);
        eye.setSingleLine(true);
        sheet.addView(eye);
        if (!e.title.isEmpty()) {
            TextView title = new TextView(c);
            title.setText(e.title);
            title.setTypeface(tag ? Ui.MEDIUM : face(kind(it, e), true));
            title.setTextSize(21); title.setTextColor(tag ? Ui.TEXT : 0xFF16100C);
            if (!tag) heavy(title);
            Kit.add(sheet, title, -1, -2, 6);
        }
        View rule = new View(c);
        rule.setBackgroundColor(tag ? 0x55FFFFFF : 0x552A2018);
        Kit.add(sheet, rule, -1, Math.max(1, Ui.dp(1)), 10);

        final int cap = Ui.dp(Math.max(120, roomDp));
        ScrollView scroll = new ScrollView(c) {
            @Override protected void onMeasure(int w, int h) {
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setFocusable(true);
        TextView body = new TextView(c);
        body.setText(e.body);
        body.setTypeface(tag ? Ui.MEDIUM : face(kind(it, e), false));
        body.setTextSize(tag ? 17.5f : 18.5f); body.setTextColor(tag ? Ui.SECOND : 0xFF16100C);
        if (!tag) heavy(body);
        body.setLineSpacing(0, kind(it, e) == HAND ? 1.02f : 1.24f);
        body.setPadding(0, Ui.dp(4), Ui.dp(6), Ui.dp(8));
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        Kit.add(sheet, scroll, -1, -2, 10);

        TextView shut = Kit.button(c, T.t("Close"), Plate.SECONDARY, v -> close.run());
        LinearLayout foot = new LinearLayout(c);
        foot.setGravity(Gravity.END);
        foot.addView(shut, new LinearLayout.LayoutParams(-2, Ui.dp(50)));
        Kit.add(sheet, foot, -1, -2, 10);
        if (out != null) out[0] = shut;
        return sheet;
    }

    /**
     * Shows the page over everything in the window the anchor is in (the lower screen beside a running game, where
     * there is no dialog layer): dimmed behind, closed by its button or a touch outside the sheet. In the overlay
     * over a game it is read with a controller too: the cursor starts on Close, stays on the page while it is up
     * (up and down move the text), and goes back to the row it came from. Back closes it (SessionPanel.back).
     */
    static void over(final View anchor, Collectibles.Item it, CollectibleLore.Entry e) {
        if (!(anchor.getRootView() instanceof ViewGroup)) return;
        final ViewGroup root = (ViewGroup) anchor.getRootView();
        Context c = anchor.getContext();
        final FrameLayout scrim = new FrameLayout(c) {
            @Override public View focusSearch(View focused, int direction) {
                View next = android.view.FocusFinder.getInstance().findNextFocus(this, focused, direction);
                return next != null ? next : focused;
            }
        };
        scrim.setTag(OVER);
        scrim.setBackgroundColor(0xD9000000);
        scrim.setClickable(true);
        final boolean[] closing = {false};
        final Runnable close = () -> {
            if (closing[0]) return;
            closing[0] = true;
            scrim.setTag(null);
            scrim.animate().alpha(0f).setDuration(Ui.ms(140)).withEndAction(() -> {
                root.removeView(scrim);
                if (anchor.isAttachedToWindow() && !anchor.isInTouchMode()) anchor.requestFocus();
            }).start();
        };
        scrim.setOnClickListener(v -> close.run());
        int roomDp = Math.round(root.getHeight() / c.getResources().getDisplayMetrics().density) - 250;
        final View[] shut = new View[1];
        LinearLayout sheet = sheet(c, it, e, roomDp, close, shut);
        if (shut[0] != null) shut[0].post(() -> { if (!shut[0].isInTouchMode()) shut[0].requestFocus(); });
        sheet.setClickable(true);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.min(Ui.dp(560), Math.max(Ui.dp(200), root.getWidth() - Ui.dp(40))), -2, Gravity.CENTER);
        scrim.addView(sheet, lp);
        root.addView(scrim, new ViewGroup.LayoutParams(-1, -1));
        if (!Ui.still()) {
            scrim.setAlpha(0f); scrim.animate().alpha(1f).setDuration(180).start();
            sheet.setTranslationY(Ui.dp(16)); sheet.animate().translationY(0).setDuration(260).setInterpolator(Ui.OUT).start();
        }
    }
}
