// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.app.Activity;
import android.app.Presentation;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

/**
 * The shell. On a single screen: the emergence hole behind everything, a navigation rail (or bottom bar on
 * narrow windows), a stack of screens and a dialog layer.
 *
 * On a dual-screen handheld the launcher uses both screens as one device: the upper screen is the stage
 * (the art and the selected game, nothing to press), the lower screen is the deck (every control, for touch
 * and controller). Starting a game takes the lights down on both; the deck settles into the dimmed
 * Emergence mark that stays there during play.
 */
public final class MainActivity extends Activity {
    Games games;
    Reports reports;
    Games.Game selected;
    BreachView breach;
    boolean wide, dual, columns;
    /** Context for every control: the lower screen's on a dual-screen device, this activity otherwise. */
    Context ui;

    FrameLayout root, dialogs;
    private FrameLayout shell, host;
    LinearLayout nav;
    private LinearLayout stageHero;
    private TopScene topScene;
    private View blackTop, dimView;
    private Deck deck;
    private final ArrayList<Screens.Screen> stack = new ArrayList<>();
    /** The sections, in the order of the bar. */
    static final int TAB_LIBRARY = 0, TAB_ACHIEVEMENTS = 1, TAB_COLLECTIBLES = 2, TAB_STORAGE = 3, TAB_SETTINGS = 4;
    private final View[] tabs = new View[5];
    private final TextView[] tabLabels = new TextView[5];
    /** The count on the Settings tab when updates are waiting (owner, 2026-12-04: "it should be mega obvious"). */
    private TextView updateBadge;

    /** Shows or hides the count of waiting updates on the Settings tab. */
    /** AutoPacks moved on: redraw the cards soon, unless something is open over them (the walkthrough reads its own). */
    void refreshSoon() { if (root != null) { root.removeCallbacks(softRefresh); root.postDelayed(softRefresh, 250); } }
    private final Runnable softRefresh = () -> {
        MainActivity m = MainActivity.this;
        if (isFinishing() || isDestroyed() || root == null) return;
        boolean updating = Packs.installing > 0 && !stack.isEmpty() && stack.get(stack.size() - 1) instanceof UpdatesScreen;
        if (!updating && !m.dimmed && m.tour == null && m.opening == null && m.dialogs != null && m.dialogs.getChildCount() == 0) refresh();
        // Something is open over the page: the redraw waits for it. It was dropped until 2026-12-25, so on a first start
        // whose downloads ended during the walkthrough the Library said "Downloading" until the player left the page.
        else m.root.postDelayed(m.softRefresh, m.dimmed ? 5000 : 1000);
    };
    void updateBadgeNow() { updateBadge(); }

    /**
     * While a game installs, its percentage on the card (lower screen) and on the stage (upper screen) is set once a
     * second from the same reading. Before, each showed whatever it read when it was last drawn, so the two
     * disagreed (a player's first install, 2026-12-06: upper 13 %, lower 12 %) and neither moved on its own.
     */
    private final Runnable installTick = new Runnable() {
        @Override public void run() {
            if (isFinishing() || isDestroyed() || root == null) return;
            Install.Job j = Install.job;
            // The game installing, or the one being got ready for its install (unpacked from an archive): its card
            // says how far along that is, and the figure has to move too.
            Games.Game busy = j != null && j.running() && !j.preview ? j.game : AutoSetup.preparing;
            if (busy != null && games != null) {
                Games.Status st = games.status(busy);
                String now = st.label();
                setInstallLabels(root, now, st.progress);
                if (deckRoot != null) setInstallLabels(deckRoot, now, st.progress);
                if (stageHero != null) setInstallLabels(stageHero, now, st.progress);
            }
            root.removeCallbacks(this);
            root.postDelayed(this, 1000);
        }
    };

