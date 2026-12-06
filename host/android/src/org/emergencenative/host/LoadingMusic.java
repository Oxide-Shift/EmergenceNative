// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

/**
 * The launcher's menu music, carried on through "Preparing shaders" so the wait has its soundtrack: the launcher
 * hands over its playlist, the piece it was playing, where it was in it, and the player's music level
 * (en.splash_music*). It carries on from there and through the rest of the collection in order, as the launcher
 * does, telling the host each time a new piece starts so the Now Playing card can name it (not the carried-over
 * piece: the launcher named that one already). Something else that wants
 * to be heard (a call) wins, and the music comes back when it lets go. It fades out when preparing ends (or when
 * there turns out to be nothing to prepare). Plain media playback, like the launcher's own; it never touches the
 * game's audio.
 */
final class LoadingMusic {
    interface Listener { void playing(String title); }

    private final Handler main = new Handler(Looper.getMainLooper());
    private Context app;
    private Listener listener;
    private String[] files, titles;
    private int index;
    private MediaPlayer player;
    private AudioFocusRequest focus;
    private float gain, target;
    private boolean releasing, ducked;

    /**
     * Starts piece `index` of the playlist at posMs, fading in to level (0..1). Does nothing at level 0 (the player
     * turned the music down) or without the assets. files and titles may be null (an older launcher): then only
     * `asset` plays, looping, and no card is named.
     */
    void start(Context c, String asset, String[] files, String[] titles, int index, int posMs, long posAt, float level, Listener l) {
        if (player != null || level <= 0f) return;
        app = c.getApplicationContext();
        listener = l;
        target = level;
        if (files != null && titles != null && files.length == titles.length && index >= 0 && index < files.length) {
            this.files = files; this.titles = titles; this.index = index;
        } else if (asset != null) {
            this.files = new String[]{asset}; this.titles = null; this.index = 0;
        } else {
            return;
        }
        this.posAt = posAt;
        load(posMs, false);   // the piece the launcher already named: carried on without a card, as smoothly as possible
    }

    /** elapsedRealtime at which the launcher was at posMs, still playing (0: unknown, or a piece started here). */
    private long posAt;

