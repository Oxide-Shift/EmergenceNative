// Emergence Native - the game host. GPL-3.0-only.

package org.libsdl.app;

import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.InputDevice;

/**
 * Game rumble on handhelds whose built-in controller has no motor of its own (owner, 2026-12-04: "I don't think
 * rumble is working at all in any game"). SDL rumbles a pad only through that pad's own vibrators; the AYN Thor's
 * built-in controller reports none, so every XInputSetState from the games went nowhere. The handheld itself does
 * vibrate (the launcher's menu rumble uses it), so when the pad has no motor this sends the game's rumble to the
 * device's vibrator instead. External controllers with motors keep SDL's own path.
 *
 * Lives in SDL's package because its haptic classes are package-private; it is ours, not part of SDL.
 */
public final class EnHaptics extends SDLHapticHandler_API31 {
    private final Vibrator device;
    private int last = -1;

    /** Every game's rumble at 80% of what it asks for (owner, 2026-12-06: "reduce all in-game rumble by 20%"). */
    static final float STRENGTH = 0.8f;

    private EnHaptics(Context c) { device = c.getSystemService(Vibrator.class); }

    /** Puts this handler in place of SDL's. Called once the activity has set up SDL's controller manager. */
    public static void install(Context c) {
        if (Build.VERSION.SDK_INT < 31) return;
        SDLControllerManager.mHapticHandler = new EnHaptics(c.getApplicationContext());
    }

    @Override
    void rumble(int device_id, float low, float high, int length) {
        InputDevice d = InputDevice.getDevice(device_id);
        boolean ownMotor = d != null && Build.VERSION.SDK_INT >= 31 && d.getVibratorManager().getVibratorIds().length > 0;
        if (ownMotor) { super.rumble(device_id, low * STRENGTH, high * STRENGTH, length); return; }
        if (device == null || !device.hasVibrator()) return;
        // One motor: the heavy left motor counts more, as SDL does for a single-motor pad.
        float intensity = Math.max(0f, Math.min(1f, (low * 0.6f + high * 0.4f) * STRENGTH));
        int value = Math.round(intensity * 255);
        if (value < 8) {   // a game "stop" (or a whisper the motor can't make): silence
            if (last != 0) device.cancel();
            last = 0;
            return;
        }
        // Games set the motors every frame; restarting the vibration at the same strength would stutter.
        if (Math.abs(value - last) < 12 && last > 0) return;
        last = value;
        try {
            device.vibrate(VibrationEffect.createOneShot(Math.max(1, length),
                    device.hasAmplitudeControl() ? value : VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (RuntimeException ignored) {}
    }

    @Override
    void stop(int device_id) {
        super.stop(device_id);
        if (device != null && last != 0) { device.cancel(); last = 0; }
    }
}