    /** The install's (or the unpacking's) figure, and the bar under it, which used to stay where it was first drawn. */
    private static void setInstallLabels(View v, String label, float progress) {
        if (v instanceof TextView && Kit.INSTALL_PCT.equals(v.getTag())) {
            if (!label.contentEquals(((TextView) v).getText())) ((TextView) v).setText(label);
            return;
        }
        if (v instanceof Screens.Bar) {
            if (((Screens.Bar) v).live && progress >= 0) ((Screens.Bar) v).set(progress);
            return;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) setInstallLabels(g.getChildAt(i), label, progress);
        }
    }

    void updateBadge() {
        if (updateBadge == null) return;
        int n = games.demo != null ? 0 : Packs.waiting(this);
        updateBadge.setText(String.valueOf(n));
        updateBadge.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
        if (tabs[TAB_SETTINGS] != null) tabs[TAB_SETTINGS].setContentDescription(T.t("Settings") + (n > 0 ? ", " + n + " " + T.t("updates ready") : ""));
    }
    private int tab;
    private boolean resumedOnce, dimmed;
    /**
     * Until the player presses something after this moment, the cursor belongs on the open page's main action. Android
     * gives it to the first control of a new page (the player's name), and the redraws of a cold start kept it there.
     */
    private long cursorFree;
    private boolean cursorUntouched() { return Ui.lastInput <= cursorFree; }
    /** The walkthrough or the opening is over; the press that ended it was not a move, so the cursor goes to the game. */
    private void toMainAction() { cursorFree = android.os.SystemClock.uptimeMillis(); home(); }
    private Music music;
    private NowPlaying card;
    private UnlockCard unlock;

    /** Settings and design review: what an unlock looks and sounds like, with this game's own achievements when it has them. */
    void previewUnlock() {
        Achievements.Set s = Achievements.orPlaceholder(this, selected);
        if (s == null || s.items.isEmpty()) { unlock.show(T.t("Brothers to the End"), T.t("Finish what was started"), selected.title, 50, null); return; }
        unlock.show(s.items.get(0), selected);
        if (s.items.size() > 5) unlock.show(s.items.get(5), selected);
    }
    private View musicItem, musicOn, musicOff, strip;
    /** The opening while it plays (keys and touches end it; the menu music waits for it), and the lower display's root. */
    private Opening opening;
    private FrameLayout deckRoot;
    private boolean started;

    /** The newest launcher activity (background work that outlives one, like an unpack, reports to it). */
    static volatile MainActivity live;

    /** The launcher at the size that fits this screen (Ui.sized): larger on a tablet, or as the player set it. */
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Ui.sized(base)); }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        live = this;
        Journal.watchMain();
        Saves.watchSettings(this);   // a changed setting is backed up by itself
        // For looking at a language from a tool ("--es lang fr"): set it and start afresh, as Settings does.
        String lang = getIntent().getStringExtra("lang");
        if (lang != null && !lang.equals(T.chosen(this)) && (lang.equals("en") || T.translated(lang))) {
            Prefs.get(this).edit().putString(Prefs.GAME_LANGUAGE, lang).commit();
            Intent again = new Intent(getIntent()).setClass(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            again.removeExtra("lang");
            startActivity(again);
            Runtime.getRuntime().exit(0);
            return;
        }
        Ui.init(this);
        Journal.open(this);
        if (!getIntent().hasExtra("demo")) { Install.sweepLeftovers(this); Install.fillAchievementLists(this); }
        if (getIntent().getBooleanExtra("press", false)) GameArt.press = true;   // screenshot mode (GameArt.press)
        GameArt.changed = () ->{ if (!isFinishing() && !isDestroyed()) { refresh(); maybeAskSteamGridKey(); } };
        GameArt.load(this);
        if (!getIntent().hasExtra("demo")) BrandKit.firstStart(this);
        getWindow().setStatusBarColor(0);
        getWindow().setNavigationBarColor(0);
        getWindow().setDecorFitsSystemWindows(false);
        Intent in = getIntent();
        games = new Games(this, in.getStringExtra("demo"));
        reports = new Reports(this, games);
        // Opened afresh, the launcher starts on Gears of War every time (owner, 2026-12-25). Coming back from play, or
        // drawn again by the system, it stays on the game the player was on.
        boolean opened = b == null && !hostedRunning(this) && System.currentTimeMillis() - Prefs.get(this).getLong(Prefs.SESSION_ENDED, 0) >= 20000;
        selected = Games.byId(in.getStringExtra("game") != null ? in.getStringExtra("game")
                : opened ? "gow1" : Prefs.get(this).getString(Prefs.LAST_GAME, "gow1"));
        cursorFree = android.os.SystemClock.uptimeMillis();
        Achievements.demoMode = games.demo != null;
        // The track card waits while the walkthrough or the opening is up (it would cover their words); it shows once they end.
        music = new Music(this, title -> {
            if (card == null || dimmed) return;
            if (tour != null || opening != null) { cardHeld = true; return; }
            if (cardFits()) card.show(title, Music.COLLECTION, true);
        });
        // Testing aid: "--es index <address>" reads the update list from somewhere else ("default" puts it back).
        String ixUrl = in.getStringExtra("index");
        if (ixUrl != null) { if (ixUrl.equals("default")) Prefs.get(this).edit().remove(Prefs.UPDATE_INDEX).apply(); else Prefs.get(this).edit().putString(Prefs.UPDATE_INDEX, ixUrl).apply(); }
        listenToHost();
        // At most twice a day, off the main thread. What it finds changes what the library says about a game
        // (one that can be downloaded is not one to wait for), so the screen is drawn again unless something is open on it.
        // The player's files are looked for straight away when the app may (Finder), so setup and the walkthrough can
        // say what was found.
        if (games.demo == null && Finder.allowed()) Finder.scan(this, () -> { if (!isFinishing() && Prefs.get(this).getBoolean(Prefs.TOUR_DONE, false)) AutoSetup.raamNow(this); });
        if (games.demo == null) Net.watch(this);   // back online: fetch what a first start offline could not
        if (games.demo == null) Packs.check(this, false, () -> {
            if (!isFinishing()) updateBadge();
            if (!isFinishing()) AutoPacks.kick(this);   // what is missing or newer comes by itself
            if (!isFinishing() && !dimmed && tour == null && dialogs != null && dialogs.getChildCount() == 0 && Packs.installing == 0) refresh();
            maybePromptUpdate();
            maybeNotice();
        });
        build();
        games.forget();
        UiFeedback.init(this);
        // The cursor moving under a controller press ticks (UiFeedback); a move from touch or code stays silent.
        android.view.ViewTreeObserver.OnGlobalFocusChangeListener ticks = (o, n) -> {
            if (n != null && o != null && android.os.SystemClock.uptimeMillis() - arrowAt < 250) UiFeedback.moved(this, arrowDevice);
        };
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener(ticks);
        if (deck != null) deck.getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener(ticks);
        String screen = in.getStringExtra("screen");
        boolean deep = screen != null && !screen.equals("library");
        show(new Screens.Library(this), false);
        // The opening: only on a plain cold start by the player. Never when a tool or a test asks for a screen or a
        // game, when the activity is only being rebuilt, when a game is running or has just ended (coming back from
        // play shows the Library directly), with Reduce motion, or on a software-drawn preview. "--es intro off"
        // switches it off for a start; "--es intro on" plays it again in a running process (design review).
        String introAsk = in.getStringExtra("intro");
        boolean plain = !deep && screen == null && games.demo == null && in.getStringExtra("play") == null && !in.hasExtra("end")
                && !in.hasExtra("game") && !in.hasExtra("soft");
        boolean afterPlay = hostedRunning(this) || System.currentTimeMillis() - Prefs.get(this).getLong(Prefs.SESSION_ENDED, 0) < 20000;
        boolean withOpening = "on".equals(introAsk) || (b == null && !Opening.played && plain && !afterPlay && !Ui.still() && !"off".equals(introAsk));
        // A first start goes straight into the walkthrough, over a library that has not been revealed yet; the opening
        // plays when the walkthrough ends, as the way into the launcher (owner, 2026-12-06).
        boolean firstRun = b == null && !deep && !"tour".equals(screen) && games.demo == null && in.getStringExtra("play") == null
                && !in.hasExtra("end") && !Prefs.get(this).getBoolean(Prefs.TOUR_DONE, false);
        if (firstRun) withOpening = false;
        Opening.played = true;
        if (reopen != null) {   // rebuilt from a settings page (interface size, effects): back on that page
            String page = reopen; reopen = null;
            quietTab = true; tab(TAB_SETTINGS); quietTab = false;
            go(new SettingsHub.Page(this, page));
        }
        if (deep) open(screen);
        else if (firstRun) { coldTour = withOpeningAfterTour = true; startTour(); }
        else if (withOpening) {
            opening = new Opening(this, root, dual ? deckRoot : null, () -> breach.intro(), () -> {
                opening = null;
                toMainAction();
                if (started && !dimmed) music.want(true);   // the menu music waits for the cue to finish
                root.postDelayed(this::maybePromptUpdate, 900);
                root.postDelayed(this::maybeNotice, 1500);
            });
        } else breach.intro();
        if ("dim".equals(screen)) root.postDelayed(() -> lightsDown(null), 600);
        // A first start gets the walkthrough once the ground has finished splitting; "--es screen tour" forces it.
        if (!firstRun && ("tour".equals(screen) || (!deep && games.demo == null && in.getStringExtra("play") == null
                && !Prefs.get(this).getBoolean(Prefs.TOUR_DONE, false))))
            root.postDelayed(this::startTour, "tour".equals(screen) ? 700 : withOpening ? 5900 : 1900);
        if ("show".equals(in.getStringExtra("news"))) root.postDelayed(() -> { if (!isFinishing()) WhatsNew.show(this); }, 2500);
        if (in.hasExtra("fit")) FitCheck.run(this, in.getStringExtra("fit"));   // release check
        if ("file".equals(in.getStringExtra("notice"))) root.postDelayed(() -> { if (!isFinishing()) Notice.showFile(this); }, 2500);
        play(in);
    }

    /**
     * For tools and tests: "--es play gow3" on the launch intent starts that game exactly as Play now does
     * (lights down, music out, low-memory mode), without depending on where the cursor happens to be.
     */
    private void play(Intent in) {
        if (in != null && in.hasExtra("end")) { in.removeExtra("end"); Journal.note("end requested", "by intent, game " + (endHosted(this) ? "ended" : "was not running")); }
        final String id = in == null ? null : in.getStringExtra("play");
        if (id == null || games.demo != null) return;
        in.removeExtra("play");
        root.postDelayed(() -> {
            Games.Game g = Games.byId(id);
            if (isFinishing() || !g.id.equals(id)) return;
            Journal.note("play requested", id + " by intent");
            launch(g);
        }, 900);
    }

    @Override protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        play(in);
        String screen = in.getStringExtra("screen");
        // From the panel over a game: the launcher is still dimmed at this point, so the form opens once it is up.
        if ("report".equals(screen)) {
            in.removeExtra("screen");
            final String game = in.getStringExtra("game") != null ? in.getStringExtra("game") : selected.id;
            root.postDelayed(() -> { if (!isFinishing()) PlayerReport.open(this, game); }, 900);
            return;
        }
        if (screen != null && !dimmed && tour == null && !screen.equals("library")) { in.removeExtra("screen"); open(screen); }
    }

    /**
     * Ends a game that runs inside this app (its own process), leaving the launcher up. Used by tools
     * ("--es end 1" on the launch intent) so nobody has to force-stop the whole app to stop a game.
     */
    /** True while a game hosted in this app (its own ":game" process) is running. */
    static boolean hostedRunning(android.content.Context c) {
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(ACTIVITY_SERVICE);
        java.util.List<android.app.ActivityManager.RunningAppProcessInfo> all = am == null ? null : am.getRunningAppProcesses();
        if (all != null) for (android.app.ActivityManager.RunningAppProcessInfo p : all)
            if (p.processName != null && p.processName.endsWith(":game")) return true;
        return false;
    }

    static boolean endHosted(android.content.Context c) {
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(ACTIVITY_SERVICE);
        java.util.List<android.app.ActivityManager.RunningAppProcessInfo> all = am == null ? null : am.getRunningAppProcesses();
        boolean any = false;
        if (all != null) for (android.app.ActivityManager.RunningAppProcessInfo p : all)
            if (p.processName != null && p.processName.endsWith(":game")) { android.os.Process.killProcess(p.pid); any = true; }
        return any;
    }

    /** Ends a hosted game's process only when it shows nothing: one left behind by a start that failed. */
    static boolean endHostedIdle(android.content.Context c) {
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(ACTIVITY_SERVICE);
        java.util.List<android.app.ActivityManager.RunningAppProcessInfo> all = am == null ? null : am.getRunningAppProcesses();
        boolean any = false;
        if (all != null) for (android.app.ActivityManager.RunningAppProcessInfo p : all)
            if (p.processName != null && p.processName.endsWith(":game")
                    && p.importance > android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) { android.os.Process.killProcess(p.pid); any = true; }
        return any;
    }

    private void build() {
        boolean soft = getIntent().hasExtra("soft");
        if (getIntent().hasExtra("pad")) Ui.padForced = true;
        if (getIntent().hasExtra("gpu")) { Device.gpuForced = getIntent().getStringExtra("gpu"); Device.ramForced = 12000; Device.again(); }
        if (soft && !GameArt.soft) { GameArt.soft = true; GameArt.trim(); GameArt.load(this); }
        ui = this;
        if (!getIntent().hasExtra("single")) {
            // Only a real built-in lower screen (see Displays): not a TV, a recorder's virtual display, or an output
            // a single-screen handheld lists with nothing plugged in.
            Display lower = Displays.lower(this);
            Journal.note("displays", Displays.describe(this));
            if (lower != null) try { deck = new Deck(lower); ui = deck.getContext(); dual = true; }
            catch (RuntimeException e) { deck = null; ui = this; }
        }
        wide = !dual && getResources().getConfiguration().screenWidthDp >= 600;
        // Pages split into two columns only with room for both: at 620 dp beside the rail each column was so narrow
        // that a one-line note wrapped to five or six lines. Narrower wide screens get one easy column.
        columns = wide && getResources().getConfiguration().screenWidthDp >= 840;

        root = new FrameLayout(this);
        breach = new BreachView(this);
        root.addView(breach, Kit.fill());
        shell = new FrameLayout(ui);
        String stageStyle = getIntent().getStringExtra("stage");
        // The stage: the picture full width with a slim rail under it. ("classic" and "rail" are kept for comparison.)
        railMode = "rail".equals(stageStyle) ? 1 : "classic".equals(stageStyle) ? 0 : 2;
        if (dual && railMode > 0) {
            // Design study: the picture above, everything written in an iron rail below it.
            LinearLayout rail = Kit.column(this);
            int[] iron = railMode == 1 ? new int[]{0xFF1B1615, 0xFF0F0C0C} : new int[]{0x00100C0C, 0xF2120E0E, 0xFF0F0C0C};
            rail.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, iron));
            rail.setClipChildren(false); rail.setClipToPadding(false);
            if (railMode == 1) {
                View seam = new View(this);
                seam.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{0xFF3A2A27, 0xFF8A5148, 0xFF3A2A27}));
                rail.addView(seam, new LinearLayout.LayoutParams(-1, Ui.dp(2)));
            }
            stageHero = Kit.column(this);
            stageHero.setClipChildren(false); stageHero.setClipToPadding(false);
            stageHero.setPadding(Ui.dp(28), Ui.dp(railMode == 1 ? 16 : 6), Ui.dp(28), Ui.dp(18));
            rail.addView(stageHero, new LinearLayout.LayoutParams(-1, -2));
            root.addView(rail, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            rail.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                breach.rail(railMode, railMode == 1 ? t : t + Ui.dp(60));
                // The music card sits just above the Details tab; an achievement card lands above that, so neither
                // crosses the title, the tagline, the buttons or the other.
                View keys = stageHero.findViewWithTag("stage:keys");
                int keysTop = t + Ui.dp(70);
                if (keys != null && keys.getHeight() > 0) {
                    int[] a = new int[2], o = new int[2];
                    keys.getLocationInWindow(a); root.getLocationInWindow(o);
                    keysTop = a[1] - o[1];
                }
                if (card != null && railMode == 2) {
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) card.getLayoutParams();
                    int want = root.getHeight() - keysTop - Ui.dp(3);    // the slab's foot 20dp above the tabs
                    if (lp.bottomMargin != want) { lp.bottomMargin = want; card.requestLayout(); }
                }
            });
            shell.addView(new DeckBackdrop(ui), Kit.fill());
        } else if (dual) {
            // Upper screen: the stage. The wordmark, the selected game, the art. Nothing to press up here.
            LinearLayout top = Kit.column(this);
            top.setPadding(Ui.dp(40), Ui.dp(26), Ui.dp(40), Ui.dp(30));
            TextView mark = Ui.display(this, "Emergence Native", Ui.locust ? 18 : 22, Ui.TEXT);
            mark.setLetterSpacing(Ui.locust ? 0.04f : 0.12f);
            top.addView(mark);
            stageHero = Kit.column(this);
            stageHero.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(stageHero, new LinearLayout.LayoutParams(Ui.dp(560), 0, 1));
            root.addView(top, Kit.fill());
            shell.addView(new DeckBackdrop(ui), Kit.fill());
        } else root.addView(shell, Kit.fill());

        host = new FrameLayout(ui);
        shell.addView(host, Kit.fill());
        nav = new LinearLayout(ui);
        nav.setOrientation(wide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(0xFF0E0C0C);
        nav.setGravity(wide ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER);
        String[] names = {T.t("Library"), T.t("Achievements"), T.t("Collectibles"), T.t("Storage"), T.t("Settings")};
        String[] glyphs = {Art.LIBRARY, Art.TROPHY, Art.TAG, Art.STORAGE, Art.SETTINGS};
        // A phone held sideways is about 410 dp tall: the full rail (about 470 dp) put the music switch off the
        // bottom of the screen. Short screens get a tighter rail with every control on it.
        final int tallDp = ui.getResources().getConfiguration().screenHeightDp;
        final boolean shortRail = wide && tallDp < 500;
        // Down to 360 dp (phones): the sections share what the emblem and the music switch leave (release check, 2026-12-28).
        final int railItem = shortRail ? Math.max(46, Math.min(66, (tallDp - 58 - 48) / 5)) : tallDp < 600 ? 70 : 74;
        if (wide) {
            Kit.Seal mark = new Kit.Seal(ui, Art.TALONS, Ui.BLOOD);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(shortRail ? 38 : 44), Ui.dp(shortRail ? 38 : 44));
            lp.topMargin = Ui.dp(shortRail ? 10 : 18); lp.bottomMargin = Ui.dp(shortRail ? 10 : 22);
            nav.addView(mark, lp);
        }
        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            LinearLayout item = new LinearLayout(ui);
            item.setOrientation(wide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER);
            item.setBackground(new Plate(Plate.NAV).cut(0));
            Kit.Glyph g = new Kit.Glyph(ui, glyphs[i], Ui.SECOND);
            item.addView(g, new LinearLayout.LayoutParams(Ui.dp(wide ? 24 : 20), Ui.dp(wide ? 24 : 20)));
            TextView t = Ui.medium(ui, names[i], wide ? 13 : 14, Ui.SECOND);
            if (wide) {
                // The rail is narrow: a long word ("Armazenamento") is set a little smaller on one line, never broken.
                t.setSingleLine(true);
                // 76 of the rail's 88 dp: "Achievements" at full size ran from edge to edge (seen on a tablet, 2026-12-26).
                float room = Ui.dpf(76), at = t.getPaint().measureText(names[i]);
                if (at > room) t.setTextSize(Math.max(9.5f, 13f * room / at));
            }
            t.setPadding(wide ? 0 : Ui.dp(10), wide ? Ui.dp(7) : 0, 0, 0);
            t.setGravity(Gravity.CENTER);
            item.addView(t, wide ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(-2, -2));
            item.setContentDescription(names[i]);
            if (i == TAB_SETTINGS) {
                // Updates waiting: a blood-red count beside the Settings tab, seen from every top-level screen.
                updateBadge = Ui.medium(ui, "", 12, 0xFFFFF4E6);
                updateBadge.setGravity(Gravity.CENTER);
                updateBadge.setMinWidth(Ui.dp(20)); updateBadge.setMinHeight(Ui.dp(20));
                updateBadge.setPadding(Ui.dp(5), 0, Ui.dp(5), 0);
                android.graphics.drawable.GradientDrawable chip = new android.graphics.drawable.GradientDrawable();
                chip.setColor(Ui.BLOOD_HOT); chip.setCornerRadius(Ui.dp(10));
                updateBadge.setBackground(chip);
                updateBadge.setVisibility(View.GONE);
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, Ui.dp(20));
                if (shortRail) { bp.topMargin = Ui.dp(-52); bp.bottomMargin = Ui.dp(32); bp.leftMargin = Ui.dp(36); }   // on the sign's corner, no height of its own
                else if (wide) bp.topMargin = Ui.dp(5); else bp.leftMargin = Ui.dp(8);
                item.addView(updateBadge, bp);
            }
            Kit.pressable(item);
            item.setOnClickListener(v -> tab(index));
            nav.addView(item, wide ? new LinearLayout.LayoutParams(-1, Ui.dp(railItem)) : new LinearLayout.LayoutParams(0, -1, 1));
            tabs[i] = item;
            tabLabels[i] = t;
        }
        // Moving the cursor along the sections changes section. Arriving in them from the page above does not:
        // the cursor lands on the section that is open, whichever one happened to be nearest.
        nav.getViewTreeObserver().addOnGlobalFocusChangeListener((old, now) -> {
            if (now == null || now.isInTouchMode()) return;
            int at = -1;
            for (int i = 0; i < tabs.length; i++) if (tabs[i] == now) at = i;
            if (at < 0 || at == tab) return;
            if (old != null && old.getParent() == nav) tab(at);
            else tabs[tab].requestFocus();
        });
        // Music on or off, one press away on every top-level screen (and Y on a controller, anywhere).
        FrameLayout note = new FrameLayout(ui);
        note.setBackground(new Plate(Plate.NAV).cut(0));
        musicOn = new Kit.Glyph(ui, Art.MUSIC_ON, Ui.SECOND);
        musicOff = new Kit.Glyph(ui, Art.MUSIC_OFF, Ui.MUTED);
        note.addView(musicOn, new FrameLayout.LayoutParams(Ui.dp(22), Ui.dp(22), Gravity.CENTER));
        note.addView(musicOff, new FrameLayout.LayoutParams(Ui.dp(22), Ui.dp(22), Gravity.CENTER));
        Kit.pressable(note);
        note.setOnClickListener(v -> toggleMusic());
        nav.addView(note, wide ? new LinearLayout.LayoutParams(-1, Ui.dp(shortRail ? 46 : 58)) : new LinearLayout.LayoutParams(Ui.dp(66), -1));
        musicItem = note;
        musicGlyph();
        if (wide && !shortRail) {
            View grow = new View(ui);
            nav.addView(grow, new LinearLayout.LayoutParams(1, 0, 1));
            TextView v = Ui.medium(ui, version(), 11, Ui.DIVIDER);
            v.setLetterSpacing(0.12f); v.setPadding(0, 0, 0, Ui.dp(16)); v.setGravity(Gravity.CENTER);
            nav.addView(v);
        }
        shell.addView(nav, wide ? new FrameLayout.LayoutParams(Ui.dp(88), -1)
                : new FrameLayout.LayoutParams(-1, Ui.dp(64), Gravity.BOTTOM));
        View edge = new View(ui);
        edge.setBackgroundColor(0xFF2B2321);
        shell.addView(edge, wide ? new FrameLayout.LayoutParams(Ui.dp(1), -1) : new FrameLayout.LayoutParams(-1, Ui.dp(1), Gravity.BOTTOM));
        if (wide) ((FrameLayout.LayoutParams) edge.getLayoutParams()).leftMargin = Ui.dp(88);
        else ((FrameLayout.LayoutParams) edge.getLayoutParams()).bottomMargin = Ui.dp(64);
        edge.setTag("edge");
        // The handheld's state, top right of the controls on every screen.
        FrameLayout.LayoutParams stp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        stp.topMargin = Ui.dp(wide ? 22 : 20); stp.rightMargin = Ui.dp(wide ? 30 : 18);
        strip = new StatusStrip(ui, false);
        shell.addView(strip, stp);
        // A page scrolled up: the line goes up with the page's header, so no row ever passes beneath the clock and
        // the battery. At the top of the page it is back in its corner.
        shell.getViewTreeObserver().addOnScrollChangedListener(this::stripPlate);
        dialogs = new FrameLayout(ui);
        shell.addView(dialogs, Kit.fill());
        // The cursor goes above the dialog layer: under it, a dialog's rows took the cursor with no ring to show
        // where it was, and a controller player could not tell what A would press (2026-12-08).
        shell.addView(new Kit.FocusRing(ui), Kit.fill());

        // The now-playing card: a corner of the upper screen (or of the one screen), under the lights-down veil.
        // With the rail along the foot of the stage, the card comes in from the right and rests just above the
        // Details tab (the rail's layout sets how high): clear of the tagline, the title and the buttons.
        // The upper screen's own scene for the lower screen's other sections (TopScene): over the stage, under the
        // music and unlock cards.
        boolean railed = dual && railMode == 2;
        card = new NowPlaying(this, music, railed || (!dual && wide));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2,
                railed ? Gravity.BOTTOM | Gravity.RIGHT : dual ? Gravity.BOTTOM | Gravity.LEFT : wide ? Gravity.TOP | Gravity.RIGHT : Gravity.TOP | Gravity.LEFT);
        // One screen: under the clock and battery, not over them (owner, 2026-12-25). The card has 23 dp of room above its plate.
        cp.setMargins(Ui.dp(dual ? 28 : 6), Ui.dp(dual ? 2 : wide ? 33 : 31), Ui.dp(railed ? 20 : 12), Ui.dp(railed ? 150 : dual ? 22 : 0));
        root.addView(card, cp);
        // Over the music card (it belongs to the stage and would cross a scene's writing), under the unlock card.
        if (dual) {
            TopScene.snap = soft;
            TopScene.probe = getIntent().getFloatExtra("topcut", -1f);   // preview aids: hold the cut at a moment,
            topScene = new TopScene(this);
            topScene.preset(getIntent().getIntExtra("topfrom", 0));      // coming from this section
            root.addView(topScene, Kit.fill());
        }
        // Achievement unlocks: the same kind of card, bigger, from the other side.
        unlock = new UnlockCard(this);
        // High and centred, where the games put it over their own picture (and clear of the music card below).
        FrameLayout.LayoutParams unp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        unp.topMargin = Ui.dp(12);
        root.addView(unlock, unp);

        blackTop = new View(this);
        blackTop.setBackgroundColor(0xFF000000);
        blackTop.setAlpha(0);
        blackTop.setVisibility(View.GONE);
        root.addView(blackTop, Kit.fill());
        // Preview aid: some emulators' GPU translation crashes on hardware drawing; this draws in software.
        if (soft) root.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setContentView(root);
        Ui.calm(getWindow());
        if (dual) {
            deckRoot = new FrameLayout(ui);
            deckRoot.setBackgroundColor(0xFF000000);
            deckRoot.addView(shell, Kit.fill());
            if (soft) deckRoot.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
            deck.setContentView(deckRoot);
            try {
                if (getIntent().hasExtra("deckfails")) throw new IllegalStateException("asked for");   // testing aid
                deck.show();
                Ui.calm(deck.getWindow());
            } catch (RuntimeException e) {
                // The second display is gone or takes no window (a desktop mode does this): everything on one screen.
                Journal.note("displays", "lower screen refused: " + e);
                try { deck.dismiss(); } catch (RuntimeException ignored) {}
                deck = null; deckRoot = null; topScene = null; dual = false;
                getIntent().putExtra("single", "1");
                build();
            }
        }
    }

    /**
     * A newer launcher on the release page: say so with the update prompt, but only at a quiet moment (no game, no
     * opening, no walkthrough or first start, nothing else open, no pack installing). Otherwise it waits for the
     * next check or the next start; the Settings badge shows it either way.
     */
    void maybePromptUpdate() {
        if (isFinishing() || isDestroyed() || games.demo != null || dimmed || opening != null || tour != null) return;
        // A first start is included (owner, 2026-12-05): someone who installed an older download is offered the new
        // one before the walkthrough, which waits for the prompt (startTour).
        if (dialogs == null || dialogs.getChildCount() > 0 || Packs.installing > 0) return;
        if (!UpdatePrompt.due(this, Packs.index) || hostedRunning(this)) return;
        // Automatic downloads with an update Android takes without asking: no question at all, it goes in when the
        // launcher is next put away (LauncherUpdate.putAway).
        if (!LauncherUpdate.needsQuestion(this)) return;
        // With automatic downloads on, the question waits for the download, so "Update now" is a single press.
        if (LauncherUpdate.auto(this) && !LauncherUpdate.ready(Packs.index)) return;
        UpdatePrompt.show(this, Packs.index);
    }

    /**
     * News from the project in the update list (Notice): shown once, at the same kind of quiet moment as the update
     * prompt, and behind everything that matters more: the walkthrough, the performance note, the update note, a
     * waiting crash report and a launcher update that is still to be offered.
     */
    void maybeNotice() {
        if (isFinishing() || isDestroyed() || !started || games.demo != null || dimmed || opening != null || tour != null) return;
        if (dialogs == null || dialogs.getChildCount() > 0 || Packs.installing > 0 || hostedRunning(this)) return;
        android.content.SharedPreferences p = Prefs.get(this);
        if (!p.getBoolean(Prefs.TOUR_DONE, false) || !p.getBoolean(Prefs.PERF_NOTICE, false)) return;
        if (WhatsNew.pending(this) || reports.pending() != null || UpdatePrompt.due(this, Packs.index)) return;
        Notice n = Notice.due(this);
        if (n != null) Notice.show(this, n);
        else if (Feedback.due(this)) Feedback.open(this, true);
    }

    String version() {
        try { return "v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException e) { return ""; }
    }

    /** Space a top-level screen must leave for the navigation: left on wide windows, bottom on narrow ones. */
    int navInset() { return wide ? Ui.dp(88) : Ui.dp(64); }

    /** Where the emergence hole sits: each screen chooses on one screen; on two it owns the stage. */
    void scene(Screens.Screen s) {
        android.graphics.Bitmap own = GameArt.bg(selected);
        breach.backdrop(own != null ? own : GameArt.menu(selected), own != null);
        if (dual) stagePower(1f);
        else {
            // Only the library of one wide screen turns the picture into a stage; every other screen has the plain scene.
            breach.rail(0, 0); breach.fires(null); breach.figures(null); breach.scrim(false);
            s.scene(breach);
        }
    }

    /**
     * One wide screen, library in front: if the game has a picture it fills the screen at full strength, with its
     * mapped sparks, shaded at the top and the foot so the controls read. False when there is no picture.
     */
    boolean singleRail(Games.Game g) {
        if (GameArt.bg(g) == null) return false;
        breach.fires(GameArt.fires(g));
        breach.figures(GameArt.figures(g));
        breach.rail(2, breach.getHeight() > 0 ? breach.getHeight() : getResources().getDisplayMetrics().heightPixels);
        breach.scrim(true);
        breach.scene(0.6f, 1.14f, 110, 1f, 0f, g.kind, g.tint);
        return true;
    }

    /**
     * The upper screen's scene at a given strength. With the game's own picture up there the light and the
     * embers come from below the picture; without one the emergence hole sits beside the title.
     */
    void stagePower(float power) {
        boolean own = GameArt.bg(selected) != null;
        if (railMode > 0) {
            breach.fires(own ? GameArt.fires(selected) : null);
            breach.figures(own ? GameArt.figures(selected) : null);
            breach.scene(own ? 0.6f : 0.5f, own ? 1.14f : 0.34f, own ? 110 : 80, power, 0f, selected.kind, selected.tint);
            return;
        }
        breach.scene(own ? 0.6f : 0.77f, own ? 1.14f : 0.5f, 110, power, own ? 1f : 0.9f, selected.kind, selected.tint);
    }

    /** Upper screen in dual mode: the selected game, large, with its state. */
    int railMode;

    /** One of the two weighted tabs of the rail: the controller button on an iron plate, with what it does. */
    View railTab(String key, String label, boolean main) {
        LinearLayout tab = new LinearLayout(this);
        tab.setGravity(Gravity.CENTER_VERTICAL);
        tab.setBackground(new Plate(main ? Plate.PRIMARY : Plate.SECONDARY));
        tab.setPadding(Ui.dp(14), 0, Ui.dp(24), 0);
        tab.setMinimumWidth(Ui.dp(main ? 170 : 135));
        tab.addView(new PadButton(this, key), new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
        // The heading face, as on the lower screen's buttons.
        TextView t = Ui.display(this, label, Ui.locust ? 13.5f : 17, Ui.TEXT);
        t.setLetterSpacing(Ui.locust ? 0.05f : 0.08f);
        t.setPadding(Ui.dp(12), 0, 0, 0);
        tab.addView(t);
        tab.setLayoutParams(new LinearLayout.LayoutParams(-2, Ui.dp(58)));
        return tab;
    }

    // The rail as built, so a change of game updates it in place: the frame stays still (owner, 2026-12-09).
    private TextView railTitle, railA, railX;
    private LinearLayout railState;
    private int railBuilt = -1;
    private String railStateKey;
    private Games.Game railGame;

    private void fillState(LinearLayout state, Games.Status st) {
        state.removeAllViews();
        state.addView(Kit.status(this, st.label(), st.color(), st.busy()));
        if (st.badge() != null) { View chip = Kit.chip(this, st.badge(), Ui.WARN); state.addView(chip); Ui.margins(chip, 12, 0, 0, 0); }
    }

    /** The rail is up already: only what belongs to the game changes. False when it has to be built. */
    private boolean railUpdate(Games.Game g, Games.Status st, boolean animate) {
        if (railBuilt != railMode || railTitle == null || railTitle.getParent() == null || stageHero.findViewWithTag("stage:id") == null) return false;
        if (railMode == 2 && g != railGame && stageHero.getChildCount() > 0 && stageHero.getChildAt(0) instanceof Tagline) {
            View old = stageHero.getChildAt(0);
            ViewGroup.LayoutParams lp = old.getLayoutParams();
            stageHero.removeViewAt(0);
            Tagline line = new Tagline(this, g.tagline, 19);   // comes in as it appears: forged with the name on a change
            stageHero.addView(animate ? line.forged() : line, 0, lp);
        }
        RailSwap.title(railTitle, g.title.replace(":", ""), animate);
        String key = RailSwap.key(st);
        if (!key.equals(railStateKey)) { railStateKey = key; final LinearLayout s = railState; RailSwap.group(s, () -> fillState(s, st), animate); }
        RailSwap.text(railA, st.action(), animate);
        RailSwap.text(railX, Screens.secondaryLabel(st), animate);
        railGame = g;
        stageKeys();
        return true;
    }

    /** The rail's contents for the selected game (design study). */
    private void stageRail(Games.Game g, Games.Status st, boolean animate) {
        if (railUpdate(g, st, animate)) return;
        stageHero.removeAllViews();
        // The poster line, stamped across the foot of the picture where it meets the rail.
        if (railMode == 2) {
            View line = new Tagline(this, g.tagline, 19);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.leftMargin = -Ui.dp(8); tp.bottomMargin = Ui.dp(2);
            stageHero.addView(line, tp);
        }
        LinearLayout id = new LinearLayout(this);
        id.setGravity(Gravity.CENTER_VERTICAL);
        // Tall enough for the one name that takes two lines, for every game: the rail, the tagline and the
        // cards above it then never move when the selection changes.
        if (railMode == 2) id.setMinimumHeight(Ui.dp(Ui.locust ? 108 : 122));
        Kit.Seal seal = new Kit.Seal(this, Art.TALONS, Ui.BLOOD);
        id.addView(seal, new LinearLayout.LayoutParams(Ui.dp(46), Ui.dp(46)));
        LinearLayout names = Kit.column(this);
        names.setPadding(Ui.dp(13), 0, 0, 0);
        TextView crumb = Ui.eyebrow(this, "Emergence Native", Ui.MUTED);
        crumb.setTextSize(Ui.locust ? 8.5f : 11);
        names.addView(crumb);
        TextView title = Ui.display(this, g.title.replace(":", ""), Ui.locust ? 25 : 30, Ui.TEXT);
        title.setShadowLayer(Ui.dp(8), 0, Ui.dp(2), 0xE6000000);
        title.setPadding(0, Ui.dp(3), 0, 0);
        names.addView(title);
        id.setTag("stage:id");   // where the logo leaves from when the game starts (Splash)
        LinearLayout state = new LinearLayout(this);
        state.setGravity(Gravity.CENTER_VERTICAL);
        fillState(state, st);
        Kit.add(names, state, -2, -2, 5);
        id.addView(names, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout keys = new LinearLayout(this);
        keys.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout aTab0 = (LinearLayout) railTab("A", st.action(), true);
        keys.addView(aTab0);
        LinearLayout x = (LinearLayout) railTab("X", Screens.secondaryLabel(st), false);
        keys.addView(x);
        railTitle = title; railState = state; railA = (TextView) aTab0.getChildAt(1); railX = (TextView) x.getChildAt(1);
        RailSwap.given(railTitle, g.title.replace(":", "")); RailSwap.given(railA, st.action()); RailSwap.given(railX, Screens.secondaryLabel(st));
        railBuilt = railMode; railStateKey = RailSwap.key(st); railGame = g;
        Ui.margins(x, 12, 0, 0, 0);
        keys.setTag("stage:keys");
        // Built already in the state the current screen wants (prompts only on the Library): built visible and then
        // faded out, they flashed on the upper screen each time a deeper page opened.
        final boolean onLibrary = !stack.isEmpty() && stack.get(stack.size() - 1) instanceof Screens.Library;
        keys.setAlpha(onLibrary ? 1f : 0f);
        if (railMode == 1) {
            // Identity above; below it the notification slot (the music card arrives there) and the two tabs.
            stageHero.addView(id);
            LinearLayout util = new LinearLayout(this);
            util.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            util.addView(keys);
            Kit.add(stageHero, util, -1, Ui.dp(96), 12);
        } else {
            id.addView(keys);
            stageHero.addView(id);
        }
        stageKeys();
        // A change of game: the name slides in, its state follows, and the red tab lands with a small blow.
        if (animate && !Ui.still()) {
            title.setAlpha(0f); title.setTranslationX(-Ui.dp(26));
            title.animate().alpha(1f).translationX(0).setDuration(220).setInterpolator(Ui.OUT).start();
            state.setAlpha(0f); state.setTranslationX(-Ui.dp(14));
            state.animate().alpha(1f).translationX(0).setStartDelay(40).setDuration(200).setInterpolator(Ui.OUT).start();
            if (onLibrary) {
                View aTab = keys.getChildAt(0);
                aTab.setScaleX(1.06f); aTab.setScaleY(1.06f); aTab.setAlpha(0.4f);
                aTab.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(20).setDuration(200).setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
                x.setAlpha(0.4f);
                x.animate().alpha(1f).setStartDelay(70).setDuration(160).start();
            }
        }
    }

    void stage(Games.Game g, Games.Status st, boolean animate) {
        if (!dual) return;
        if (railMode > 0) { stageRail(g, st, animate); return; }
        stageHero.removeAllViews();
        stageHero.addView(Ui.eyebrow(this, T.t("Your library"), Ui.ACCENT_TEXT));
        TextView title = Ui.display(this, g.title.replace(":", ""), Ui.locust ? 38 : 46, Ui.TEXT);
        title.setShadowLayer(Ui.dp(14), 0, Ui.dp(2), 0xE6000000);
        Kit.add(stageHero, title, -2, -2, 10);
        LinearLayout state = new LinearLayout(this);
        state.setGravity(Gravity.CENTER_VERTICAL);
        state.addView(Kit.status(this, st.label(), st.color(), st.busy()));
        if (st.badge() != null) {
            View chip = Kit.chip(this, st.badge(), Ui.WARN);
            state.addView(chip);
            Ui.margins(chip, 14, 0, 0, 0);
        }
        Kit.add(stageHero, state, -2, -2, 16);
        if (st.note != null) {
            TextView note = Ui.text(this, st.note, 16, Ui.SECOND);
            note.setMaxWidth(Ui.dp(440));
            Kit.add(stageHero, note, -2, -2, 10);
        }
        // The tagline is the poster line: struck across under everything else.
        Kit.add(stageHero, new Tagline(this, g.tagline, 21), -2, -2, 14);
        // The eyes are up here: what the buttons do for this game, large, on a dark band that fades out to the
        // right so it reads over any backdrop without boxing it in. The lower screen carries no buttons of its own.
        LinearLayout keys = new LinearLayout(this);
        keys.setGravity(Gravity.CENTER_VERTICAL);
        keys.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xD9100B0B, 0x99100B0B, 0x00100B0B}));
        keys.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(72), Ui.dp(12));
        View accent = new View(this);
        accent.setBackgroundColor(Ui.BLOOD_HOT);
        keys.addView(accent, new LinearLayout.LayoutParams(Ui.dp(3), Ui.dp(44)));
        Ui.margins(accent, 0, 0, 16, 0);
        keys.addView(Kit.prompt(this, "A", st.action(), true));
        View gap = new View(this);
        gap.setBackgroundColor(0x40F3E9D8);
        keys.addView(gap, new LinearLayout.LayoutParams(Ui.dp(1), Ui.dp(28)));
        Ui.margins(gap, 26, 0, 26, 0);
        keys.addView(Kit.prompt(this, "X", Screens.secondaryLabel(st), false));
        keys.setTag("stage:keys");
        Kit.add(stageHero, keys, -2, -2, 26);
        ((LinearLayout.LayoutParams) keys.getLayoutParams()).leftMargin = -Ui.dp(16);
        stageKeys();
        if (animate) Ui.stagger(stageHero, 60);
    }

    /** The button line on the upper screen means the library's buttons: shown only while the library is in front. */
    private void stageKeys() {
        if (stageHero == null) return;
        View k = stageHero.findViewWithTag("stage:keys");
        if (k == null) return;
        boolean library = !stack.isEmpty() && stack.get(stack.size() - 1) instanceof Screens.Library;
        k.animate().cancel();
        k.animate().alpha(library ? 1f : 0f).setDuration(Ui.ms(160)).start();
    }

    /** Upper screen in dual mode, handed to a screen that needs all of it (an install in progress). */
    void stageView(View v) {
        if (!dual) return;
        stageHero.removeAllViews();
        stageHero.addView(v);
        Ui.stagger(stageHero, 60);
    }

    // ---- Installing a game ----

    private static final int PICK_FOLDER = 41, PICK_FILE = 42;
    private Games.Game picking;
    private java.util.function.Consumer<android.net.Uri> picked;

    /** One file of the player's choosing, read-only, handed to the caller. */
    void pickFile(java.util.function.Consumer<android.net.Uri> then) {
        picked = then;
        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_FILE); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, T.t("This device has no file picker."), Toast.LENGTH_LONG).show(); }
    }

    /** The player chooses the folder with their own game files; the game's install code takes it from there. */
    void pickFolder(Games.Game g) {
        picking = g;
        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, T.t("This device has no file picker."), Toast.LENGTH_LONG).show(); }
    }

    private static final int PICK_TREE = 43, PICK_IMAGE = 44;

    /** What to do once the player's files have been looked for (after "All files access" was switched on). */
    Runnable afterFind;

    /** The player chooses their disc image (.iso); the game's install code reads it in place. */
    void pickImage(Games.Game g) {
        picking = g;
        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), PICK_IMAGE); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, T.t("This device has no file picker."), Toast.LENGTH_LONG).show(); }
    }

    /** A folder of the player's choosing that the launcher may read and write from now on (backups, saves in and out). */
    /**
     * A picker of the launcher's own is in front (a file, a folder). It covers the upper screen like a game does, and
     * the lower screen dims for it all the same, but coming back from it is not coming back from a game: the page the
     * player was on stays (it fell back to the Library, 2026-12-06 backup test).
     */
    private boolean ownPicker, pickerOut;

    @Override public void startActivityForResult(Intent intent, int request, android.os.Bundle options) {
        ownPicker = true;         // for every page we open, a game too: startActivity comes through here
        pickerOut = request >= 0 || tour != null;  // only one we wait for an answer from, or one the walkthrough opened
        super.startActivityForResult(intent, request, options);
    }

    void pickTree(java.util.function.Consumer<android.net.Uri> then) {
        picked = then;
        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), PICK_TREE); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, T.t("This device has no file picker."), Toast.LENGTH_LONG).show(); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_TREE) {
            final java.util.function.Consumer<android.net.Uri> then = picked;
            picked = null;
            if (result != RESULT_OK || data == null || data.getData() == null || then == null) return;
            final android.net.Uri tree = data.getData();
            try { getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); }
            catch (SecurityException ignored) {}
            root.post(() -> then.accept(tree));   // after the screen has come back
            return;
        }
        if (request == PICK_FILE) {
            java.util.function.Consumer<android.net.Uri> then = picked;
            picked = null;
            if (result == RESULT_OK && data != null && data.getData() != null && then != null) then.accept(data.getData());
            return;
        }
        Games.Game g = picking;
        picking = null;
        if ((request != PICK_FOLDER && request != PICK_IMAGE) || result != RESULT_OK || data == null || data.getData() == null || g == null) return;
        Install.Worker w = Install.worker(g);
        if (w == null) return;
        try { getContentResolver().takePersistableUriPermission(data.getData(), Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (SecurityException ignored) {}
        // Step 2 of 2 comes next: the title update file, asked for on its own (TitleUpdateFlow).
        final android.net.Uri folder = data.getData();
        root.post(() -> TitleUpdateFlow.afterFolder(this, g, folder));
    }

    /** Settings and design review: the install screen running on made-up numbers. Nothing is read or copied. */
    void previewInstall(Games.Game g) {
        Install.Job j = Install.job;
        if (j == null || !j.running()) Install.start(this, g, null, Install.PREVIEW, true);
        go(new InstallScreen(this, Install.job.game));
    }

    // ---- Navigation ----

    private boolean quietTab;
    /** A settings page to open as the window is rebuilt (SettingsHub sets it just before recreate()). */
    static String reopen;

    void tab(int index) { tab(index, index > tab); }

    /**
     * LB and RB: the section before or after this one. Past either end it goes around (owner, 2026-12-26), sliding the
     * way the player is moving; a held button stops at the end, so it does not spin through the sections.
     */
    private void turn(int by, boolean held) {
        int to = tab + by;
        if (to < 0 || to >= tabs.length) { if (held) return; to = to < 0 ? tabs.length - 1 : 0; }
        tab(to, by > 0);
    }

    private void tab(int index, boolean forward) {
        if (index == tab && stack.size() == 1) return;
        tab = index;
        if (!quietTab) { if (topScene != null && topScene.willTear(index)) UiFeedback.tore(this); else UiFeedback.tabbed(this); }
        stack.clear();
        host.removeAllViews();
        Screens.Screen s = index == TAB_LIBRARY ? new Screens.Library(this) : index == TAB_ACHIEVEMENTS ? new AchievementsHub(this)
                : index == TAB_COLLECTIBLES ? new CollectiblesHub(this) : index == TAB_STORAGE ? new Screens.Storage(this) : new Screens.Settings(this);
        show(s, forward);
    }

    void go(Screens.Screen s) { show(s, true); }

    /** Achievements: the game under the cursor (null = none), for the wall on the upper screen. */
    void achievementGame(Games.Game g) { if (topScene != null) topScene.wallFocus(g == null ? 0 : g.tint); }

    /** Collectibles: the game under the cursor (null = none): its tags brighten, and its next one hangs on the chain. */
    void collectibleGame(Games.Game g) { if (topScene != null) { topScene.wallFocus(g == null ? 0 : g.tint); topScene.tagHero(g); } }

    /**
     * A found collectible's text. With two screens it is a page on the upper one and stays there (true) until closed
     * or another is opened; with one screen it is a sheet in the dialog layer (false).
     */
    boolean readCollectible(Collectibles.Item it, CollectibleLore.Entry e) {
        if (topScene != null) {
            topScene.document(it.name + (it.chapterName.isEmpty() ? "" : "  ·  " + it.chapterName), e.title, e.body, CollectiblePage.kind(it, e), CollectiblePage.shape(e));
            return true;
        }
        View[] shut = new View[1];
        int roomDp = ui.getResources().getConfiguration().screenHeightDp - 250;
        dialog(CollectiblePage.sheet(ui, it, e, roomDp, this::closeDialog, shut), shut[0]);
        return false;
    }

    void closeCollectible() { if (topScene != null) topScene.document(null, null, null); }

    /** Achievements: the one under the cursor inside a game, to hang on the chain above; null = the latest unlock. */
    void achievementFocus(Games.Game g, Achievements.Item it) {
        if (topScene == null) return;
        if (it == null) { topScene.hero(null, null, null, null, 0, null); return; }
        boolean got = it.at != 0, secret = !got && it.secret();
        String caption = got ? T.t("Earned") : it.progress() > 0f ? T.t("In progress") : T.t("Locked");
        String line = secret ? T.t("A secret: earn it to see what it was") : got || it.lockedText.isEmpty() ? it.text : it.lockedText;
        if (got && it.at > 1) caption += "  ·  " + java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(new java.util.Date(it.at));
        else if (!got && it.need > 0) caption += "  ·  " + it.have + " / " + it.need;
        android.graphics.Bitmap pic = it.icon != null && !secret ? AchievementsScreen.icon(it.icon) : null;
        topScene.hero(caption, secret ? T.t("Secret achievement") : it.label, line, it.score + " G", got ? g.tint : 0xFF5A4E48, pic);
    }

    /** The crate under the cursor on Storage, for the stores on the upper screen; -1 = none. */
    void storeFocus(int game) { if (topScene != null) topScene.storeFocus(game); }

    /** The Settings plate under the cursor (or its page), for the mechanism on the upper screen; null = the whole setup. */
    void settingsFocus(final String id) {
        if (topScene == null) return;
        if (id == null) topScene.focus(null, null, null);
        else topScene.focus(SettingsHub.title(id), () -> SettingsHub.readout(this, id), SettingsHub.motif(id));
    }

    /**
     * Design review: "--es screen doc:ring" (or blade, hammer, medal, coins, notes, frame, stone, metal, plan, tag,
     * hand, typed) puts a made-up collectible of that look on the upper screen. The words are ours, not a game's.
     */
    private void previewDoc(String shape) {
        if (topScene == null) return;
        int kind = shape.equals("tag") ? CollectiblePage.TAG : shape.equals("hand") ? CollectiblePage.HAND : shape.equals("typed") ? CollectiblePage.TYPED
                : shape.equals("plan") ? CollectiblePage.BLUEPRINT : shape.equals("stone") || shape.equals("metal") ? CollectiblePage.PLATE : CollectiblePage.OBJECT;
        String body = kind == CollectiblePage.TAG ? "Recovered in Trial By Fire (Act 1).\nFirst small yard, by low wall."
                : "A sample line to judge the size and weight of the lettering by, long enough to wrap onto a second line.\n\n"
                + "And a second paragraph, shorter, so the spacing between paragraphs can be seen as well.";
        topScene.document("Sample  ·  Design review", kind == CollectiblePage.TAG ? "COG Tag 4" : "A sample " + shape, body, kind, shape);
    }

    void open(String name) {
        if (name.startsWith("doc:")) { tab(TAB_COLLECTIBLES); final String shape = name.substring(4); root.postDelayed(() -> previewDoc(shape), 1200); return; }
        switch (name) {
            case "game": go(new Screens.GameOptions(this, selected)); break;
            case "setup": go(new Screens.Setup(this, selected)); break;
            case "storage": tab(TAB_STORAGE); break;
            case "saves": tab(TAB_STORAGE); go(new SavesScreen(this)); break;
            case "tour": break;
            case "unlock": root.postDelayed(this::previewUnlock, 900); break;
            case "updates": tab(TAB_SETTINGS); go(new UpdatesScreen(this)); break;
            case "settings": tab(TAB_SETTINGS); break;
            case "ingame": {
                String hud = getIntent().getStringExtra("hud");
                try { SettingsHub.previewHud = hud == null ? 0 : Math.max(0, Math.min(3, Integer.parseInt(hud))); } catch (NumberFormatException e) { SettingsHub.previewHud = 0; }
                tab(TAB_SETTINGS); go(new SettingsHub.Page(this, SettingsHub.PLAYING));
                break;
            }
            case "feedback-thanks": root.postDelayed(() -> Feedback.thanks(this, true), 900); break;   // design review
            case "feedback-dump": Feedback.dump(this); break;   // tools: nothing is sent
            case "feedback": root.postDelayed(() -> Feedback.open(this, false), 900); break;
            case "buttons": tab(TAB_SETTINGS); go(new ButtonsPage(this)); break;
            // Preview aid: the driver list or the download list, once the update list has been read.
            case "driver": tab(TAB_SETTINGS); Packs.check(this, true, () -> Screens.driverDialog(this)); break;
            case "drivers": tab(TAB_SETTINGS); Packs.check(this, true, () -> Screens.driverOffers(this)); break;
            case "hub": tab(TAB_ACHIEVEMENTS); break;
            case "tags": tab(TAB_COLLECTIBLES); break;
            case "exit": root.postDelayed(this::exitPrompt, 900); break;
            case "crash": go(new Screens.GameOptions(this, selected)); Screens.crashDialog(this, selected); break;
            case "perf": Screens.perfPreview(this); break;
            case "report": PlayerReport.open(this, selected.id); break;
            case "report-dump": {   // tools: the report as it would be sent, written to the app's own folder; nothing is sent
                final android.content.Context app = getApplicationContext();
                final String id = selected.id;
                new Thread(() -> {
                    try {
                        java.io.File out = new java.io.File(app.getExternalFilesDir(null), "report-test.json");
                        try (java.io.FileOutputStream o = new java.io.FileOutputStream(out)) {
                            o.write(PlayerReport.build(app, reports, id, "graphics", "Test note from the tools. Ünïcode ok.", null, null).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        }
                        Journal.note("report dump", out.length() + " bytes");
                    } catch (Exception e) { Journal.note("report dump failed", e.getClass().getSimpleName()); }
                }, "report-dump").start();
                break;
            }
            case "end": go(new Screens.GameOptions(this, selected)); Screens.endDialog(this, selected); break;
            case "update-prompt": {   // design review: the prompt with a made-up release (Update now fails harmlessly: no address)
                Packs.Index ix = new Packs.Index();
                ix.launcherVersion = "0.4"; ix.launcherCode = Integer.MAX_VALUE; ix.launcherSize = 29_000_000L;
                ix.launcherUrl = "https://localhost/none.apk"; ix.launcherSha = "";
                ix.launcherNotes = getIntent().hasExtra("notes") ? getIntent().getStringExtra("notes") : T.t("Smoother Gears 2 cutscenes, fewer pop-ins in Judgment, and a fresh look for the lower screen.");
                UpdatePrompt.show(this, ix);
                break;
            }
            case "lower": Screens.previewLower(this, selected, false); break;
            case "panel": Screens.previewLower(this, selected, true); break;
            case "overlay": Screens.previewOverlay(this, selected); break;
            case "install": previewInstall(selected); break;
            // Design review of the two title-update dialogs. With no folder chosen, nothing is installed.
            case "tu-step": root.postDelayed(() -> TitleUpdateFlow.afterFolder(this, selected, null), 900); break;
            case "tu-later": root.postDelayed(() -> TitleUpdateFlow.addLater(this, selected), 900); break;
            case "achievements": go(new AchievementsScreen(this, selected)); break;
            // Design review of the add-on screens. The question and the offer are shown as they would be; their
            // buttons only close them (nothing is saved, nothing is installed).
            case "addons": go(new AddonsScreen(this, selected)); break;
            case "addons-ask": root.postDelayed(() -> askAddons(true), 900); break;
            case "addons-offer": root.postDelayed(() -> { offerPreview = true; offerAddons(); }, 900); break;
            case "collectibles": tab(TAB_COLLECTIBLES); go(new CollectiblesScreen(this, selected)); break;
            default: break;
        }
    }

    private void show(Screens.Screen s, boolean forward) {
        final View old = host.getChildCount() > 0 ? host.getChildAt(host.getChildCount() - 1) : null;
        stack.add(s);
        if (card != null && !cardFits()) card.away();   // a page other than the Library: the card would lie on it
        View v = s.view();
        host.addView(v, Kit.fill());
        scene(s);
        if (dual && !(s instanceof InstallScreen)) stage(selected, games.status(selected), false);
        if (topScene != null) topScene.show(tab);
        boolean top = s.top();
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setSelected(i == tab);
            // Four sections do not fit a narrow bar with every name spelled out: the open one is named, the rest are signs.
            if (!wide) {
                tabLabels[i].setVisibility(i == tab ? View.VISIBLE : View.GONE);
                ((LinearLayout.LayoutParams) tabs[i].getLayoutParams()).weight = i == tab ? 2.4f : 1f;
                tabs[i].requestLayout();
            }
        }
        float away = wide ? -Ui.dp(96) : 0, down = wide ? 0 : Ui.dp(72);
        View edge = shell.findViewWithTag("edge");
        nav.animate().translationX(top ? 0 : away).translationY(top ? 0 : down).alpha(top ? 1 : 0)
                .setDuration(Ui.ms(190)).setInterpolator(Ui.OUT).start();
        edge.animate().alpha(top ? 1 : 0).setDuration(Ui.ms(150)).start();
        for (View t : tabs) t.setFocusable(top);
        musicItem.setFocusable(top);
        // The status line stays on every screen: on a handheld it is the only clock there is. Headers leave it room.
        strip.animate().alpha(1f).setDuration(Ui.ms(200)).start();
        // On the narrow lower screen a deeper screen's header needs most of the width: time and battery only there.
        ((StatusStrip) strip).compact(dual && !top);
        ((StatusStrip) strip).plate(false);   // a new page opens at its top
        strip.setTranslationY(0);
        root.postDelayed(this::stripPlate, Ui.ms(300));   // once the old page has gone
        stageKeys();
        if (old != null) {
            old.animate().cancel();
            old.animate().alpha(0).translationX(Ui.dp(forward ? -28 : 28)).setDuration(Ui.ms(95)).setInterpolator(Ui.IN)
                    .withEndAction(() -> host.removeView(old)).start();
        }
        // Snappy (owner, 2026-12-06: "BUTTERY smooth, like almost oddly fast and responsive"): the new page is
        // moving within a frame of the press and settled in about a fifth of a second.
        if (!Ui.still() && old != null) {
            v.setAlpha(0); v.setTranslationX(Ui.dp(forward ? 30 : -30));
            v.animate().alpha(1).translationX(0).setStartDelay(16).setDuration(210).setInterpolator(Ui.OUT).start();
        }
        s.entered(old == null);
        // Keep the cursor on the rail while the player is walking along it; otherwise land on the screen's main action.
        // On the rail the cursor follows the open section (L1/R1 used to leave it on the tab it started from), and
        // a page without a main action still takes the cursor, so it never stays on the page that is going away.
        v.post(() -> {
            if (dialogs.getChildCount() > 0) return;
            if (nav.hasFocus() && top) { if (!tabs[tab].hasFocus()) tabs[tab].requestFocus(); return; }
            s.focus();
            View f = uiFocus();
            if (!v.isInTouchMode() && (f == null || (old != null && isInside(f, old)))) {
                if (!v.requestFocus(View.FOCUS_DOWN) && top) tabs[tab].requestFocus();
            }
        });
    }

    boolean back() {
        if (dialogs.getChildCount() > 0) { closeDialog(); return true; }
        if (tour != null) { tour.back(); return true; }
        if (stack.size() <= 1) {
            if (tab != 0) { tab(0); return true; }
            exitPrompt();
            return true;
        }
        stack.remove(stack.size() - 1);
        Screens.Screen prev = stack.remove(stack.size() - 1);
        show(prev.fresh(), false);
        return true;
    }

    /**
     * "Exit Emergence Native?" (owner, 2026-12-10): asked on the controller's Home/Guide button where the device
     * hands it to apps, and on B or Back when there is nowhere left to go back to. A is Yes, B is No. Android gives
     * the system Home button to no app, so a device whose Home is that one leaves without being asked.
     */
    void exitPrompt() {
        if (dimmed || tour != null || opening != null || dialogs == null || dialogs.getChildCount() > 0 || isFinishing()) return;
        LinearLayout panel = Screens.panel(this, null, T.t("Exit Emergence Native"), null);
        // The heading face has no question mark (it drew "EXIT EMERGENCE NATIVE"): the mark is set beside the title in
        // the plain heavy face, at the title's own height.
        View title = panel.getChildAt(0);
        panel.removeViewAt(0);
        LinearLayout ask = new LinearLayout(ui);
        ask.setGravity(Gravity.CENTER_VERTICAL);
        ask.addView(title, new LinearLayout.LayoutParams(-2, -2));
        TextView mark = Ui.medium(ui, "?", Ui.locust ? 27 : 24, Ui.TEXT);
        mark.setIncludeFontPadding(false);
        mark.setPadding(Ui.dp(4), 0, 0, 0);
        ask.addView(mark);
        panel.addView(ask, 0);
        LinearLayout row = new LinearLayout(ui);
        row.setClipChildren(false);
        View yes = Kit.button(ui, T.t("Yes"), Plate.PRIMARY, v -> { closeDialog(); Journal.note("exit", "chosen by the player"); finishAndRemoveTask(); });
        View no = Kit.button(ui, T.t("No"), Plate.SECONDARY, v -> closeDialog());
        LinearLayout.LayoutParams yp = new LinearLayout.LayoutParams(0, Ui.dp(58), 1), np = new LinearLayout.LayoutParams(0, Ui.dp(58), 1);
        np.leftMargin = Ui.dp(12);
        row.addView(Kit.keyed(yes, "A"), yp);
        row.addView(Kit.keyed(no, "B"), np);
        Kit.add(panel, row, -1, -2, 20);
        dialog(panel, yes);
    }

    private View splashOver;
    private Splash splashShown;

    private int launchWaits;
    private boolean checkingStart;

    void launch(final Games.Game g) {
        if (checkingStart || launchWaits != 0) return;
        if (games.demo != null) {
            Screens.play(this, g, games.status(g).state == Games.State.RUNNING, () -> startGame(g, null));
            return;
        }
        if (Install.running(g) != null || AutoSetup.preparing == g) {
            if (!dimmed && tour == null && !dialogOpen()) go(new Screens.GameOptions(this, g));
            return;
        }
        // The install or the storage may have changed since the library was drawn.
        checkingStart = true;
        new Thread(() -> {
            try {
                Intent start = games.launch(g);
                Games.Status st = games.status0(g, start);
                runOnUiThread(() -> checkedStart(g, st, start));
            } catch (RuntimeException e) {
                runOnUiThread(() -> {
                    checkingStart = false;
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, T.t("The game could not be opened. Its status was refreshed."), Toast.LENGTH_LONG).show();
                    refresh();
                });
            }
        }, "check-start").start();
    }

    private void checkedStart(Games.Game g, Games.Status st, Intent start) {
        checkingStart = false;
        if (isFinishing() || isDestroyed() || !started) return;
        boolean running = st.state == Games.State.RUNNING;
        if (dimmed) {
            // A shortcut pressed over a running game returns to that game only.
            if (running && st.installed != 1) try { startActivity(start); } catch (ActivityNotFoundException | SecurityException ignored) {}
            return;
        }
        if (Install.running(g) != null || AutoSetup.preparing == g) { refreshSoon(); return; }
        if (st.needsUpdate || st.installed == 1) {
            LinearLayout p = Screens.panel(this, g.title.replace(":", ""), T.t("Needs its title update"),
                    T.t("The game is installed. Add its title update to play."));
            View add = Kit.button(ui, T.t("Add title update"), Plate.PRIMARY, v -> { closeDialog(); TitleUpdateFlow.addLater(this, g); });
            Kit.add(p, add, -1, -2, 18);
            Kit.add(p, Kit.button(ui, T.t("Back"), Plate.SECONDARY, v -> closeDialog()), -1, -2, 8);
            dialog(p, add);
            games.forget();
            return;
        }
        if (!running && st.state != Games.State.READY && st.state != Games.State.UNKNOWN) {
            games.forget();
            if (tour == null && !dialogOpen()) go(new Screens.GameOptions(this, g));
            return;
        }
        Screens.play(this, g, running, () -> startGame(g, start));
    }

    private void startGame(final Games.Game g, final Intent start) {
        if (!started || isFinishing() || isDestroyed()) { launchWaits = 0; return; }
        if (Install.running(g) != null || AutoSetup.preparing == g) { launchWaits = 0; refreshSoon(); return; }
        Prefs.get(this).edit().putString(Prefs.LAST_GAME, g.id).apply();
        if (launchWaits == 0) UiFeedback.starting(this);   // once per start, not on each wait below
        Reports.noteStart(this, g.id);   // so a crash report later names the game that was running, not the last one
        if (launchWaits == 0 && reports != null) reports.playingSoon();   // the player count hears of it in 30 s
        if (topScene != null) topScene.show(0);   // a game starts from the stage, whatever section was open
        selected = g;
        // A game that runs inside this app starts on its own picture: the stage melts into it and the host opens
        // on the very same frame (Splash). Anything else (demo data, a separate game app) keeps the dark start.
        // Nothing of ours runs any more: a game screen Android kept from an ended game must go first. It was rebuilt with
        // its old start request, so "play Gears 2" opened Gears 1 (seen on a tablet, 2026-12-28).
        if (start != null && start.getComponent() != null && Games.HOST.equals(start.getComponent().getClassName()) && !hostedRunning(this))
            start.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        boolean hostedStart = start != null && !Ui.still() && Games.HOST.equals(start.getComponent().getClassName());
        // Started the moment the activity was rebuilt (back from low-memory mode, a tool's intent, a fresh process):
        // the stage has no size yet, and the start fell back to the old dark start with the small progress panel. It
        // waits for the stage to be laid out instead, up to a second and a half, and only then gives up on the picture.
        if (hostedStart && breach.getWidth() == 0 && launchWaits < 15) {
            launchWaits++;
            root.postDelayed(() -> startGame(g, start), 100);
            return;
        }
        launchWaits = 0;
        if (hostedStart && breach.getWidth() > 0 && splashLaunch(g, start)) return;
        lightsDown(() -> {
            if (games.demo != null) {   // design preview: nothing is launched, the lights come back by themselves
                root.postDelayed(this::lightsUp, 2600);
                return;
            }
            try { Journal.note("game start", g.id + ". " + Journal.memory());
                if (start.getComponent() != null && Games.HOST.equals(start.getComponent().getClassName())) Games.lastHosted = g.id; launchedAt = android.os.SystemClock.uptimeMillis();
                // No slide: the lights are already down, and the game comes up out of the same dark.
                int in = getResources().getIdentifier("en_in", "anim", getPackageName()), out = getResources().getIdentifier("en_out", "anim", getPackageName());
                startActivity(start, android.app.ActivityOptions.makeCustomAnimation(this, in, out).toBundle());
                overridePendingTransition(in, out);
                root.postDelayed(this::lean, 1500); }
            catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(this, T.t("The game could not be opened. Its status was refreshed."), Toast.LENGTH_LONG).show();
                lightsUp();
                refresh();
            }
        });
    }

    /**
     * The start into a hosted game: the stage art blurs and darkens in place, the name lifts off the rail and settles
     * in the middle as the game's logo, and once both the picture and the two files are ready the host takes over
     * with no window animation at all; its first frame is this frame.
     */
    private boolean splashLaunch(final Games.Game g, final Intent start) {
        final int w = breach.getWidth(), h = breach.getHeight();
        final Splash sp;
        // If the picture cannot be made (memory, an odd bitmap), the start goes the old way through the dark.
        try { sp = Splash.make(this, g, w, h); }
        catch (RuntimeException | OutOfMemoryError e) { Journal.note("start picture failed", e.getClass().getSimpleName()); return false; }
        splashShown = sp;
        FrameLayout over = new FrameLayout(this);
        android.widget.ImageView bgv = new android.widget.ImageView(this);
        bgv.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        bgv.setImageBitmap(sp.bg);
        bgv.setAlpha(0f);
        over.addView(bgv, Kit.fill());
        android.widget.ImageView lv = new android.widget.ImageView(this);
        lv.setImageBitmap(sp.logo);
        lv.setPivotX(0); lv.setPivotY(0);
        over.addView(lv, new FrameLayout.LayoutParams(sp.logo.getWidth(), sp.logo.getHeight()));
        root.addView(over, Kit.fill());
        splashOver = over;

        // Where the name leaves from: the rail's emblem-and-name block, if this stage has one.
        View id = stageHero == null ? null : stageHero.findViewWithTag("stage:id");
        int[] at = new int[2], base = new int[2];
        root.getLocationInWindow(base);
        float sx = sp.at.left, sy = sp.at.top + Ui.dp(40), s0 = 0.92f;
        float a0 = 0f;
        if (id != null && id.getHeight() > 0 && id.isShown()) {
            id.getLocationInWindow(at);
            s0 = Math.max(0.2f, Math.min(1f, Ui.dp(64) / (float) sp.logo.getHeight()));
            sx = at[0] - base[0] - Ui.dp(4);
            sy = at[1] - base[1] + (id.getHeight() - sp.logo.getHeight() * s0) / 2f;
            a0 = 1f;
            id.animate().alpha(0f).setDuration(Ui.ms(140)).start();
        }
        lv.setTranslationX(sx); lv.setTranslationY(sy); lv.setScaleX(s0); lv.setScaleY(s0); lv.setAlpha(a0);
        android.view.animation.PathInterpolator glide = new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f);
        bgv.animate().alpha(1f).setDuration(Ui.ms(440)).setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f)).start();
        lv.animate().translationX(sp.at.left).translationY(sp.at.top).scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(Ui.ms(600)).setInterpolator(glide).start();

        // The lower screen dims as with any start; the upper one is the picture above, so no dark veil there.
        final boolean[] ready = new boolean[2];
        final Runnable go = () -> {
            if (!ready[0] || !ready[1] || isFinishing()) return;
            breach.setVisibility(View.INVISIBLE);   // covered completely: nothing under the picture needs frames
            try {
                Journal.note("game start", g.id + " (start picture). " + Journal.memory());
                Games.lastHosted = g.id; launchedAt = android.os.SystemClock.uptimeMillis();
                startActivity(start);
                overridePendingTransition(0, 0);
                root.postDelayed(this::lean, 1500);
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(this, T.t("The game could not be opened. Its status was refreshed."), Toast.LENGTH_LONG).show();
                lightsUp();
                refresh();
            }
        };
        // The menu music goes along to "Preparing shaders": the piece, where it is, and the player's level.
        music.handOff(start);
        lightsDown(() -> { ready[0] = true; go.run(); }, true);
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            sp.attach(app, g, start);
            runOnUiThread(() -> { ready[1] = true; go.run(); });
        }, "splash").start();
        return true;
    }

    // ---- The backup folder ----

    /**
     * A backup folder was picked (Storage > Saves, or the walkthrough). If it already holds a backup from this app
     * (another device, or this one before a reset), the player is asked whether to bring it in first (owner,
     * 2026-12-06: "backup detected, would you like to install?"); then backups carry on from this device.
     */
    /**
     * The walkthrough's installs step, said for what was found: when a game turned up but its title update did not,
     * say so plainly and which one to go and get (owner, 2026-12-06: "if the finder finds games but not TUs... 'this
     * is a good time to go get your TU'"). Null keeps the step's own words.
     */
    private String cargoWords() {
        if (!Finder.looked()) return null;
        StringBuilder need = new StringBuilder();
        int n = 0;
        for (Games.Game g : Games.ALL) {
            Install.TitleUpdate tu = Install.titleUpdate(g);
            if (tu == null) continue;
            // a game that is already in and not waiting for its update needs nothing (a walkthrough run again said so beside "Ready")
            if (games.status(g).installed == 2) continue;
            boolean game = !Finder.found(g, Finder.DISC).isEmpty() || !Finder.found(g, Finder.FOLDER).isEmpty();
            if (!game || !Finder.found(g, Finder.TU).isEmpty()) continue;
            need.append("\n•  ").append(g.title).append(": ").append(tu.name);
            n++;
        }
        if (n == 0) return null;
        return T.t("Games we found install by themselves.") + "\n\n"
                + (n == 1 ? T.t("We found a game but not its title update. Now is a good time to go and get it:")
                          : T.t("We found games but not their title updates. Now is a good time to go and get them:"))
                + need + "\n\n"
                + T.t("Locate and provide your own. The game installs now either way and starts once its update is in: when you have it, press the game's card and choose it.");
    }

    void backupFolderChosen(final android.net.Uri tree, final Runnable after) {
        // The folder becomes the backup folder only once the player has answered: until then nothing may be backed
        // up into it, or this device's saves could land over the very backup being offered (a catch-up pass ran
        // the moment the picker closed, in the 2026-12-06 test).
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            final Saves.Found f = Saves.detect(app, tree);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (f == null) { startBackups(tree, after); return; }
                StringBuilder games = new StringBuilder();
                for (Games.Game g : f.games) games.append(games.length() == 0 ? "" : ", ").append(g.title);
                String body = (f.saved.isEmpty() ? T.t("This folder already has a backup from Emergence Native.") : T.t("This folder already has a backup from Emergence Native, last saved ") + f.saved + ".")
                        + "\n\n" + (f.games.isEmpty() ? T.t("No game saves in it.") : T.t("Saves for: ") + games + ".")
                        + (f.profile ? "\n" + T.t("Your name and settings") + (f.achievements ? T.t(", and your achievements") : "") + "." : "")
                        + "\n\n" + T.t("Install it on this device? Saves go into each game the next time it starts, beside any it already has.");
                LinearLayout p = Screens.panel(this, T.t("Saves"), T.t("Backup found"), body);
                View yes = Kit.button(ui, T.t("Install backup"), Plate.PRIMARY, v -> { closeDialog(); restoreBackup(tree, f, after); });
                Kit.add(p, yes, -1, Ui.dp(58), 18);
                Kit.add(p, Kit.button(ui, T.t("Not now, back up this device over it"), Plate.SECONDARY, v -> { closeDialog(); startBackups(tree, after); }), -1, Ui.dp(54), 10);
                dialog(p, yes);
            });
        }, "backup-look").start();
    }

    private void startBackups(android.net.Uri tree, Runnable after) {
        Prefs.get(this).edit().putString(Prefs.BACKUP_TREE, tree.toString()).apply();
        if (tour != null) tour.recheck();   // the walkthrough's backup step now says where, and offers Confirm
        Toast.makeText(this, T.t("Backup folder set. Backing up..."), Toast.LENGTH_SHORT).show();
        Saves.backupAll(this, n -> {
            if (isFinishing()) return;
            Toast.makeText(this, n < 0 ? T.t("That folder cannot be written to. Pick another.") : T.t("Backups are on."), Toast.LENGTH_SHORT).show();
            if (after != null) after.run();
        });
    }

    private void restoreBackup(final android.net.Uri tree, final Saves.Found f, final Runnable after) {
        Prefs.get(this).edit().putString(Prefs.BACKUP_TREE, tree.toString()).apply();
        if (tour != null) tour.recheck();
        Toast.makeText(this, T.t("Installing the backup..."), Toast.LENGTH_SHORT).show();
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            int n;
            try { n = Saves.restoreAll(app, tree); } catch (java.io.IOException | RuntimeException e) { Journal.note("backup restore failed", e.getClass().getSimpleName()); n = -1; }
            final int games = n;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (games < 0) { Screens.info(this, T.t("Could not read that backup"), T.t("Nothing on this device was changed. Try again, or choose the folder once more.")); return; }
                String back = f.achievements ? T.t("Your name, settings and achievements are back") : f.profile ? T.t("Your name and settings are back") : "";
                String saves = games == 0 ? "" : T.t("saves for ") + games + (games == 1 ? T.t(" game wait") : T.t(" games wait")) + T.t(" to go in at each game's next start");
                String what = back.isEmpty() ? (saves.isEmpty() ? T.t("There was nothing in it to bring back") : Character.toUpperCase(saves.charAt(0)) + saves.substring(1))
                        : saves.isEmpty() ? back : back + T.t(", and ") + saves;
                Screens.info(this, T.t("Backup installed"), what + ". " + T.t("Backups carry on into the same folder from now on."));
                Ui.init(ui);
                if (after != null) after.run();
                refresh();
            });
        }, "backup-in").start();
    }

    // ---- Player name and animation rate ----

    /** 15, 30, 60, 120 and round again. Takes effect at once on both screens. */
    void nextRate() { setRate(Ui.fps == 60 ? 120 : Ui.fps == 120 ? 15 : Ui.fps == 15 ? 30 : 60); }

    void setRate(int next) {
        Prefs.get(this).edit().putInt(Prefs.ANIM_FPS, next).apply();
        Ui.fps = next;
        Ui.calm(getWindow());
        if (deck != null) Ui.calm(deck.getWindow());
        breach.invalidate();
        refresh();
    }

    /**
     * The name box, drawn in the launcher's own dialog layer. (Android's ready-made dialog cannot be opened from
     * the lower screen's window on a two-screen device: it crashed there.) One line, the console's rules for a name.
     */
    /** Settings switch for the online artwork: off forgets the fetched pictures, on fetches them again. */
    void onlineArtChanged() {
        java.io.File[] dirs = new java.io.File[Games.ALL.length];
        for (int i = 0; i < dirs.length; i++) dirs[i] = new java.io.File(getFilesDir(), "art/" + Games.ALL[i].id);
        if (!OnlineArt.enabled(this)) { OnlineArt.forget(dirs); OnlineOmen.forget(this); }
        GameArt.trim(); GameArt.load(this);
        refresh();
    }

    /** Asks once a week at most, and only when IGDB refused: everyone else never sees this. */
    void maybeAskSteamGridKey() {
        if (!OnlineArt.needsKey(this) || tour != null || dialogs.getChildCount() > 0) return;
        long last = Prefs.get(this).getLong("sgdbAsked", 0), now = System.currentTimeMillis();
        if (now - last < 7L * 24 * 3600 * 1000) return;
        Prefs.get(this).edit().putLong("sgdbAsked", now).apply();
        askSteamGridKey();
    }

    /** The SteamGridDB key, with the three steps that get one. */
    void askSteamGridKey() {
        final android.widget.EditText box = new android.widget.EditText(ui);
        box.setSingleLine(true);
        box.setText(OnlineArt.sgdbKey(this));
        box.setHint(T.t("Paste your API key"));
        box.setHintTextColor(Ui.MUTED); box.setTextColor(Ui.TEXT); box.setTextSize(17); box.setTypeface(Ui.MONO);
        box.setBackground(new Plate(Plate.FRAME).cut(6));
        box.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
        box.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout p = Screens.panel(this, T.t("Game artwork"), T.t("Artwork needs a free key"),
                T.t("IGDB could not provide the game pictures. A free SteamGridDB key brings them in instead. It takes about a minute:"));
        String[] steps = {T.t("1. On another device, open steamgriddb.com and sign in with your Steam account."),
                T.t("2. Open your profile, then Preferences, then API, and generate a key."),
                T.t("3. Type or paste the 32 letters and digits here.")};
        for (String s : steps) Kit.add(p, Ui.text(ui, s, 14.5f, Ui.SECOND), -1, -2, 8);
        Kit.add(p, box, -1, -2, 14);
        final TextView state = Ui.text(ui, "", 13, Ui.MUTED);
        Kit.add(p, state, -1, -2, 6);
        LinearLayout row = new LinearLayout(ui);
        row.setGravity(Gravity.END);
        View later = Kit.button(ui, T.t("Not now"), Plate.SECONDARY, v -> { keyboard(box, false); closeDialog(); });
        View save = Kit.button(ui, T.t("Save"), Plate.PRIMARY, v -> {
            final String k = box.getText().toString().trim();
            if (!k.matches("[0-9a-fA-F]{32}")) { state.setText(T.t("A key is 32 letters and digits.")); state.setTextColor(Ui.ERR); return; }
            state.setText(T.t("Checking...")); state.setTextColor(Ui.MUTED);
            new Thread(() -> {
                boolean ok = OnlineArt.keyWorks(k);
                runOnUiThread(() -> {
                    if (!ok) { state.setText(T.t("SteamGridDB did not accept this key.")); state.setTextColor(Ui.ERR); return; }
                    Prefs.get(this).edit().putString(Prefs.SGDB_KEY, k).apply();
                    keyboard(box, false); closeDialog();
                    GameArt.trim(); GameArt.load(this);
                    Toast.makeText(this, T.t("Key saved. The artwork arrives in a moment."), Toast.LENGTH_SHORT).show();
                });
            }, "sgdb-check").start();
        });
        row.addView(later); row.addView(save);
        Ui.margins(save, 10, 0, 0, 0);
        Kit.add(p, row, -1, -2, 16);
        dialog(p, box);
    }

    void askName() {
        final android.widget.EditText box = new android.widget.EditText(ui);
        box.setSingleLine(true);
        box.setText(Prefs.cleanName(Prefs.get(this).getString(Prefs.PLAYER_NAME, "")));
        box.setSelection(box.getText().length());
        box.setHint(T.t("Your name"));
        box.setHintTextColor(Ui.MUTED);
        box.setTextColor(Ui.TEXT);
        box.setTextSize(20);
        box.setTypeface(Ui.MEDIUM);
        box.setBackground(new Plate(Plate.FRAME).cut(6));
        box.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
        box.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(15)});
        box.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        box.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);

        // The keyboard covers the lower half of a small screen, so everything that matters sits in the top
        // part: the title, then the box with Save beside it, then the rule in small print.
        LinearLayout p = Screens.panel(this, null, T.t("Player name"), null);
        final Runnable save = () -> {
            String typed = box.getText().toString(), name = Prefs.cleanName(typed);
            Prefs.get(this).edit().putString(Prefs.PLAYER_NAME, name).apply();
            if (name.isEmpty() && typed.trim().length() > 0)
                Toast.makeText(this, T.t("A name starts with a letter and uses letters, digits and spaces."), Toast.LENGTH_LONG).show();
            Journal.note("player name", name.isEmpty() ? "cleared" : "set (" + name.length() + " characters)");
            keyboard(box, false);
            closeDialog();
            refresh();
            if (tour != null) tour.recheck();   // the walkthrough's name step turns into its check mark
        };
        LinearLayout row = new LinearLayout(ui);
        row.setClipChildren(false);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(box, new LinearLayout.LayoutParams(0, -2, 1));
        View ok = Kit.button(ui, T.t("Save"), Plate.PRIMARY, v -> save.run());
        row.addView(ok);
        Ui.margins(ok, 10, 0, 0, 0);
        Kit.add(p, row, -1, -2, 14);
        Kit.add(p, Ui.text(ui, T.t("Your name in every game. 1 to 15 letters, digits or spaces, starting with a letter. Back closes this without saving."), 13, Ui.MUTED), -1, -2, 10);        box.setOnEditorActionListener((v, action, ev) -> { save.run(); return true; });
        dialog(p, box);
        // The keyboard takes the lower half: the box sits at the top, and the window is not squeezed to fit.
        FrameLayout.LayoutParams at = (FrameLayout.LayoutParams) p.getLayoutParams();
        at.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        at.topMargin = Ui.dp(14);
        p.setLayoutParams(at);
        (dual && deck != null ? deck.getWindow() : getWindow()).setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        box.postDelayed(() -> { if (box.isAttachedToWindow()) { box.requestFocusFromTouch(); keyboard(box, true); } }, 260);
    }

    void keyboard(View v, boolean show) {
        android.view.inputmethod.InputMethodManager im = ui.getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (im == null) return;
        if (show) im.showSoftInput(v, 0); else im.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }
    // ---- Menu music ----

    private void musicGlyph() {
        boolean on = music.enabled();
        musicOn.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        musicOff.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
        musicItem.setContentDescription(on ? T.t("Menu music, on") : T.t("Menu music, off"));
    }

    void toggleMusic() {
        music.setEnabled(!music.enabled());
        musicChanged();
    }

    /** The preference changed (here or in Settings): start or stop, and say so on the card. */
    void musicVolume() { music.volumeChanged(); }

    void musicChanged() {
        boolean on = music.enabled();
        music.setEnabled(on);
        musicGlyph();
        if (cardFits()) card.show(on ? music.title() : T.t("Music off"), Music.COLLECTION, on);
    }

    /**
     * Whether the track card has a clear place now. On two screens it has the upper one. On one screen its corner is
     * clear only over the Library's picture: on every other page it lay across the page's first row for seven
     * seconds (Settings: the Graphics driver bar and its button; Storage and a game's page: a plate's corner), which
     * the larger interface on a tablet made plain (2026-12-26). There the speaker sign in the sections says enough.
     */
    private boolean cardFits() { return dual || (tab == TAB_LIBRARY && stack.size() <= 1 && !dialogOpen()); }

    // ---- Low memory while a game runs ----

    private boolean lean;

    /**
     * The game needs everything the device has. Once it is up, the launcher keeps only what the dimmed lower
     * screen draws: pictures, generated textures and the whole screen stack's views are let go, and built
     * again when the game ends.
     */
    private void lean() {
        if (lean || !dimmed || games.demo != null) return;
        lean = true;
        String before = Journal.memory();
        breach.release();
        host.removeAllViews();
        if (stageHero != null) stageHero.removeAllViews();
        music.release();
        GameArt.trim();
        Grit.trim();
        System.gc();
        Journal.note("low memory mode on", selected.id + " running. before: " + before + " | after: " + Journal.memory());
    }

    private void fat() {
        if (!lean) return;
        lean = false;
        GameArt.load(this);
        Journal.note("low memory mode off", Journal.memory());
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        Journal.note("memory warning", Journal.trimLevel(level) + ". " + Journal.memory());
        if (level >= TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_UI_HIDDEN) lean();
    }

    // ---- Lights ----

    /** A failing lamp: mostly a steady fade, with two dips on the way. */
    private static final android.animation.TimeInterpolator FLICKER = t ->
            Math.max(0f, Math.min(1f, t + 0.16f * (float) Math.sin(t * Math.PI * 5) * (1f - t)));

    /**
     * Starting a game: the stage goes dark, the deck's controls fall away and the dimmed Emergence mark comes
     * up in their place, the same picture the lower screen holds during play.
     */
    void lightsDown(Runnable then) { lightsDown(then, false); }

    /** splash: the stage melts into the game's start picture (Splash) instead of going dark. */
    private void lightsDown(Runnable then, boolean splash) {
        if (dimmed) return;
        dimmed = true; DeckBackdrop.rest = true;
        deckTakesKeys(false);
        music.want(false);
        long ms = Ui.ms(splash ? 620 : 950);
        if (!splash) {
            if (dual) stagePower(0.12f);
            else breach.scene(0.5f, 0.5f, 96, 0.12f, 0f, selected.kind, selected.tint);
            blackTop.setVisibility(View.VISIBLE);
            // Once the stage is fully dark nothing under it is worth a frame: the scene stops until the lights come back.
            blackTop.animate().alpha(1).setDuration(ms).setInterpolator(FLICKER).withEndAction(() -> { if (dimmed) breach.setVisibility(View.INVISIBLE); }).start();
        }
        if (dual) {
            // Gone from the picture, not just transparent: nothing in it may ask for a frame while a game is up.
            shell.animate().alpha(0).scaleX(0.97f).scaleY(0.97f).setDuration(Ui.ms(520)).setInterpolator(FLICKER)
                    .withEndAction(() -> { if (dimmed) shell.setVisibility(View.INVISIBLE); }).start();
            LowerScreenView dim = new LowerScreenView(ui, selected, T.t("Starting"), Ui.WARN, null);
            dim.setAlpha(0);
            ((ViewGroup) shell.getParent()).addView(dim, Kit.fill());
            dim.animate().alpha(1).setStartDelay(Ui.ms(380)).setDuration(Ui.ms(700)).start();
            dimView = dim;
        }
        if (then != null) root.postDelayed(then, ms + 80);
    }

    /**
     * Whether the lower window may hold the controller. Not while a game is up: a touch down there (a palm is enough)
     * made it the focused window, the game stopped getting the pad and the dimmed deck threw the presses away. Touch
     * still works on a window that cannot be focused.
     */
    private void deckTakesKeys(boolean on) {
        if (deck == null || deck.getWindow() == null) return;
        int flag = android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        if (on) deck.getWindow().clearFlags(flag); else deck.getWindow().addFlags(flag);
    }

    /** Back from a game: the lights come up and the ground splits again. */
    void lightsUp() {
        if (!dimmed) return;
        dimmed = false; DeckBackdrop.rest = false; DeckBackdrop.wake();
        deckTakesKeys(true);
        music.want(true);
        // Back from a game the launcher is always on the Library, whatever page it was left on (a test tool's Updates
        // page, Settings): "sometimes when we close a game the menu has moved" (owner, 2026-12-04). Not under an open dialog.
        boolean fromPicker = ownPicker;
        ownPicker = false;
        if (!fromPicker && dialogs != null && dialogs.getChildCount() == 0 && tour == null && (tab != 0 || stack.size() != 1)) {
            quietTab = true;
            try { tab(0); } finally { quietTab = false; }
        }
        breach.setVisibility(View.VISIBLE);
        // Back from the game: the start picture lifts off the stage it was laid over.
        final View over = splashOver;
        final Splash sp = splashShown;
        splashOver = null; splashShown = null;
        if (over != null) over.animate().alpha(0).setDuration(Ui.ms(500)).withEndAction(() -> {
            root.removeView(over);
            if (sp != null) sp.recycle();
        }).start();
        View id = stageHero == null ? null : stageHero.findViewWithTag("stage:id");
        if (id != null) id.setAlpha(1f);
        if (!stack.isEmpty()) scene(stack.get(stack.size() - 1));
        breach.intro();
        blackTop.animate().alpha(0).setDuration(Ui.ms(700)).withEndAction(() -> { if (!dimmed) blackTop.setVisibility(View.GONE); }).start();
        if (dual) {
            final View dim = dimView;
            dimView = null;
            if (dim != null) dim.animate().alpha(0).setStartDelay(0).setDuration(Ui.ms(300))
                    .withEndAction(() -> ((ViewGroup) dim.getParent()).removeView(dim)).start();
            shell.setVisibility(View.VISIBLE);
            shell.animate().withEndAction(null).alpha(1).scaleX(1).scaleY(1).setStartDelay(Ui.ms(200)).setDuration(Ui.ms(520)).setInterpolator(Ui.OUT).start();
        }
    }

    /**
     * The status line belongs to the page's header (the header leaves it its corner) and the header scrolls with the
     * page: so the line goes up and away with it, and comes back at the top. Pinned, it covered whatever row was
     * passing beneath (a button's label, a toggle, a count), dark plate or not (Thor, 2026-12-24).
     */
    private void stripPlate() {
        View cur = host.getChildCount() > 0 ? host.getChildAt(host.getChildCount() - 1) : null;
        android.widget.ScrollView sv = scroller(cur);
        int y = sv == null ? 0 : Math.max(0, sv.getScrollY());
        int gone = strip.getBottom() + Ui.dp(12);   // clear of the edge, shadow included
        strip.setTranslationY(-Math.min(y, gone > Ui.dp(12) ? gone : Ui.dp(80)));
        ((StatusStrip) strip).plate(false);
    }

    void refresh() {
        if (games != null) games.forget();   // something changed: statuses are looked at afresh
        updateBadge();
        if (stack.isEmpty()) return;
        root.post(this::stripPlate);   // a rebuilt page may land elsewhere than the old one was scrolled
        Screens.Screen cur = stack.remove(stack.size() - 1);
        View old = host.getChildCount() > 0 ? host.getChildAt(host.getChildCount() - 1) : null;
        Screens.Screen s = cur.fresh();
        stack.add(s);
        // The same screen drawn again stays where the player had scrolled it: a setting changed half-way down
        // a long page must not throw them back to the top.
        final android.widget.ScrollView was = scroller(old);
        final int at = was == null ? 0 : was.getScrollY();
        // The controller's cursor stays on the same control too (counted among the page's controls), instead of
        // going back to the top of the page after every change.
        int cursor = -1;
        View had = uiFocus();
        if (old != null && had != null && !had.isInTouchMode() && isInside(had, old)) cursor = old.getFocusables(View.FOCUS_FORWARD).indexOf(had);
        final int keep = cursor;
        final View fresh = s.view();
        host.addView(fresh, Kit.fill());
        if (old != null) host.removeView(old);
        if (dual) stage(selected, games.status(selected), false);
        scene(s);
        s.entered(false);
        if (cursorUntouched() && !fresh.isInTouchMode()) { fresh.post(() -> { if (cursorUntouched()) s.focus(); }); return; }
        if (at > 0 || keep >= 0) fresh.post(() -> {
            android.widget.ScrollView now = scroller(fresh);
            if (now != null && at > 0) now.scrollTo(0, at);
            if (keep >= 0) {   // refused by itself while a dialog still holds the cursor
                java.util.ArrayList<View> all = fresh.getFocusables(View.FOCUS_FORWARD);
                if (keep < all.size()) all.get(keep).requestFocus();
            }
        });
    }

    /**
     * Changes the language and starts the app afresh, back on Settings. A fresh start because text kept in
     * constants was put into the old language when its class loaded. Refused while a game is running: this
     * process going away must never take a session with it by surprise.
     */
    void restartForLanguage(String tag) { restartForLanguage(tag, null); }

    /** spanish: the kind picked with it (Spanish), or null for another language. */
    void restartForLanguage(String tag, String spanish) {
        for (Games.Game g : Games.ALL) if (Games.hostedRunning(this, g)) {
            Screens.info(this, T.t("Language"), T.t("Close the game first, then change the language."));
            return;
        }
        android.content.SharedPreferences.Editor e = Prefs.get(this).edit().putString(Prefs.GAME_LANGUAGE, tag);
        if (spanish != null) e.putString(Prefs.SPANISH, spanish);
        e.commit();
        Journal.note("language", spanish == null ? tag : tag + " " + spanish);
        music.release();
        if (deck != null) deck.dismiss();
        Intent again = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("screen", "settings");
        startActivity(again);
        overridePendingTransition(0, 0);
        Runtime.getRuntime().exit(0);
    }

    /** The first scrolling list inside a screen's view, or null. */
    private static android.widget.ScrollView scroller(View v) {
        if (v instanceof android.widget.ScrollView) return (android.widget.ScrollView) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { android.widget.ScrollView s = scroller(g.getChildAt(i)); if (s != null) return s; }
        }
        return null;
    }

    // ---- The right stick scrolls (owner, 2026-12-21: "scrolling should be bound to the right stick as well as touch") ----

    private float stickY;
    private android.widget.ScrollView stickOn;
    private final Runnable stickTick = new Runnable() {
        @Override public void run() {
            float m = Math.abs(stickY);
            if (m < 0.2f || stickOn == null || !stickOn.isShown()) { stickOn = null; return; }
            float k = (m - 0.2f) / 0.8f;
            // Gentle near the middle, quick at the edge: about 1700 dp a second at full tilt.
            stickOn.scrollBy(0, Math.round(Math.signum(stickY) * k * k * Ui.dpf(28)));
            stickOn.postOnAnimation(this);
        }
    };

    /** The stick was let go, or another window took over (which then hears it being let go, not this one). */
    private void stickStop() {
        if (stickOn != null) stickOn.removeCallbacks(stickTick);
        stickOn = null;
        stickY = 0;
    }

    @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) { return listening(e) || stick(e) || super.dispatchGenericMotionEvent(e); }

    /** The right stick from either screen's window. True when it was used. */
    private boolean stick(android.view.MotionEvent e) {
        if ((e.getSource() & android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK
                && e.getAction() == android.view.MotionEvent.ACTION_MOVE) {
            // Most pads put the right stick's up-down on RZ; some on RY.
            float y = e.getAxisValue(android.view.MotionEvent.AXIS_RZ);
            if (Math.abs(y) < 0.2f) y = e.getAxisValue(android.view.MotionEvent.AXIS_RY);
            if (Math.abs(y) < 0.2f) { boolean used = stickOn != null; stickStop(); return used; }
            stickY = y;
            Ui.lastInput = android.os.SystemClock.uptimeMillis();
            if (stickOn == null) {
                stickOn = stickTarget();
                if (stickOn != null) stickOn.postOnAnimation(stickTick);
            }
            return true;
        }
        return false;
    }

    /** What the right stick moves: the list holding the cursor, else the biggest list on screen that can move. */
    private android.widget.ScrollView stickTarget() {
        for (View v = uiFocus(); v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null)
            if (v instanceof android.widget.ScrollView && v.isShown()) return (android.widget.ScrollView) v;
        java.util.ArrayList<android.widget.ScrollView> all = new java.util.ArrayList<>();
        // The walkthrough is up: only what is on its card moves, never the page underneath it.
        // On two screens the pages are on the lower one.
        scrollers(tour != null && tour.isShown() ? tour : (dual ? deck.getWindow() : getWindow()).getDecorView(), all);
        android.widget.ScrollView best = null; long area = 0;
        for (android.widget.ScrollView s : all) {
            if (!s.canScrollVertically(1) && !s.canScrollVertically(-1)) continue;
            long a = (long) s.getWidth() * s.getHeight();
            if (a > area) { area = a; best = s; }
        }
        return best;
    }

    private static void scrollers(View v, java.util.ArrayList<android.widget.ScrollView> out) {
        if (!v.isShown()) return;
        if (v instanceof android.widget.ScrollView) out.add((android.widget.ScrollView) v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) scrollers(g.getChildAt(i), out);
        }
    }

    @Override public void onResume() {
        super.onResume();
        // Coming back (from a game, above all) is the player arriving: the time spent away is not idle time,
        // so the stage draws at its full rate again instead of holding a still frame until the next press.
        Ui.lastInput = android.os.SystemClock.uptimeMillis();
        Saves.catchUp(this);   // anything saved or unlocked while the launcher was away goes to the backup now
        if (root != null) { root.removeCallbacks(installTick); root.post(installTick); }
        if (root != null) root.postDelayed(() -> { if (!isFinishing()) Shortcuts.publish(this); }, 3000);   // installed games on the app icon
        // Back from Android's file access page, switched on: the file step asks about RAAM's Shadow right away.
        if (tour != null && filesStep != null && Finder.allowed()) {
            filesStep.action = T.t("Add-ons?");
            if (tour.current() == filesStep) root.postDelayed(() -> { if (tour != null && tour.current() == filesStep) askRaam(); }, 600);
        }
        if (tour != null && gateStep != null) {
            gateStep.action = gateWords();
            // One switch flipped: on to the next page. Back by hand without flipping it ends the run.
            final boolean given = asked != null && asked.getAsBoolean();
            asked = null;
            Prefs.get(this).edit().remove(Prefs.TOUR_GATE).apply();
            if (given && missing() > 0 && tour.current() == gateStep)
                root.postDelayed(() -> { if (tour != null && tour.current() == gateStep && hasWindowFocus()) askNext(); }, 650);
        }
        if (tour != null) tour.recheck();   // back from a settings page or picker the walkthrough opened
        // Back from "All files access", switched on: look for the player's files now, then carry on with what asked.
        if (Finder.allowed() && !Finder.looked()) Finder.scan(this, () -> { Runnable r = afterFind; afterFind = null; if (r != null && !isFinishing()) r.run(); if (tour != null) { tour.recheck(); askVersions(); } if (!isFinishing() && Prefs.get(this).contains(Prefs.GAME_STORAGE)) { if (Prefs.get(this).getBoolean(Prefs.TOUR_DONE, false)) AutoSetup.raamNow(this); else AutoSetup.start(this); } });
        // Coming back after a while: newer packs come by themselves (the list is looked at twice a day at most).
        if (resumedOnce && games.demo == null) Packs.check(this, false, () -> { if (!isFinishing()) AutoPacks.kick(this); });
        final boolean back = lean;
        fat();
        // After low-memory mode the screen has no views at all: it is rebuilt even under an open dialog.
        if (resumedOnce && (back || dialogs.getChildCount() == 0)) refresh();
        // The views were rebuilt: put the cursor back on the screen's main action, not wherever focus fell.
        if (back && !stack.isEmpty()) root.post(() -> { if (dialogs.getChildCount() == 0) stack.get(stack.size() - 1).focus(); });
        if (resumedOnce && dimmed && games.demo == null) lightsUp();
        // Back from a game that stopped on its own (a crash, its exit routine): the game's process can outlive this
        // resume by a moment, so the card said "Running" and offered "Return to game" with nothing to return to
        // (Thor, 2026-12-05). Look again once it has had time to go.
        if (resumedOnce && games.demo == null) {
            root.removeCallbacks(recheckGone);
            shownRunning = false;
            for (Games.Game g : Games.ALL) if (Games.hostedRunning(this, g)) { shownRunning = true; break; }
            root.postDelayed(recheckGone, 2000);
            root.postDelayed(recheckGone, 6000);
        }
        resumedOnce = true;
        // A crash from last time waits here for the player's answer; never on top of demo data or another dialog.
        // A game that crashed while this launcher stayed alive is looked for now, so it is offered too.
        if (games.demo == null) reports.lookForExits();
        if (games.demo == null) root.postDelayed(() -> {
            if (!isFinishing() && !dimmed && tour == null && dialogs.getChildCount() == 0
                    && Prefs.get(this).getBoolean(Prefs.TOUR_DONE, false)) {
                // Once: performance reports are on by default, so the player is told what is sent and where to turn
                // it off before anything goes (the first summary is made only after a session ends).
                if (!Prefs.get(this).getBoolean(Prefs.PERF_NOTICE, false)) {
                    Prefs.get(this).edit().putBoolean(Prefs.PERF_NOTICE, true).apply();
                    Screens.info(this, T.t("Performance reports"), T.t("After you play, Emergence Native sends a short performance summary to the project: frame rates, slow moments and their causes, which map you were on, shaders that were missing, and your device's chip. No account, no saves, no names. It helps us fix slowdowns in later updates. You can turn it off in Settings, under Privacy."));
                } else {
                    // A start the engine refused is said first; its log is read off this thread. Anything else
                    // waits for the next time.
                    final android.content.Context app = getApplicationContext();
                    new Thread(() -> {
                        final Refusal.Found f = Refusal.last(app);
                        root.post(() -> {
                            if (isFinishing() || dimmed || tour != null || dialogs.getChildCount() != 0) return;
                            if (f != null) Screens.showRefusal(this, f);
                            else if (!WhatsNew.offer(this)) { Screens.offerCrash(this); maybeNotice(); }
                        });
                    }, "refusal").start();
                }
            }
        }, 1800);
    }

    private final Runnable leanLater = this::lean;

    /** Redraws the screen if a game was in play when it was last drawn and its process has gone since. */
    private boolean shownRunning;
    private final Runnable recheckGone = () -> {
        if (isFinishing() || !started) return;
        boolean running = false;
        for (Games.Game g : Games.ALL) if (Games.hostedRunning(this, g)) { running = true; break; }
        if (shownRunning && !running && dialogs.getChildCount() == 0) refresh();
        shownRunning = running;
    };

    @Override protected void onStart() { super.onStart(); started = true; gameShown = pickerOut = false; deckAway(); root.removeCallbacks(leanLater); reports.start(); if (!dimmed && opening == null) music.want(true); }
    @Override protected void onStop() {
        started = false;
        stickStop();
        if (listen != null) { if (listen.isOpen()) closeDialog(); listen = null; }
        if (!isChangingConfigurations() && games.demo == null) LauncherUpdate.putAway(this);
        if (opening != null) opening.skip();   // covered or left mid-opening: it does not play on unseen
        reports.stop();
        music.want(false);
        // Something else took the upper screen without going through Play now (a game started from another
        // launcher or a tool, the folder picker, Android settings). The lower screen must not sit there fully
        // lit beside it: it goes down to the dimmed mark all the same, and comes back with the launcher.
        if (dual && !dimmed && !isFinishing() && !isChangingConfigurations() && games.demo == null) {
            Journal.note("covered", "something else is in front; lower screen dims");
            lightsDown(null);
        }
        deckAway();
        // Still covered after twenty seconds: that is a game (a picker or a settings page is gone sooner), so
        // the launcher gives its memory up for it, however the game was started.
        root.removeCallbacks(leanLater);
        // (Not for a picker of our own: a player may browse folders for longer than that, and comes back to this page.)
        if (games.demo == null && !isFinishing() && !ownPicker) root.postDelayed(leanLater, 20000);
        super.onStop();
    }

    /** One of the games is on the upper screen (its host says so as it comes and goes). */
    private boolean gameShown;
    private boolean deckHidden;
    /**
     * The dimmed lower screen belongs beside a game, and only there. With neither the launcher nor a game in front
     * (Home, another app, the lid closed) it leaves the lower screen to Android; before, it stayed until the app was
     * closed (a player's report, 2026-12-28). It comes back with the launcher or the game. A moment's wait on the way
     * out covers the change from the launcher to a game. A picker or a walkthrough page of our own keeps it.
     */
    private void deckAway() {
        if (root == null) return;
        root.removeCallbacks(hideDeck);
        if (started || gameShown) {
            if (!deckHidden || deck == null || isFinishing()) return;
            deckHidden = false;
            try { deck.show(); } catch (RuntimeException e) { Journal.note("displays", "lower screen could not come back: " + e); }
        } else root.postDelayed(hideDeck, 1500);
    }
    private final Runnable hideDeck = new Runnable() {
        @Override public void run() {
            if (started || gameShown || deckHidden || deck == null || isFinishing() || pickerOut || games.demo != null) return;
            // A game on its way up has not drawn yet: look again once it has had time to.
            if (launchedAt != 0 && android.os.SystemClock.uptimeMillis() - launchedAt < 15000) { root.postDelayed(this, 3000); return; }
            deckHidden = true;
            Journal.note("displays", "nothing of ours in front; lower screen goes away");
            deck.hide();
        }
    };
    /** When a game was last sent on its way; 0 once it has shown itself. */
    private long launchedAt;

    @Override public void onLowMemory() {
        super.onLowMemory();
        Journal.note("memory warning", "the whole device is out of memory. " + Journal.memory());
        lean();
    }

    @Override protected void onDestroy() {
        if (live == this) live = null;
        if (root != null) root.removeCallbacks(installTick);
        Journal.note("activity closed", isFinishing() ? "finishing" : "by the system");
        Net.unwatch(this);
        music.release();
        if (deck != null) deck.dismiss();
        if (hostNews != null) try { unregisterReceiver(hostNews); } catch (RuntimeException ignored) {}
        super.onDestroy();
    }

    // ---- News from a game running inside this app (its own process): an unlock, a finished save ----

    private android.content.BroadcastReceiver hostNews;

    private void listenToHost() {
        hostNews = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, Intent in) {
                if ("org.emergencenative.host.SHOWN".equals(in.getAction())) {
                    gameShown = in.getBooleanExtra("on", false);
                    launchedAt = 0;
                    deckAway();
                    return;
                }
                String id = in.getStringExtra("game");
                if (id == null) return;
                Games.Game g = null;
                for (Games.Game x : Games.ALL) if (x.id.equals(id)) g = x;
                if (g == null) return;
                if ("org.emergencenative.host.UNLOCKED".equals(in.getAction())) {
                    if (in.getIntExtra("achievement", 0) == -1) UnlockCard.sample(getApplicationContext(), g);
                    else { UnlockCard.arrived(getApplicationContext(), g); Saves.profileChanged(getApplicationContext()); }
                }
                else Saves.changed(getApplicationContext(), g);
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter("org.emergencenative.host.UNLOCKED");
        f.addAction("org.emergencenative.host.SAVED");
        f.addAction("org.emergencenative.host.SHOWN");
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(hostNews, f, android.content.Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(hostNews, f);
    }

    // ---- The walkthrough ----

    Tour tour;
    /** The walkthrough is up (its install board shows what is installing; outside it nothing does). */
    boolean inTour() { return tour != null; }
    /** The walkthrough of a first start: shown at once (no library first), and the opening plays when it ends. */
    private boolean coldTour, withOpeningAfterTour, cardHeld;

    /** A track started while the walkthrough or the opening was up: its card now, once they are gone. */
    private void showHeldCard() {
        if (!cardHeld || card == null || dimmed || tour != null || opening != null) return;
        cardHeld = false;
        if (Prefs.get(this).getBoolean(Prefs.MENU_MUSIC, true) && cardFits()) card.show(music.title(), Music.COLLECTION, true);
    }

    /** The end of a first start's walkthrough: the music steps aside for the opening's cue, then comes back. */
    private void openingAfterTour() {
        if (Ui.still() || isFinishing()) { breach.intro(); root.postDelayed(this::showHeldCard, 900); return; }
        if (Prefs.get(this).getBoolean(Prefs.MENU_MUSIC, true)) cardHeld = true;   // back with the music, after the opening
        music.want(false);
        opening = new Opening(this, root, dual ? deckRoot : null, () -> breach.intro(), () -> {
            opening = null;
            toMainAction();
            if (started && !dimmed) music.want(true);
            root.postDelayed(this::showHeldCard, 700);
            root.postDelayed(this::maybePromptUpdate, 900);
        });
    }

    /** The first-run walkthrough (also from Settings): the real screens, one thing lit at a time. */
    void startTour() {
        if (tour != null || dimmed || isFinishing()) return;
        // The update prompt is up (a first start that found a newer version): the walkthrough waits its turn.
        if (UpdatePrompt.open && dialogs.getChildCount() > 0) { root.postDelayed(this::startTour, 1500); return; }
        while (dialogs.getChildCount() > 0) dialogs.removeViewAt(0);
        tab(0);
        // On one screen the track card would lie on the walkthrough's title: it leaves now and comes back at the end.
        if (!dual && card != null) { card.away(); cardHeld = true; }
        final boolean thenOpening = withOpeningAfterTour;
        withOpeningAfterTour = false;
        tour = new Tour(this, shell, () -> {
            tour = null;
            host.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            nav.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            tab(0);
            toMainAction();
            if (thenOpening) { openingAfterTour(); return; }
            root.postDelayed(this::showHeldCard, 500);
            root.postDelayed(this::maybePromptUpdate, 600);   // an answer that came in during the walkthrough
        });
        if (coldTour) { tour.cold(); coldTour = false; }
        // Ten short pages (owner, 2026-12-27: shorter, "it's the first impression people get of our app"), set-up first
        // so the installs start on page five and run while the rest is read: name, what each game needs, finding the
        // files, where the games go; then reports, backups, the keys, Horde bots. A page about the graphics chip comes
        // in only when there is something to do or to know. What the app shows by itself (its updates, its two
        // screens, a card for each game) has no page of its own. Wording rule: title updates and extra content are
        // things the player provides themselves; nothing says or hints where they come from.
        // No "!" in the welcome title: the title face has no such mark.
        // The performance-report card replaces the separate notice, so the player is not told twice.
        Prefs.get(this).edit().putBoolean(Prefs.PERF_NOTICE, true).apply();
        Device.Info chip = Device.info(this);
        final boolean staged = dual || wide;   // the full stage; only a very small screen keeps the card
        // The controller's own buttons, drawn (PadButton), instead of "A: next. B: back." in words.
        // The chip step, only for a player it has something for (chipNews): a driver recommended for this chip that is
        // not in use, offered in one press (owner, 2026-12-23), or a warning. The update list may arrive after the
        // walkthrough is up, so this is asked again on the way to the step.
        final Tour.Step chipStep = new Tour.Step(T.t("Baird's Field Modifications"), Device.title(chip) + "\n\n" + chipWords(chip))
                .at(0).when(() -> chipNews(chip));
        chipStep.live(() -> {
            Drivers.Offer f = Drivers.recommendedOffer(this);
            if (f == null) return null;
            // Already on it (fetched on this very page): say so, instead of offering what the player has.
            String driver = Drivers.wanted(this) == null
                    ? T.t("You are on the recommended driver for this chip: {0}, by {1}.")
                    : T.t("A recommended driver for this chip is ready: {0}, by {1}. It is not ours: it is downloaded from its author's own release and checked by us before it is used.");
            return Device.title(chip) + "\n\n" + chipWords(chip) + "\n\n" + driver.replace("{0}", f.name).replace("{1}", f.author);
        }).before(() -> {
            final Drivers.Offer f = Drivers.recommendedOffer(this);
            if (f == null) { chipStep.action = null; chipStep.act = null; return; }
            final String get = T.t("Get {0}").replace("{0}", f.name);
            // While it downloads the button counts up; afterwards it is the button again, or its check mark.
            chipStep.offer(get, () -> Screens.getDriver(this, f,
                    pct -> { chipStep.action = pct + "%"; if (tour != null) tour.recheck(); },
                    () -> { chipStep.action = get; if (tour != null) tour.recheck(); }));
        }).done(() -> Drivers.recommendedOffer(this) != null && Drivers.wanted(this) == null);
        Tour.Step welcome = new Tour.Step(T.t("Welcome to Delta"),
                T.t("Your Gears games, together in one place. Let's get you set up.\n\nStay connected to the internet for the next few minutes: the game code downloads while you go through this."))
                .at(0).offer(T.t("Language"), () -> Screens.languageDialog(this));
        // Two screens: the buttons are on the lower screen's deck (TourDeck), so the words get the whole top screen.
        if (!dual) welcome.view(buttonsKey(ui, false));
        // Android's three permissions right after the welcome, asked with one press (owner, 2026-12-27: "ask for
        // everything once"). Android has no single question for them, each is a switch on a page of its own: flipping one
        // brings this back to the front by itself (backWhen) and the next page follows (askNext, onResume). Files first:
        // the search and the game code start while the next pages are read. Updates last: some Android versions restart
        // an app that was just given that one (Prefs.TOUR_GATE brings the walkthrough back to this page).
        final Tour.Step gate = new Tour.Step(T.t("Clearance from Control"),
                T.t("Android keeps three switches, each on its own page. Press once, flip each switch, and the next page opens by itself.\n\nFiles: finds your games, title updates and add-ons. Your files are never changed.\n\nBrightness: lets you change it from inside a game.\n\nUpdates: lets the app install its own new versions."))
                .at(0).offer(gateWords(), this::askNext).done(() -> missing() == 0);
        gate.before(() -> gate.action = gateWords());
        gateStep = gate;
        tour.add(welcome)
                // The player name, asked right here (owner, 2026-12-06: "just prompt them to change it right then and
                // there"): the box opens by itself when the step comes up; Set your name opens it again.
                .add(gate)
                .add(new Tour.Step(T.t("Sound Off"),
                        T.t("What do we call you? Your name goes into every game: its menus, your profile and your achievements. You can change it any time in Settings."))
                        .at(0).offer(T.t("Set your name"), this::askName)
                        .done(() -> !Prefs.cleanName(Prefs.get(this).getString(Prefs.PLAYER_NAME, "")).isEmpty())
                        .onShow(this::askName));
        Tour.Step needs = new Tour.Step(T.t("The Allfathers' Orders"),
                T.t("Add only the games you want, in any order. The rest can come later.\n\nEach game needs two things you provide yourself:")).at(0);
        if (staged) needs.top(() -> NeedsCard.build(this)); else needs.view(NeedsCard.build(ui));
        // While the player reads on, the device and microSD card are searched and the game code downloads (Finder,
        // AutoPacks); this card fills in as they go.
        Tour.Step files = new Tour.Step(T.t("The Fenix Archives"),
                T.t("Emergence Native finds your games, title updates and add-ons by itself, on this device and your microSD card, even inside .zip and .7z files. It only reads; your files are never changed.")
                        + (Finder.allowed() ? "" : T.t("\n\nAndroid asks once: switch on file access for Emergence Native, then come back.")))
                .at(0).offer(Finder.allowed() ? T.t("Add-ons?") : T.t("Allow file access"), () -> { if (Finder.allowed()) askRaam(); else { Finder.ask(this); backWhen(Finder::allowed); } })
                .done(() -> Finder.allowed() && Prefs.get(this).contains(Prefs.RAAM_LOOK))
                .onShow(() -> { if (Finder.allowed()) askRaam(); })
                .onArrive(this::askVersions);
        filesStep = files;
        if (staged) files.top(() -> new FoundCard(this)); else files.view(new FoundCard(ui));
        // Where the games live (owner, 2026-12-06: "ask where they want the games to be stored... before the backups").
        // Choosing starts the installs of every game found (AutoSetup); with no microSD card there is nothing to
        // choose, so the device is taken and the installs start as the step comes up. Once chosen, the page says what
        // happens to everything else (it was a page of its own, with the same board beside it).
        Tour.Step depot = new Tour.Step(T.t("Supply Depot"),
                T.t("Where should your games live? Each takes about 8 GB. This device is fastest; a microSD card is slower to install to and can load more slowly.\n\nAs soon as you choose, every game we found starts installing, one after another, while you carry on."))
                .at(0).offer(T.t("Choose where"), this::chooseStorage)
                .done(() -> Prefs.get(this).contains(Prefs.GAME_STORAGE) || Games.anyInstalled(this))
                .onShow(this::chooseStorage)
                .live(() -> {
                    if (Games.card(this) != null && !Prefs.get(this).contains(Prefs.GAME_STORAGE) && !Games.anyInstalled(this)) return null;
                    String need = cargoWords();
                    return need != null ? need : T.t("Games we found install by themselves, one after another, while you carry on. Anything else: press the game's main button on its card and choose your files.\n\nNo title update yet? Install the game now and add it later; the game tells you which one it needs.");
                });
        if (staged) depot.top(() -> new InstallsCard(this)); else depot.view(new InstallsCard(this, ui));
        // The keys. Three versions: a device played on the glass is
        // shown the touch controls; two screens also say what the lower one does while playing.
        final boolean glass = !dual && TouchCard.wanted(this);
        String keys = glass
                ? T.t("Play right on the screen. A stick appears under each thumb: left to move, right to look. In menus, swipe to move and tap to choose. Connect a controller and it takes over.\n\nThe first tag on the top edge opens the session panel.")
                : QuickKeysPage.binds(this).isStandard()
                        ? T.t("Change volume and brightness without leaving the game: hold Select, then use the right stick or the bumpers.")
                        : String.format(T.t("Change volume and brightness without leaving the game: hold %s, then press one of the keys shown here."),
                                QuickKeysPage.name(QuickKeysPage.binds(this).get(org.emergencenative.host.QuickBinds.HOLD)));
        if (!glass) keys += "\n\n" + T.t("Rather use other keys? Change both sets in Settings > In game > Quick keys.");
        if (dual) keys += "\n\n" + T.t("While you play, touch the lower screen to see your controls.");
        final String keyWords = keys;
        Tour.Step quickKeys = new Tour.Step(T.t("Hands on the Lancer"), keyWords)
                .at(0);
        if (staged) quickKeys.top(() -> glass ? TouchCard.build(this) : QuickKeysCard.build(this)); else quickKeys.view(glass ? TouchCard.build(ui) : QuickKeysCard.build(ui));
        // Bot teammates in Horde: said once here so players know it exists (owner, 2026-12-23), with one press to
        // switch it on for the games that have it, and the squad drawn filling up as it is pressed (SquadCard).
        Tour.Step squad = new Tour.Step(T.t("Fill the Squad"),
                        T.t("Only in Emergence Native: bot teammates in Horde. Gears of War 2 and 3 can fill your squad to five with the games' own bots, fighting on your team.\n\nSwitch it on here, or any time on a game's Details page."))
                        .at(0).offer(T.t("Turn on Horde bot teammates"), () -> {
                            android.content.SharedPreferences.Editor e = Prefs.get(this).edit();
                            for (String id : org.emergencenative.host.GameHostActivity.HORDE_BOTS.keySet()) e.putBoolean(Prefs.HORDE_BOTS + id, true);
                            e.apply();
                        }).done(() -> {
                            for (String id : org.emergencenative.host.GameHostActivity.HORDE_BOTS.keySet())
                                if (!Prefs.get(this).getBoolean(Prefs.HORDE_BOTS + id, false)) return false;
                            return true;
                        });
        if (staged) squad.top(() -> SquadCard.build(this)); else squad.view(SquadCard.build(ui));
        tour.add(needs).add(files).add(depot).add(chipStep)
                .add(new Tour.Step(T.t("The Coalition Needs You"),
                        T.t("Emergence Native is a work in progress. Fixes arrive as updates, and the app offers them by itself.\n\nAfter you play, a short performance summary goes to the project: frame rates, slow moments, missing shaders, the map you were on and your device's chip. No account, no saves, no names. It shows us what to fix on devices we don't own.\n\nTurn it off any time in Settings, under Player."))
                        .at(0))
                .add(new Tour.Step(T.t("Never Leave a Gear Behind"),
                        T.t("Storage holds your saves for every game. Choose or create a backup folder and your saves are copied there by themselves; your profile and achievement progress are kept beside them.\n\nNo backup folder yet? Make a new one in the picker with its new-folder button, then use it.\n\nSaves also move in and out, to and from other Xbox 360 emulators."))
                        .at(TAB_STORAGE).offer(T.t("Choose or create a backup folder"), () -> pickTree(tree -> backupFolderChosen(tree, null)))
                        // Picked: say where, and the button becomes Confirm (owner, 2026-12-06)
                        .chosen(() -> Saves.tree(this) == null ? null : Saves.treeName(this), T.t("Confirm")))
                .add(quickKeys)
                .add(squad)
                .add(new Tour.Step(T.t("Tip of the Spear"),
                        T.t("Squad's ready to move. Choose a game to set up or play. Its Details page has the rest: frame rate, graphics and extra content.\n\nReplay this from Settings > Help > Quick start."))
                        .at(0));
        if (dual) tour.upper(root); else if (staged) tour.solo();
        shell.addView(tour, shell.indexOfChild(dialogs), Kit.fill());
        host.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        nav.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        tour.start();
        if (Prefs.get(this).getBoolean(Prefs.TOUR_GATE, false)) {   // restarted by Android on the permission page
            Prefs.get(this).edit().remove(Prefs.TOUR_GATE).apply();
            tour.jump(gate);
        }
    }

    private Tour.Step gateStep;

    private boolean mayBright() { return android.provider.Settings.System.canWrite(this); }
    private boolean mayUpdate() { try { return getPackageManager().canRequestPackageInstalls(); } catch (RuntimeException e) { return true; } }
    private int missing() { return (Finder.allowed() ? 0 : 1) + (mayBright() ? 0 : 1) + (mayUpdate() ? 0 : 1); }
    private String gateWords() { return missing() == 3 ? T.t("Allow all three") : T.t("Allow the rest"); }

    /** What Android's page is open for, while the walkthrough asks for its permissions one after the other. */
    private java.util.function.BooleanSupplier asked;

    /** Opens Android's page for the first permission still missing; onResume goes on to the next once it is given. */
    private void askNext() {
        asked = null;
        if (isFinishing() || missing() == 0) return;
        if (!Finder.allowed()) { asked = Finder::allowed; Finder.ask(this); backWhen(asked); return; }
        if (!mayBright() && page(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS)) { asked = this::mayBright; backWhen(asked); return; }
        if (mayUpdate()) return;
        Prefs.get(this).edit().putBoolean(Prefs.TOUR_GATE, true).commit();   // written now: Android may end the app next
        if (page(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)) { asked = this::mayUpdate; backWhen(asked); }
    }

    private boolean page(String action) {
        try { startActivity(new Intent(action, android.net.Uri.parse("package:" + getPackageName()))); return true; } catch (RuntimeException e) { return false; }
    }

    /**
     * Android's switch for a permission is open over this: once it is on, come back to the front by itself, so nobody
     * has to find the way (allowed because this activity is under Android's page in the same task). Coming back by
     * hand ends the watch.
     */
    private void backWhen(java.util.function.BooleanSupplier granted) {
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            int ticks;
            @Override public void run() {
                if (isFinishing() || isDestroyed() || ++ticks > 600 || ticks > 4 && hasWindowFocus()) return;
                if (granted.getAsBoolean()) {
                    try { startActivity(new Intent(MainActivity.this, MainActivity.class)); } catch (RuntimeException ignored) {}
                    return;
                }
                h.postDelayed(this, 300);
            }
        }, 600);
    }

    /** The chip page has something to say: a driver worth fetching, a known fault, or a chip the games run badly on. */
    private boolean chipNews(Device.Info chip) {
        if (Drivers.recommendedOffer(this) != null && Drivers.wanted(this) != null) return true;
        if (!Device.faultyGames(chip).isEmpty()) return true;
        switch (chip.verdict) { case WEAK: case EARLY: case UNSUPPORTED: return true; default: return false; }
    }

    private static String chipWords(Device.Info chip) {
        String faults = Device.faultyGames(chip);
        return Device.about(chip) + (faults.isEmpty() ? "" : "\n\n" + Device.faultAbout(chip, faults));
    }

    /**
     * Where the games live: this device or the microSD card, with the free space of each. Picking starts the
     * installs of the games that were found. Without a card, the device is taken without asking. Once a game is
     * installed the choice stays as it is (moving games is not offered yet).
     */
    void chooseStorage() {
        if (Games.anyInstalled(this)) { Prefs.get(this).edit().putInt(Prefs.GAME_STORAGE, Prefs.get(this).getInt(Prefs.GAME_STORAGE, 0)).apply(); if (tour != null) tour.recheck(); return; }
        java.io.File card = Games.card(this);
        if (card == null) { storageChosen(0); return; }
        LinearLayout p = Screens.panel(this, T.t("Supply Depot"), T.t("Where should your games live?"), T.t("Each game takes about 8 GB. Your saves and settings go with them.\n\nThis device is the better choice when there's room: installs are several times faster, and games load faster too. A microSD card works, but writing to it is slow, and a slow card can also load textures late in a game."));
        View device = Kit.row(ui, Art.STORAGE, T.t("This device"), free(getExternalFilesDir(null)) + T.t(" free  ·  recommended: fastest to install and load"), null, v -> { closeDialog(); storageChosen(0); });
        View sd = Kit.row(ui, Art.STORAGE, T.t("microSD card"), free(card) + T.t(" free  ·  slower to install, may load more slowly"), null, v -> { closeDialog(); storageChosen(1); });
        Kit.add(p, device, -1, -2, 14);
        Kit.add(p, sd, -1, -2, 8);
        dialog(p, device);
    }

    /** The walkthrough's file step, so coming back from Android's file access page can ask about add-ons. */
    private Tour.Step filesStep;

    /**
     * Whether to look for add-ons too (owner, 2026-12-06: "the finding files should ask if we want it to also find
     * RAAMs Shadow"; 2026-12-22, with the map packs: "make it skippable if they don't have it but make sure to
     * prompt for ease of the user and hold their hand"). Yes: what is found is listed with the games and installed
     * by itself after its game. No, or none owned: they are left off; any can still be added from its game's
     * Details. One question for all of them, and it says that having none is fine.
     */
    void askRaam() { askAddons(false); }

    /** preview: shown whatever was answered before, and its answers only close it (design review). */
    void askAddons(final boolean preview) {
        if ((!preview && Prefs.get(this).contains(Prefs.RAAM_LOOK)) || dialogs.getChildCount() > 0) return;
        // The heading face has no question mark (nor "!"), so the heading names the subject and the rows answer it.
        // Kept short: on a single wide screen a dialog has about 390 dp of height and does not scroll.
        LinearLayout p = Screens.panel(this, T.t("Optional"), T.t("Add-ons for your games"),
                T.t("RAAM's Shadow and the multiplayer map packs, if you own them: locate and provide your own. Whatever Emergence Native finds installs by itself after its game.\n\nNone? That's fine. The games are complete without them."));
        View yes = Kit.row(ui, Art.PLUS, T.t("Yes, look for them"), T.t("Listed with your games, installed after each game"), null, v -> { closeDialog(); if (!preview) raamAnswered(true); });
        View no = Kit.row(ui, Art.CHEVRON, T.t("I don't have any"), T.t("Add them any time from a game's Details, under Extra content"), null, v -> { closeDialog(); if (!preview) raamAnswered(false); });
        Kit.add(p, yes, -1, -2, 14);
        Kit.add(p, no, -1, -2, 8);
        dialog(p, yes);
    }

    /**
     * After the walkthrough: add-ons found on the device that are not installed are offered once, all together
     * (owner, 2026-12-22: "really clean to add after the fact"). A pack copied to the card later, a game set up
     * later, or an update that brings a new kind of add-on: the next look finds them and this asks. "Add all" puts
     * them in one after another; "Not now" leaves them on each game's Extra content page, marked as found. Either
     * way these are not asked about again.
     */
    private int offerTries;
    /** Design review: the next offer lists every add-on found, installed or asked about or not, and changes nothing. */
    private boolean offerPreview;

    void offerAddons() {
        final boolean preview = offerPreview;
        if (isFinishing() || games.demo != null || (!preview && !Prefs.get(this).getBoolean(Prefs.TOUR_DONE, false))) return;
        Addons.Job running = Addons.job;
        // Something else has the screen (the opening, a dialog, a game) or the look is still going: asked a little
        // later instead of not at all, a few times, then left for the next start.
        if (tour != null || dimmed || dialogs == null || dialogs.getChildCount() > 0 || !Finder.looked() || Finder.scanning()
                || games.checking() || (running != null && running.running())) {
            if (offerTries++ == 0) Journal.note("add-ons", "offer waits: tour " + (tour != null) + ", dimmed " + dimmed + ", dialog " + (dialogs != null && dialogs.getChildCount() > 0)
                    + ", looked " + Finder.looked() + ", looking " + Finder.scanning());
            if (offerTries < 20 && root != null) root.postDelayed(this::offerAddons, 3000);
            return;
        }
        offerTries = 0;
        offerPreview = false;
        final java.util.Set<String> asked = new java.util.HashSet<>(Prefs.get(this).getStringSet(Prefs.ADDONS_OFFERED, new java.util.HashSet<String>()));
        final java.util.List<Finder.Found> offer = new java.util.ArrayList<>();
        // One row per game: its emblem, its name, what was found for it and how much that is.
        final java.util.List<View> gameRows = new java.util.ArrayList<>();
        long bytes = 0;
        Games.Game firstGame = null;
        for (Games.Game g : Games.ALL) {
            if (!preview && games.status(g).state != Games.State.READY) continue;
            StringBuilder names = new StringBuilder();
            long gameBytes = 0;
            for (Finder.Found f : Finder.addons(g)) {
                if (!preview && (asked.contains(g.id + "/" + f.addon) || Addons.installed(this, g, f.addon))) continue;
                offer.add(f);
                gameBytes += f.size;
                String name = Finder.what(f);
                names.append(names.length() == 0 ? "" : ",  ").append(name.endsWith(" Map Pack") ? name.substring(0, name.length() - 9) : name);
            }
            if (names.length() == 0) continue;
            bytes += gameBytes;
            if (firstGame == null) firstGame = g;
            LinearLayout row = Kit.row(ui, null, g.title, names.toString(), Games.size(gameBytes), null);
            Kit.Seal seal = new Kit.Seal(ui, g.kind, g.tint);
            seal.tile = true;
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40));
            sp.rightMargin = Ui.dp(14);
            row.addView(seal, 0, sp);
            gameRows.add(row);
        }
        if (offer.isEmpty()) {
            int found = 0;
            StringBuilder why = new StringBuilder();
            for (Games.Game g : Games.ALL) { int n = Finder.addons(g).size(); found += n; if (n > 0) why.append(g.id).append(' ').append(games.status(g).state).append(", "); }
            if (found > 0) Journal.note("add-ons", "nothing to offer of " + found + " found: " + why + asked.size() + " asked before");
            return;
        }
        final Games.Game open = firstGame;
        final Runnable remember = () -> {
            for (Finder.Found f : offer) asked.add(f.game.id + "/" + f.addon);
            Prefs.get(this).edit().putStringSet(Prefs.ADDONS_OFFERED, asked).apply();
        };
        Journal.note("add-ons", offer.size() + " found and offered");
        LinearLayout p = Screens.panel(this, T.t("Add-ons"), offer.size() == 1 ? T.t("Found an add-on you own") : T.t("Found add-ons you own"),
                (offer.size() == 1 ? T.t("Add it to its game? About ") : T.t("Add them to their games? About ")) + Games.size(bytes)
                        + T.t(", and your files are only read."));
        // The rows scroll inside the panel when they do not fit (a wide single screen is short), so the buttons
        // always stay on screen; the buttons sit side by side for the same reason.
        LinearLayout list = Kit.column(ui);
        for (int i = 0; i < gameRows.size(); i++) Kit.add(list, gameRows.get(i), -1, -2, i == 0 ? 0 : 6);
        android.widget.ScrollView scroll = new android.widget.ScrollView(ui) {
            @Override protected void onMeasure(int w, int h) {
                android.graphics.Rect seen = new android.graphics.Rect();
                getWindowVisibleDisplayFrame(seen);
                int cap = Math.max(Ui.dp(64), seen.height() - Ui.dp(250));
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list, new FrameLayout.LayoutParams(-1, -2));
        Kit.add(p, scroll, -1, -2, 14);
        LinearLayout buttons = new LinearLayout(ui);
        buttons.setClipChildren(false); buttons.setClipToPadding(false);
        View yes = Kit.button(ui, offer.size() == 1 ? T.t("Add it") : T.t("Add all ") + offer.size(), Plate.PRIMARY, v -> {
            closeDialog();
            if (preview) return;
            remember.run();
            for (Finder.Found f : offer)
                for (Addons.Addon x : Addons.list(f.game)) if (x.id.equals(f.addon)) Addons.queue(this, f.game, x, f.uri());
            go(new AddonsScreen(this, open));
        });
        View later = Kit.button(ui, T.t("Not now"), Plate.SECONDARY, v -> {
            closeDialog();
            if (preview) return;
            remember.run();
            Toast.makeText(this, T.t("They stay on each game's Details, under Extra content."), Toast.LENGTH_LONG).show();
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, Ui.dp(56), 1f);
        lp1.rightMargin = Ui.dp(10);
        buttons.addView(later, lp1);
        buttons.addView(yes, new LinearLayout.LayoutParams(0, Ui.dp(56), 1.5f));
        Kit.add(p, buttons, -1, -2, 16);
        dialog(p, yes);
        // Shown counts as asked: closing it another way (a tap beside it, Back) must not bring it up again.
        if (!preview) remember.run();
    }
    private void raamAnswered(boolean yes) {
        Prefs.get(this).edit().putBoolean(Prefs.RAAM_LOOK, yes).apply();
        Journal.note("add-ons", yes ? "look for them" : "not wanted");
        if (yes && Prefs.get(this).contains(Prefs.GAME_STORAGE)) AutoSetup.start(this);
        if (tour != null) tour.recheck();
        askVersions();
    }

    /**
     * In the walkthrough, from its file step on: a game found in more than one version asks which one to install,
     * one game at a time, so the installs that start at the next step take the right disc and its own title update.
     */
    void askVersions() {
        // After the dialog that came before has faded out (closeDialog takes it away a moment later).
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            if (tour == null || filesStep == null || !tour.reached(filesStep) || isFinishing()) return;
            // Still looking: ask once the look has finished (it may find the second copy).
            if (Finder.scanning() || games.checking()) { askVersions(); return; }
            AutoSetup.askNextVersion(this, () -> { if (tour != null) tour.recheck(); askVersions(); });
        }, Ui.ms(140) + 160);
    }

    private static String free(java.io.File f) {
        try { return Games.size(new android.os.StatFs(f.getPath()).getAvailableBytes()); } catch (RuntimeException e) { return "?"; }
    }

    private void storageChosen(int where) {
        Prefs.get(this).edit().putInt(Prefs.GAME_STORAGE, where).apply();
        games.filesChanged(null);
        Journal.note("storage", where == 0 ? "games on this device" : "games on the microSD card");
        AutoSetup.start(this);
        if (tour != null) tour.recheck();
    }

    /** A next, B back, and Skip whenever: the walkthrough's controls as the pad's own buttons. */
    private static View buttonsKey(Context c, boolean big) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(big ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        l.setGravity(big ? Gravity.START : Gravity.CENTER_VERTICAL);
        View a = Kit.prompt(c, "A", T.t("Next"), true), b = Kit.prompt(c, "B", T.t("Back"), big);
        l.addView(a);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        if (big) lp.topMargin = Ui.dp(18); else lp.leftMargin = Ui.dp(28);
        l.addView(b, lp);
        TextView skip = Ui.text(c, T.t("Skip whenever you like."), big ? 16f : 14f, Ui.MUTED);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        if (big) sp.topMargin = Ui.dp(22); else sp.leftMargin = Ui.dp(28);
        l.addView(skip, sp);
        return l;
    }

    /** The cursor's home: the walkthrough while it is up, otherwise the open screen's main action. */
    private void home() {
        if (tour != null) tour.focus();
        else if (!stack.isEmpty()) stack.get(stack.size() - 1).focus();
    }

    private static boolean isInside(View v, View root) {
        for (android.view.ViewParent p = v.getParent(); p != null; p = p.getParent()) if (p == root) return true;
        return false;
    }

    // ---- Dialog layer ----

    void dialog(View panel, View focus) { dialog(panel, focus, 520); }

    /** A dialog up to this many dp wide (a long note reads better wide than tall on a short screen). */
    void dialog(View panel, View focus, int widthDp) {
        FrameLayout scrim = new FrameLayout(ui) {
            // Nothing may leave the screen, whatever a dialog holds: one without a scrolling part that is taller than
            // the screen is drawn smaller until it fits (one with a scrolling part keeps to the screen by itself).
            private float fit = 1;
            @Override protected void measureChildWithMargins(View k, int w, int uw, int h, int uh) {
                super.measureChildWithMargins(k, w, uw, h, uh);
                int room = MeasureSpec.getSize(h) - Ui.dp(16);
                if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED || room <= 0 || scroller(k) != null) return;
                super.measureChildWithMargins(k, w, uw, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0);
                float f = Math.min(1, room / (float) Math.max(1, k.getMeasuredHeight()));
                if (Math.abs(f - fit) < 0.005f) return;
                fit = f;
                Journal.note("dialog", "too tall for the screen, drawn at " + Math.round(f * 100) + "%");
                k.post(() -> { k.animate().cancel(); k.setTranslationY(0); k.setScaleX(f); k.setScaleY(f); });
            }
        };
        scrim.setBackgroundColor(0xC7000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> closeDialog());
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.min(Ui.dp(widthDp),
                ui.getResources().getDisplayMetrics().widthPixels - Ui.dp(32)), -2, Gravity.CENTER);
        panel.setClickable(true);
        Kit.fitRows(panel, lp.width - panel.getPaddingLeft() - panel.getPaddingRight());
        // A view with a click takes the cursor too: after a touch, the first key put it on the dark behind the panel, where
        // nothing answers. Only the controls in the panel may hold it.
        scrim.setFocusable(false); panel.setFocusable(false);
        scrim.addView(panel, lp);
        scrim.setTag(uiFocus());   // where the cursor goes back to when the dialog closes
        dialogs.addView(scrim, Kit.fill());
        if (card != null) card.away();   // the music card lives above the dialog layer and would cover the panel
        UiFeedback.dialog(this);
        host.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        nav.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (!Ui.still()) {
            scrim.setAlpha(0); scrim.animate().alpha(1).setDuration(180).start();
            panel.setScaleX(0.94f); panel.setScaleY(0.94f); panel.setTranslationY(Ui.dp(14));
            panel.animate().scaleX(1).scaleY(1).translationY(0).setDuration(320).setInterpolator(Ui.OUT).start();
        }
        if (focus != null) focus.post(focus::requestFocus);
    }

    /** A dialog is up (auto setup waits with its own question until it is gone). */
    boolean dialogOpen() { return dialogs != null && dialogs.getChildCount() > 0; }

    void closeDialog() {
        if (dialogs.getChildCount() == 0) return;
        if (listen != null) listen.closed();
        final View scrim = dialogs.getChildAt(dialogs.getChildCount() - 1);
        UiFeedback.dismissed(this);
        keyboard(scrim, false);   // a dialog with a text box must not leave the keyboard behind
        if (tour == null) {
            host.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            nav.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }
        scrim.animate().alpha(0).setDuration(Ui.ms(140)).withEndAction(() -> dialogs.removeView(scrim)).start();
        // Back on the control that opened the dialog (a controller player lost their place when it went to the
        // top of the page); the page's own first control if that one has gone.
        View back = scrim.getTag() instanceof View ? (View) scrim.getTag() : null;
        if (back == null || !back.isAttachedToWindow() || !back.isShown() || !back.requestFocus()) home();
    }

    // ---- Controller: A selects, B goes back, LB/RB change section ----

    private View uiFocus() { return dual ? deck.getCurrentFocus() : getCurrentFocus(); }

    /** When an arrow was last pressed and on which controller: a focus change soon after it is a cursor move. */
    private long arrowAt;
    private int arrowDevice = -1;

    /** Sound and rumble for a press the screen will act on (UiFeedback). */
    private void feedback(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() != 0 || dimmed) return;
        int code = e.getKeyCode();
        if (code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_RIGHT) {
            arrowAt = android.os.SystemClock.uptimeMillis(); arrowDevice = e.getDeviceId();
        } else if (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_BUTTON_X || code == KeyEvent.KEYCODE_BUTTON_Y || code == KeyEvent.KEYCODE_BUTTON_START
                || code == KeyEvent.KEYCODE_BUTTON_SELECT && tour == null && !dialogOpen() && !stack.isEmpty() && stack.get(stack.size() - 1) instanceof Screens.Library) {
            if (uiFocus() != null || tour != null || code != KeyEvent.KEYCODE_BUTTON_A) UiFeedback.selected(this, e.getDeviceId());
        } else if (code == KeyEvent.KEYCODE_BUTTON_L1 || code == KeyEvent.KEYCODE_BUTTON_R1) {
            arrowAt = android.os.SystemClock.uptimeMillis(); arrowDevice = e.getDeviceId();
        }
    }

    /** The dialog that waits for a button (quick keys, the player's own buttons), and after it the rest of the press it took. Null before the first. */
    PadListen listen;
    /** What is pushed on each pad: sticks, D-pad and triggers (QuickBinds bits). */
    private final android.util.SparseIntArray padPushes = new android.util.SparseIntArray();

    /** Every stick event of either screen's window comes by here first. True when the quick keys' dialog took it. */
    private boolean listening(android.view.MotionEvent e) {
        if (!org.emergencenative.host.QuickPad.isStick(e)) return false;
        int pad = e.getDeviceId(), was = padPushes.get(pad), now = org.emergencenative.host.QuickPad.pushed(e, was);
        padPushes.put(pad, now);
        if (listen == null || !listen.motion(was, now)) return false;
        Ui.lastInput = android.os.SystemClock.uptimeMillis();
        stickStop();
        return true;
    }

    /** Shell shortcuts. Returns null when the press was used up, otherwise the event the controls should see. */
    private KeyEvent route(KeyEvent e) {
        int code = e.getKeyCode();
        if (dimmed) return code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN ? e : null;
        feedback(e);
        if (tour != null && dialogs.getChildCount() == 0) {
            if (code == KeyEvent.KEYCODE_BUTTON_L1 || code == KeyEvent.KEYCODE_BUTTON_R1) return null;
            // X: the step's own action (set your name, choose a folder), as the lower screen's deck shows it.
            if (code == KeyEvent.KEYCODE_BUTTON_X) {
                if (e.getAction() == KeyEvent.ACTION_UP) { if (tour.decked()) tour.secondary(); else tour.act(); }
                return null;
            }
            // Two screens: the lower screen is the walkthrough's deck, with nothing to move a cursor over.
            if (tour.decked() && (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                    || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) return null;
            // A before the cursor is anywhere (a fresh start, or after touching the screen) already means Next.
            if ((code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) && (tour.decked() || !tour.hasFocus())) {
                // The last Next of a first start ends the walkthrough at once (tour is null afterwards).
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    if (tour.decked()) tour.primary(); else tour.advance();
                    if (tour != null) tour.focus();
                }
                return null;
            }
        }
        // Home/Guide, where the device hands it to apps: ask before leaving (A yes, B no); again takes the question away.
        if (code == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (e.getAction() == KeyEvent.ACTION_UP) exitPrompt();
            return null;
        }
        if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_ESCAPE) {
            if (e.getAction() == KeyEvent.ACTION_UP && back()) { UiFeedback.wentBack(this, e.getDeviceId()); return null; }
            if (e.getAction() == KeyEvent.ACTION_DOWN) return null;
        }
        if (code == KeyEvent.KEYCODE_BUTTON_Y) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) toggleMusic();
            return null;
        }
        // X, Start and Select belong to the screen in front (in the library: details, play, and the player's name).
        if ((code == KeyEvent.KEYCODE_BUTTON_X || code == KeyEvent.KEYCODE_BUTTON_START || code == KeyEvent.KEYCODE_BUTTON_SELECT) && tour == null
                && dialogs.getChildCount() == 0 && !stack.isEmpty()) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) stack.get(stack.size() - 1).key(code);
            return null;
        }
        if (code == KeyEvent.KEYCODE_BUTTON_A)
            return new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(), KeyEvent.KEYCODE_DPAD_CENTER,
                    e.getRepeatCount(), e.getMetaState(), e.getDeviceId(), e.getScanCode(), e.getFlags(), e.getSource());
        // First controller press after touch: put the cursor on the screen's main action, not the top-left corner.
        if (e.getAction() == KeyEvent.ACTION_DOWN && uiFocus() == null && dialogs.getChildCount() == 0
                && !stack.isEmpty() && code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_CENTER) {
            home();
            if (uiFocus() != null && (tour == null || code != KeyEvent.KEYCODE_DPAD_CENTER)) return null;
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN && dialogs.getChildCount() == 0 && stack.size() == 1) {
            if (code == KeyEvent.KEYCODE_BUTTON_R1) { turn(1, e.getRepeatCount() > 0); return null; }
            if (code == KeyEvent.KEYCODE_BUTTON_L1) { turn(-1, e.getRepeatCount() > 0); return null; }
        }
        return e;
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) { Ui.lastInput = android.os.SystemClock.uptimeMillis(); return super.dispatchTouchEvent(e); }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        Ui.lastInput = android.os.SystemClock.uptimeMillis();
        if (breach != null) breach.invalidate();   // wake the background at once if it was resting
        DeckBackdrop.wake();
        // Any key ends the opening; that press does nothing else.
        if (opening != null) { if (e.getAction() == KeyEvent.ACTION_DOWN) opening.skip(); return true; }
        if (listen != null && listen.key(e)) return true;   // before anything here gives the button a meaning of its own
        KeyEvent r = route(e);
        if (r == null) return true;
        // In dual mode the controls live on the deck whichever screen was touched last.
        return dual ? deck.pass(r) : super.dispatchKeyEvent(r);
    }

    @Override public void onBackPressed() { if (!dimmed && !back()) super.onBackPressed(); }

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) Ui.immersive(getWindow()); else stickStop();
    }

    /** The lower screen as the launcher's control deck. Lives only while this activity is in front. */
    private final class Deck extends Presentation {
        Deck(Display display) { super(MainActivity.this, display); }
        /**
         * Controller presses arrive at the upper window (the system gives keys to the screen in front), so this
         * window never sees them itself: it has to leave touch mode and move the cursor by its own hand.
         */
        boolean pass(KeyEvent e) {
            int code = e.getKeyCode();
            boolean arrow = code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_RIGHT;
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            View decor = getWindow().getDecorView();
            if (down && (arrow || code == KeyEvent.KEYCODE_DPAD_CENTER) && (decor.isInTouchMode() || decor.findFocus() == null)) {
                // Only to leave touch mode: nothing may take the cursor here, or a library card would select itself.
                shell.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                decor.requestFocusFromTouch();
                shell.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                if (dialogs.getChildCount() > 0) dialogs.getChildAt(dialogs.getChildCount() - 1).requestFocus();
                else home();
                // In the walkthrough the very first A already means Next; elsewhere the first press only finds the cursor.
                if (tour == null || dialogs.getChildCount() > 0 || code != KeyEvent.KEYCODE_DPAD_CENTER) return true;
            }
            if (super.dispatchKeyEvent(e)) return true;
            if (!arrow || !down) return false;
            int dir = code == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : code == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN
                    : code == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
            View from = decor.findFocus();
            View next = from == null ? null : from.focusSearch(dir);
            if (next != null && next != from) next.requestFocus(dir);   // the tick comes from the focus listener
            return true;
        }
        @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
            Ui.lastInput = android.os.SystemClock.uptimeMillis();
            if (breach != null) breach.invalidate();
            return super.dispatchTouchEvent(e);
        }
        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            Ui.lastInput = android.os.SystemClock.uptimeMillis();
            if (listen != null && listen.key(e)) return true;
            KeyEvent r = route(e);
            return r == null || super.dispatchKeyEvent(r);
        }
        @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) { return listening(e) || stick(e) || super.dispatchGenericMotionEvent(e); }
        @Override public void onWindowFocusChanged(boolean has) { super.onWindowFocusChanged(has); if (!has) stickStop(); }
        @Override public void onBackPressed() { if (!dimmed && !back()) MainActivity.this.finish(); }
    }
}