    /** @param announce name it on the card: only a new piece starting here, never the one carried over */
    private void load(final int posMs, final boolean announce) {
        try {
            AssetFileDescriptor fd = app.getAssets().openFd(files[index]);
            final MediaPlayer p = new MediaPlayer();
            p.setAudioAttributes(attributes());
            p.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            fd.close();
            p.setLooping(titles == null);   // no playlist: the one piece, round again
            p.setVolume(0f, 0f);
            gain = 0f;
            p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    if (player != mp || releasing) return;
                    // The launcher is still playing this piece: join it where it is NOW (its place at the hand-over
                    // plus the time since, one clock for both processes, plus the seek's own time), then ask for the
                    // audio focus, which is the launcher's cue to fade out under this fade-in.
                    int to = posMs;
                    if (posAt > 0) {
                        to += (int) Math.max(0, Math.min(20000, android.os.SystemClock.elapsedRealtime() - posAt)) + 60;
                        posAt = 0;
                    }
                    try {
                        int length = mp.getDuration();
                        if (length > 0 && to >= length - 400) to = 0;
                        if (to > 0) { mp.seekTo(to, MediaPlayer.SEEK_CLOSEST); return; }   // onSeekComplete carries on
                    } catch (IllegalStateException e) {
                        stop();
                        return;
                    }
                    begin(mp, announce);
                }
            });
            p.setOnSeekCompleteListener(new MediaPlayer.OnSeekCompleteListener() {
                @Override
                public void onSeekComplete(MediaPlayer mp) {
                    if (player != mp || releasing || begun) return;
                    begin(mp, announce);
                }
            });
            begun = false;
            p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    if (player != mp || releasing || titles == null) return;
                    index = (index + 1) % files.length;   // the next piece, as the launcher does
                    drop();
                    load(0, true);
                }
            });
            p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    if (player == mp) stop();
                    return true;
                }
            });
            player = p;
            p.prepareAsync();
        } catch (java.io.IOException | RuntimeException e) {
            stop();
        }
    }

    private boolean begun;

    private void begin(MediaPlayer mp, boolean announce) {
        begun = true;
        if (!focus()) { stop(); return; }   // a call is on: stay quiet
        try {
            if (!ducked) mp.start();
        } catch (IllegalStateException e) {
            stop();
            return;
        }
        if (!ducked) fade(target, 400, false);   // over the launcher's fade-out
        if (announce && titles != null && listener != null) listener.playing(titles[index]);
    }

    /** 0..1 through the current piece, or -1 when nothing is playing (for the card's saw chain). */
    float progress() {
        try {
            MediaPlayer p = player;
            return p != null && p.getDuration() > 0 ? p.getCurrentPosition() / (float) p.getDuration() : -1f;
        } catch (IllegalStateException e) {
            return -1f;
        }
    }

    /**
     * Where the music got to, for the launcher to carry on from when the player comes back: "<asset> <ms>" in the
     * app's files folder (one app, so both processes see it). Written as preparing ends; the launcher reads it once.
     */
    void leaveNote(java.io.File filesDir) {
        MediaPlayer p = player;
        if (p == null || files == null) return;
        int pos;
        try { pos = p.getCurrentPosition(); } catch (IllegalStateException e) { return; }
        java.io.File note = new java.io.File(filesDir, "music_resume.txt"), tmp = new java.io.File(filesDir, "music_resume.tmp");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
            out.write((files[index] + " " + pos).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            return;
        }
        if (!tmp.renameTo(note)) tmp.delete();
    }

    /** The game is taking the screen: fade out, then let go. */
    void finish() {
        if (player == null || releasing) { if (player == null) unfocus(); return; }
        releasing = true;
        fade(0f, 1500, true);
    }

    private void fade(final float to, final long ms, final boolean thenStop) {
        final float from = gain;
        final long start = android.os.SystemClock.uptimeMillis();
        main.removeCallbacksAndMessages(null);
        main.post(new Runnable() {
            @Override
            public void run() {
                if (player == null) return;
                float k = Math.min(1f, (android.os.SystemClock.uptimeMillis() - start) / (float) ms);
                gain = from + (to - from) * k;
                try {
                    player.setVolume(gain, gain);
                } catch (IllegalStateException e) {
                    stop();
                    return;
                }
                if (k < 1f) main.postDelayed(this, 40);
                else if (thenStop) stop();
                else if (to <= 0f && ducked) {
                    try { if (player.isPlaying()) player.pause(); } catch (IllegalStateException ignored) {}
                }
            }
        });
    }

    // A call or another app wanting to be heard: fade out and pause; back where it was when it lets go.
    private final AudioManager.OnAudioFocusChangeListener focusChange = new AudioManager.OnAudioFocusChangeListener() {
        @Override
        public void onAudioFocusChange(int change) {
            if (player == null || releasing) return;
            if (change == AudioManager.AUDIOFOCUS_GAIN) {
                ducked = false;
                try { if (!player.isPlaying()) player.start(); } catch (IllegalStateException e) { stop(); return; }
                fade(target, 800, false);
            } else {
                ducked = true;
                fade(0f, 300, false);
            }
        }
    };

    private AudioAttributes attributes() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    }

    private boolean focus() {
        AudioManager am = app.getSystemService(AudioManager.class);
        if (am == null) return true;
        if (focus == null) focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes()).setOnAudioFocusChangeListener(focusChange, main).build();
        return am.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void unfocus() {
        if (app == null || focus == null) return;
        AudioManager am = app.getSystemService(AudioManager.class);
        if (am != null) am.abandonAudioFocusRequest(focus);
    }

    private void drop() {
        main.removeCallbacksAndMessages(null);
        MediaPlayer p = player;
        player = null;
        if (p != null) {
            try { p.release(); } catch (RuntimeException ignored) {}
        }
    }

    /** At once, no fade (the activity is going away). */
    void stop() {
        drop();
        unfocus();
    }
}
