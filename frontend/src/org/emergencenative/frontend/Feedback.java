// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.emergencenative.host.PlayTime;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.UUID;

/**
 * Ratings and ideas from the player (owner, 2026-12-27): offered once after five hours of play, once more at ten when
 * put off, and always there under Settings > Help. Three ratings, two picks for what should come next, their own
 * words. Two ways to send: with leave to quote the words on our site, without a name, or privately. Nothing is sent
 * without one of the two. It goes to the project's inbox (v1/feedback) and waits on the device while offline.
 */
final class Feedback {
    private Feedback() {}

    private static final long FIRST = 5 * 3600, SECOND = 10 * 3600;
    private static final int NOTE_MAX = 2000;

    static long played(Context c) {
        long n = 0;
        for (Games.Game g : Games.ALL) n += PlayTime.seconds(c.getFilesDir(), g.id);
        return n;
    }

    /** Whether to offer it now. FEEDBACK: 0 never offered, 1 put off once, 2 done (sent, or put off twice). */
    static boolean due(Context c) {
        int asked = Prefs.get(c).getInt(Prefs.FEEDBACK, 0);
        return asked < 2 && played(c) >= (asked == 0 ? FIRST : SECOND);
    }

    private static void mark(Context c, int state) { Prefs.get(c).edit().putInt(Prefs.FEEDBACK, state).apply(); }

    // ---- small pieces of the form ----

