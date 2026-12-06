// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;

import java.io.IOException;

/**
 * Menu music: the project's own soundtrack collection, played quietly while the launcher is in front.
 * It fades out when a game starts or the launcher leaves the screen and comes back where it stopped.
 *
 * The three pieces are the owner's (made with Suno, 2026); they ship in assets/music. It plays as ordinary media, so the
 * device's game-audio processing leaves it alone.
 */
final class Music implements NowPlaying.Source {
    static final String COLLECTION = "Year Zero";
    private static final String[] ALL_TITLES = {"...And Then The Ground Broke", "Monuments of the Fallen", "The Last Light of Jacinto",
            "Keep the Light on Him", "Leave My Tags in Mercy", "Bring the Dawn"};
    private static final String[] ALL_FILES = {"music/01-and-then-the-ground-broke.m4a", "music/02-monuments-of-the-fallen.m4a",
            "music/03-the-last-light-of-jacinto.m4a", "music/04-keep-the-light-on-him.m4a", "music/05-leave-my-tags-in-mercy.m4a",
            "music/06-bring-the-dawn.m4a"};
    // The play order: shuffled afresh at every start of the launcher and again each time the list has been played
    // through (owner, 2026-12-03: "randomize the playlist on startup and everything else"). The game's "Preparing
    // shaders" screen is handed this order, so it carries on with the same next piece.
    private final String[] FILES = new String[ALL_FILES.length], TITLES = new String[ALL_FILES.length];

    private void shuffle(String notFirst) {
        java.util.ArrayList<Integer> order = new java.util.ArrayList<>();
        for (int i = 0; i < ALL_FILES.length; i++) order.add(i);
        java.util.Collections.shuffle(order);
        // Never the piece that has just played straight again.
        if (notFirst != null && ALL_FILES.length > 1 && ALL_FILES[order.get(0)].equals(notFirst)) java.util.Collections.swap(order, 0, order.size() - 1);
        for (int i = 0; i < order.size(); i++) { FILES[i] = ALL_FILES[order.get(i)]; TITLES[i] = ALL_TITLES[order.get(i)]; }
    }
    /** The player's own level, 0 to 100 (Settings has the dial); 75 unless they change it (Prefs.MUSIC_DEFAULT). */
    private float level() { return Prefs.musicVolume(app) / 100f; }

    /** The dial moved: follow it at once, without the long fade. */
    void volumeChanged() {
        if (player != null && ready && wanted && enabled()) fadeTo(level(), 120, null);
    }

    interface Listener { void playing(String title); }

    private final Context app;
    private final Listener listener;
    private MediaPlayer player;
    private ValueAnimator fade;
    private AudioFocusRequest focus;
    private int index, resumeAt;
    private float gain;
    private boolean wanted, ready, announced;
    /** The very first piece of a launcher start comes in slowly after the opening (owner, 2026-12-03: "a slow fade in but not terribly slow. Maybe like 4-5 seconds"); later starts use the usual short fade. */
    private long firstFade = 4500;

    Music(Context c, Listener l) { app = c.getApplicationContext(); listener = l; shuffle(null); }

    boolean enabled() { return Prefs.get(app).getBoolean(Prefs.MENU_MUSIC, true); }
    String title() { return TITLES[index]; }
    boolean audible() { return player != null && ready && wanted && enabled(); }

    /** 0..1 through the current piece, or -1 when nothing is loaded. */
    @Override public float progress() {
        try { return player != null && ready && player.getDuration() > 0 ? player.getCurrentPosition() / (float) player.getDuration() : -1f; }
        catch (IllegalStateException e) { return -1f; }
    }

    /**
     * A game is starting: the game's "Preparing shaders" screen carries the music on (host LoadingMusic) from where it
     * is now, at the player's level. Nothing is handed over when menu music is off.
     */
    void handOff(android.content.Intent start) {
        note().delete();   // a note from an earlier start that never came back is stale now
        if (!enabled()) return;
        int pos = 0;
        try { if (player != null && ready) pos = player.getCurrentPosition(); } catch (IllegalStateException ignored) {}
        start.putExtra("en.splash_music", FILES[index]).putExtra("en.splash_music_pos", pos)
                .putExtra("en.splash_music_files", FILES).putExtra("en.splash_music_titles", TITLES)   // the playlist, to carry on through it
                .putExtra("en.splash_music_index", index)
                .putExtra("en.splash_music_level", level())
                .putExtra("en.splash_music_at", android.os.SystemClock.elapsedRealtime());   // so the game can pick up exactly here
        // Keep playing until the game's screen has the same piece running at the same place: it asks for the audio
        // focus the moment its player starts, and that is the cue to fade out here. Before, this side faded out
        // at once and the game's side came in a second or two later, further on: silence, then a jump.
        if (audible()) {
            handing = true;
            releaseLater = false;
            main.removeCallbacks(handOver);
            main.postDelayed(handOver, 6000);   // the game never took it (no audio there): fade out as before
        }
    }

    private boolean handing, releaseLater;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable handOver = this::handed;

    /** The hand-over is finished, one way or the other: what was held back for it happens now. */
    private void handed() {
        if (!handing) return;
        handing = false;
        main.removeCallbacks(handOver);
        if (wanted) return;
        if (player != null && ready) fadeTo(0f, 320, () -> {
            try { if (player != null && player.isPlaying()) player.pause(); } catch (IllegalStateException ignored) {}
            if (releaseLater) { releaseLater = false; release(); }
        });
        else if (releaseLater) { releaseLater = false; release(); }
        announced = false;
    }