    /** A choice that lights up when picked: a title and, for the larger ones, a quieter line under it. */
    private static TextView tile(MainActivity a, String title, String sub) {
        SpannableStringBuilder s = new SpannableStringBuilder(title);
        if (sub != null) {
            s.append("\n").append(sub);
            s.setSpan(new android.text.style.RelativeSizeSpan(0.82f), title.length(), s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new android.text.style.ForegroundColorSpan(0xCCF3E9D8), title.length(), s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView v = Ui.medium(a.ui, s, sub == null ? 13.5f : 14.5f, Ui.TEXT);
        v.setGravity(sub == null ? Gravity.CENTER : Gravity.CENTER_VERTICAL | Gravity.START);
        v.setPadding(Ui.dp(14), Ui.dp(sub == null ? 6 : 7), Ui.dp(14), Ui.dp(sub == null ? 7 : 8));
        v.setMinHeight(Ui.dp(sub == null ? 38 : 54));
        lit(v, false);
        Kit.pressable(v);
        return v;
    }

    private static void lit(View v, boolean on) {
        v.setBackground(new Plate(on ? Plate.PRIMARY : Plate.SECONDARY).cut(8));
        v.setSelected(on);
    }

    /** A follow-up question that opens under the one it belongs to. */
    private static void show(View v, boolean on) {
        if (on == (v.getVisibility() == View.VISIBLE)) return;
        v.animate().cancel();
        v.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on || Ui.still()) { v.setAlpha(1f); v.setTranslationY(0f); return; }
        v.setAlpha(0f);
        v.setTranslationY(-Ui.dp(10));
        v.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(Ui.OUT).start();
    }

    /** Choices in rows. most: how many may be lit; one more puts out the oldest. */
    private static LinearLayout choices(MainActivity a, String[] ids, String[] titles, String[] subs, int across, int most, ArrayList<String> picked, Runnable changed) {
        LinearLayout grid = Kit.column(a.ui);
        grid.setClipChildren(false);
        final TextView[] all = new TextView[ids.length];
        LinearLayout row = null;
        for (int i = 0; i < ids.length; i++) {
            final int at = i;
            all[i] = tile(a, titles[i], subs == null ? null : subs[i]);
            all[i].setOnClickListener(v -> {
                if (!picked.remove(ids[at])) { picked.add(ids[at]); if (picked.size() > most) picked.remove(0); }
                for (int j = 0; j < ids.length; j++) if (all[j].isSelected() != picked.contains(ids[j])) lit(all[j], picked.contains(ids[j]));
                if (changed != null) changed.run();
            });
            if (i % across == 0) {
                row = new LinearLayout(a.ui);
                row.setClipChildren(false);
                Kit.add(grid, row, -1, -2, i == 0 ? 0 : 7);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            if (i % across > 0) lp.leftMargin = Ui.dp(7);
            row.addView(all[i], lp);
        }
        for (int i = ids.length; i % across != 0; i++) row.addView(new View(a.ui), new LinearLayout.LayoutParams(0, -1, 1));
        return grid;
    }

    private static LinearLayout followUp(MainActivity a, String question, View choices) {
        LinearLayout l = Kit.column(a.ui);
        l.setClipChildren(false);
        l.setPadding(Ui.dp(14), Ui.dp(9), 0, Ui.dp(4));
        android.graphics.drawable.GradientDrawable line = new android.graphics.drawable.GradientDrawable();
        line.setColor(Ui.CLOT);
        android.graphics.drawable.LayerDrawable edge = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{line});
        edge.setLayerWidth(0, Ui.dp(3));
        edge.setLayerGravity(0, Gravity.START | Gravity.FILL_VERTICAL);
        l.setBackground(edge);
        l.addView(Ui.medium(a.ui, question, 14f, Ui.SECOND));
        Kit.add(l, choices, -1, -2, 7);
        l.setVisibility(View.GONE);
        return l;
    }

    // ---- the form ----

    /** offered: it came up by itself, so putting it off counts. */
    static void open(final MainActivity a, final boolean offered) {
        if (offered) mark(a, Prefs.get(a).getInt(Prefs.FEEDBACK, 0) + 1);
        final android.util.DisplayMetrics m = a.ui.getResources().getDisplayMetrics();
        final boolean wide = m.widthPixels >= Ui.dp(780);
        LinearLayout p = Screens.panel(a, offered ? T.t("Five hours in") : "Emergence Native", T.t("How are we doing"),
                T.t("Three quick ratings, and what you would want next."));

        final ArrayList<String> trouble = new ArrayList<>(), next = new ArrayList<>(), modes = new ArrayList<>();
        LinearLayout left = Kit.column(a.ui), right = Kit.column(a.ui);
        left.setClipChildren(false); right.setClipChildren(false);

        final LinearLayout why = followUp(a, T.t("What got in the way?"), choices(a, new String[]{"slowdowns", "picture", "crashes", "controls", "sound"},
                new String[]{T.t("Slowdowns"), T.t("Picture"), T.t("Crashes"), T.t("Controls"), T.t("Sound")}, null, 3, 5, trouble, null));
        final StarRow overall = new StarRow(a.ui, T.t("Emergence Native overall"), null), setup = new StarRow(a.ui, T.t("Setup and menus"), null),
                run = new StarRow(a.ui, T.t("How the games run"), n -> show(why, n <= 3));
        Kit.add(left, overall, -1, -2, 0);
        Kit.add(left, setup, -1, -2, 7);
        Kit.add(left, run, -1, -2, 7);
        Kit.add(left, why, -1, -2, 7);

        LinearLayout ask = new LinearLayout(a.ui);
        ask.setGravity(Gravity.BOTTOM);
        ask.addView(Ui.medium(a.ui, T.t("What would you want next?"), 15.5f, Ui.TEXT));
        TextView two = Ui.medium(a.ui, T.t("Pick two"), 13f, Ui.ACCENT_TEXT);
        ask.addView(two);
        Ui.margins(two, 10, 0, 0, 1);
        Kit.add(right, ask, -1, -2, wide ? 0 : 18);
        // In another order each time, so that the first does not win by standing first.
        String[][] ideas = {{"online", T.t("Online with friends"), T.t("Private lobbies you host")}, {"fps", T.t("Higher frame rates"), T.t("A steadier 40 or 60")},
                {"picture", T.t("Sharper picture"), T.t("Above the original 720p")}, {"polish", T.t("Fewer rough edges"), T.t("Glitches and crashes first")},
                {"controls", T.t("Better controls"), T.t("Controller, touch and gyro")}, {"series", T.t("Another game series"), T.t("Tell us which one below")}};
        java.util.Collections.shuffle(java.util.Arrays.asList(ideas));
        String[] ids = new String[ideas.length], titles = new String[ideas.length], subs = new String[ideas.length];
        for (int i = 0; i < ideas.length; i++) { ids[i] = ideas[i][0]; titles[i] = ideas[i][1]; subs[i] = ideas[i][2]; }
        final LinearLayout which = followUp(a, T.t("Online: which mode first?"), choices(a, new String[]{"horde", "coop", "versus"},
                new String[]{T.t("Horde"), T.t("Campaign co-op"), T.t("Versus")}, null, 3, 3, modes, null));
        Kit.add(right, choices(a, ids, titles, subs, 2, 2, next, () -> show(which, next.contains("online"))), -1, -2, 9);
        Kit.add(right, which, -1, -2, 7);

        final EditText box = new EditText(a.ui);
        box.setHint(T.t("What do you like, what would you change? Any language."));
        box.setHintTextColor(Ui.MUTED); box.setTextColor(Ui.TEXT); box.setTextSize(15.5f);
        box.setBackground(new Plate(Plate.FRAME).cut(6));
        box.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
        box.setMinLines(2); box.setMaxLines(4);
        box.setGravity(Gravity.TOP | Gravity.START);
        box.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        box.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(NOTE_MAX)});

        LinearLayout form = Kit.column(a.ui);
        form.setClipChildren(false);
        if (wide) form.addView(Kit.split(a.ui, true, left, 1f, right, 1f, 22));
        else { form.addView(left); form.addView(right); }
        Kit.add(form, box, -1, -2, 14);
        Kit.add(form, Ui.text(a.ui, T.t("The ideas are ones we are weighing, not promises. A quote on our site never carries your name. Sent with it: your play time, device, chip and app version."), 12.5f, Ui.MUTED), -1, -2, 9);

        // The questions scroll between the heading and the buttons (as in the problem report).
        android.widget.ScrollView scroll = new android.widget.ScrollView(a.ui) {
            @Override protected void onMeasure(int w, int h) {
                android.graphics.Rect seen = new android.graphics.Rect();
                getWindowVisibleDisplayFrame(seen);
                int cap = Math.max(Ui.dp(110), seen.height() - Screens.around(p, this, Ui.dp(210)));
                if (View.MeasureSpec.getMode(h) != View.MeasureSpec.UNSPECIFIED) cap = Math.min(cap, View.MeasureSpec.getSize(h));
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(Ui.dp(24));
        scroll.addView(form, new android.widget.FrameLayout.LayoutParams(-1, -2));
        Kit.add(p, Screens.clipped(a, scroll), -1, -2, 14);

        final TextView say = Ui.medium(a.ui, "", 13.5f, Ui.EMBER);
        say.setVisibility(View.GONE);
        Kit.add(p, say, -1, -2, 8);

        final java.util.function.Consumer<Boolean> send = open -> {
            String note = PlayerReport.clean(box.getText().toString()).trim();
            if (overall.value() + setup.value() + run.value() == 0 && next.isEmpty() && note.isEmpty()) {
                say.setText(T.t("Give a rating, pick an idea or write a line first."));
                say.setVisibility(View.VISIBLE);
                return;
            }
            final String body;
            try { body = body(a, open, overall.value(), setup.value(), run.value(), run.value() > 0 && run.value() <= 3 ? trouble : new ArrayList<>(), next,
                    next.contains("online") ? modes : new ArrayList<>(), note).toString(); }
            catch (JSONException e) { return; }
            mark(a, 2);
            a.keyboard(box, false);
            a.closeDialog();
            a.reports.sendFeedback(body, ok -> a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (ok) UiFeedback.done(a);
                thanks(a, ok);
            }));
        };
        LinearLayout row = new LinearLayout(a.ui);
        row.setClipChildren(false);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView quote = Kit.button(a.ui, T.t("Send, and you may quote me"), Plate.PRIMARY, v -> send.accept(true)),
                own = Kit.button(a.ui, T.t("Send privately"), Plate.SECONDARY, v -> send.accept(false)),
                later = Kit.button(a.ui, offered ? T.t("Not now") : T.t("Cancel"), Plate.GHOST, v -> { a.keyboard(box, false); a.closeDialog(); });
        float[] share = {1.55f, 1.1f, 0.75f};
        TextView[] three = {quote, own, later};
        for (int i = 0; i < 3; i++) {   // one line in the plain face, smaller before it is cut (any language)
            three[i].setTypeface(Ui.MEDIUM); three[i].setLetterSpacing(0f); three[i].setTransformationMethod(null);
            three[i].setMinWidth(0); three[i].setMinHeight(0); three[i].setMaxLines(1); three[i].setHorizontallyScrolling(false);
            three[i].setPadding(Ui.dp(8), 0, Ui.dp(8), Ui.dp(1));
            three[i].setAutoSizeTextTypeUniformWithConfiguration(9, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(50), share[i]);
            if (i > 0) lp.leftMargin = Ui.dp(9);
            row.addView(three[i], lp);
        }
        Kit.add(p, row, -1, -2, 12);
        a.dialog(p, overall, wide ? 900 : 600);
        Ui.stagger(left, 90);
        Ui.stagger(right, 170);
    }

    /** The thank-you after sending (owner, 2026-12-27: "a lot more sincere ... really let them know we appreciate them"). */
    static void thanks(MainActivity a, boolean sent) {
        LinearLayout p = Screens.panel(a, "Emergence Native", T.t("Thank you"), null);
        TextView first = Ui.text(a.ui, T.t("Emergence Native is a passion project, led by one person. You gave it hours of your time, and then a little more to tell me how it went. I don't take that lightly."), 16.5f, Ui.TEXT),
                second = Ui.text(a.ui, T.t("I read every one of these, and what you told me will help shape where Emergence goes next. Thank you for playing, and for caring enough to say something."), 16.5f, Ui.TEXT),
                last = Ui.medium(a.ui, T.t("I hope to keep seeing you on Sera."), 16.5f, Ui.EMBER),
                sign = Ui.medium(a.ui, "OxideShift", 14f, Ui.MUTED);
        first.setLineSpacing(0, 1.12f); second.setLineSpacing(0, 1.12f);
        LinearLayout words = Kit.column(a.ui);
        words.addView(first);
        Kit.add(words, second, -1, -2, 12);
        Kit.add(words, last, -1, -2, 14);
        Kit.add(words, sign, -1, -2, 3);
        if (!sent) Kit.add(words, Ui.text(a.ui, T.t("Saved. It sends by itself when you're online."), 13.5f, Ui.MUTED), -1, -2, 12);
        Kit.add(p, words, -1, -2, 14);
        View done = Kit.button(a.ui, T.t("Done"), Plate.PRIMARY, v -> a.closeDialog());
        Kit.add(p, done, -2, -2, 18);
        a.dialog(p, done, 560);
        Ui.stagger(words, 160);
    }

    private static JSONObject body(MainActivity a, boolean open, int overall, int setup, int run, ArrayList<String> trouble, ArrayList<String> next,
                                   ArrayList<String> modes, String note) throws JSONException {
        Device.Info d = Device.info(a);
        JSONObject minutes = new JSONObject();
        for (Games.Game g : Games.ALL) { long s = PlayTime.seconds(a.getFilesDir(), g.id); if (s >= 60) minutes.put(g.id, s / 60); }
        return new JSONObject().put("id", UUID.randomUUID().toString()).put("version", Reports.appVersion(a)).put("at", System.currentTimeMillis() / 1000)
                .put("public", open).put("overall", stars(overall)).put("setup", stars(setup)).put("run", stars(run))
                .put("trouble", new JSONArray(trouble)).put("next", new JSONArray(next)).put("modes", new JSONArray(modes))
                .put("note", note).put("minutes", minutes)
                .put("facts", new JSONObject().put("maker", Reports.sayable(Build.MANUFACTURER)).put("model", Reports.sayable(Build.MODEL))
                        .put("soc", Reports.sayable(d.soc)).put("gpu", Reports.sayable(d.gpu)).put("android", Build.VERSION.SDK_INT)
                        .put("language", T.tag).put("driver", Drivers.sign(a)).put("device_type", a.reports.deviceType()));
    }

    /** Tools: a filled-in form as it would be sent, written to the app's own folder; nothing is sent. */
    static void dump(MainActivity a) {
        try {
            JSONObject o = body(a, true, 5, 4, 3, new ArrayList<>(java.util.Arrays.asList("slowdowns", "sound")), new ArrayList<>(java.util.Arrays.asList("online", "series")),
                    new ArrayList<>(java.util.Arrays.asList("horde")), "Test note from the tools.\n\u00dcn\u00efcode ok.");
            java.nio.file.Files.write(new java.io.File(a.getExternalFilesDir(null), "feedback-test.json").toPath(), o.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) { Journal.note("feedback dump failed", e.getClass().getSimpleName()); }
    }

    private static Object stars(int n) { return n == 0 ? JSONObject.NULL : (Object) n; }
}