    /** The launcher is in front (true) or a game is starting / the launcher left the screen (false). */
    void want(boolean on) {
        if (wanted == on) return;
        wanted = on;
        if (on && handing) { handing = false; releaseLater = false; main.removeCallbacks(handOver); }   // the start fell through
        sync();
    }

    void setEnabled(boolean on) {
        Prefs.get(app).edit().putBoolean(Prefs.MENU_MUSIC, on).apply();
        announced = !on;   // switching it on is announced by the caller, not a second time here
        sync();
    }

    private java.io.File note() { return new java.io.File(app.getFilesDir(), "music_resume.txt"); }

    /**
     * Back from a game: the "Preparing shaders" screen carried the music on (and maybe into the next piece) and left a
     * note of where it got to (host LoadingMusic.leaveNote). Carry on from there instead of replaying from where the
     * launcher paused, so the soundtrack is one unbroken run. Read once, then gone.
     */
    private void adoptNote() {
        java.io.File f = note();
        if (!f.isFile()) return;
        String s = "";
        try { s = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).trim(); }
        catch (IOException | RuntimeException ignored) {}
        f.delete();
        String[] parts = s.split(" ");
        if (parts.length != 2) return;
        int at = java.util.Arrays.asList(FILES).indexOf(parts[0]);
        int pos;
        try { pos = Integer.parseInt(parts[1]); } catch (NumberFormatException e) { return; }
        if (at < 0 || pos < 0) return;
        if (at != index) announced = false;   // a different piece from the one the launcher last named: name it
        drop();
        index = at;
        resumeAt = pos;
    }

    private void sync() {
        boolean play = wanted && enabled();
        if (play) {
            adoptNote();
            if (player == null) { load(); return; }
            if (!ready) return;
            if (!focus()) return;
            try { if (!player.isPlaying()) player.start(); } catch (IllegalStateException e) { release(); return; }
            fadeTo(level(), firstFade > 0 ? firstFade : 1400, null);
            firstFade = 0;
            if (!announced) { announced = true; listener.playing(title()); }
        } else if (handing) {
            // playing on until the game's screen has taken the piece over (handOff)
        } else if (player != null && ready) {
            fadeTo(0f, 520, () -> {
                try { if (player != null && player.isPlaying()) player.pause(); } catch (IllegalStateException ignored) {}
                unfocus();
            });
            announced = false;
        }
    }

    private void load() {
        ready = false;
        final MediaPlayer p = new MediaPlayer();
        player = p;
        try (AssetFileDescriptor fd = app.getAssets().openFd(FILES[index])) {
            p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            p.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            p.setVolume(0f, 0f);
            gain = 0f;
            p.setOnPreparedListener(mp -> {
                if (player != mp) return;
                ready = true;
                if (resumeAt > 0) { try { mp.seekTo(resumeAt); } catch (IllegalStateException ignored) {} resumeAt = 0; }
                sync();
            });
            p.setOnCompletionListener(mp -> { if (player == mp) next(); });
            p.setOnErrorListener((mp, what, extra) -> { if (player == mp) release(); return true; });
            p.prepareAsync();
        } catch (IOException | RuntimeException e) {
            release();   // no music in this build, or no audio right now: the launcher is simply silent
        }
    }

    private void next() {
        if (index + 1 >= FILES.length) { shuffle(FILES[index]); index = 0; } else index++;
        announced = false;
        drop();
        if (wanted && enabled()) load();
    }

    /** Frees the decoder while a game runs; the place in the piece is kept. */
    void release() {
        if (handing) { releaseLater = true; return; }   // not in the middle of the hand-over: right after it
        try { if (player != null && ready) resumeAt = player.getCurrentPosition(); } catch (IllegalStateException ignored) {}
        drop();
        unfocus();
    }

    private void drop() {
        if (fade != null) { fade.cancel(); fade = null; }
        if (player != null) { try { player.release(); } catch (RuntimeException ignored) {} }
        player = null; ready = false; gain = 0f;
    }

    private void fadeTo(float to, long ms, Runnable then) {
        if (fade != null) fade.cancel();
        final MediaPlayer p = player;
        fade = ValueAnimator.ofFloat(gain, to);
        fade.setDuration(ms);
        fade.addUpdateListener(a -> {
            gain = (float) a.getAnimatedValue();
            try { if (player == p && p != null) p.setVolume(gain, gain); } catch (IllegalStateException ignored) {}
        });
        if (then != null) fade.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator a) { if (!cancelled) then.run(); }
        });
        fade.start();
    }

    // Something else that wants to be heard (a call, a video) wins; the music comes back when it lets go.
    private final AudioManager.OnAudioFocusChangeListener focusChange = change -> {
        if (change == AudioManager.AUDIOFOCUS_GAIN) sync();
        else if (handing) handed();   // the game's screen has the piece now
        else if (player != null && ready) {
            fadeTo(0f, 300, () -> { try { if (player != null && player.isPlaying()) player.pause(); } catch (IllegalStateException ignored) {} });
        }
    };

    private boolean focus() {
        AudioManager am = app.getSystemService(AudioManager.class);
        if (am == null) return true;
        if (focus == null) focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setOnAudioFocusChangeListener(focusChange).build();
        return am.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void unfocus() {
        AudioManager am = app.getSystemService(AudioManager.class);
        if (am != null && focus != null) am.abandonAudioFocusRequest(focus);
    }
}
