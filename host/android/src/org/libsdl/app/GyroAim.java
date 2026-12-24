// SPDX-License-Identifier: GPL-3.0-only
package org.libsdl.app;

import android.app.Activity;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.Surface;

/**
 * Gyro aim (owner, 2026-12-09: "detect if the device has a gyro and allow enable/disable but should be defaulted to
 * off"): turning the device moves the camera as the right stick would. The device's own gyroscope is read here and
 * added to the controller's right stick on its way into SDL, so the game sees one ordinary stick; nothing in the
 * runtime changes. In SDL's package because the stick goes in through SDLControllerManager.onNativeJoy, the same
 * door the controller's own movements use.
 *
 * Modes: "aim", only while the left trigger is held (aiming down sights, the usual way for a shooter), or "always".
 * Off when the launcher did not ask for it: then nothing is registered and nothing here runs.
 */
public final class GyroAim implements SensorEventListener {
    /** Whether the device has a gyroscope at all (the launcher shows the setting only then). */
    public static boolean available(android.content.Context c) {
        SensorManager sm = (SensorManager) c.getSystemService(android.content.Context.SENSOR_SERVICE);
        return sm != null && sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null;
    }

    private final Activity activity;
    private final boolean always;
    private final float gain;
    private SensorManager sm;
    private Sensor gyro;

    // The controller's own state, from its last movement: right stick and left trigger, and where they sit in SDL's axes.
    private int device = -1, axisX = -1, axisY = -1;
    private float stickX, stickY;
    private boolean aiming;
    private boolean pushed;   // the stick SDL has holds gyro: put it back to the real stick once gyro stops

    /** @param mode "aim" or "always"; @param gain stick per radian per second (about 0.4 low, 0.65 medium, 1.0 high). */
    public GyroAim(Activity a, String mode, float gain) {
        this.activity = a;
        this.always = "always".equals(mode);
        this.gain = gain;
    }

    public void start() {
        if (sm != null) return;
        sm = (SensorManager) activity.getSystemService(android.content.Context.SENSOR_SERVICE);
        gyro = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if (gyro == null) { sm = null; return; }
        sm.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME);
    }

    public void stop() {
        if (sm != null) sm.unregisterListener(this);
        sm = null;
        aiming = false;
        TouchPad.gyro(0, 0);
        restore();
    }

    /** After SDL has taken a controller movement: note the real stick and trigger, and lay gyro over it again. */
    public void afterMotion(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK || e.getAction() != MotionEvent.ACTION_MOVE) return;
        if (e.getDeviceId() != device) find(e.getDeviceId());
        if (axisX < 0) return;
        InputDevice d = e.getDevice();
        stickX = norm(d, e, rightX);
        stickY = norm(d, e, rightY);
        float lt = Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE));
        aiming = lt > 0.3f;
        if (pushed) send(lastGx, lastGy);
    }

    private int rightX = MotionEvent.AXIS_Z, rightY = MotionEvent.AXIS_RZ;

    /** Which of SDL's axes are the right stick: Z/RZ on pads with separate trigger axes (the Thor), else RX/RY. */
    private void find(int id) {
        device = id; axisX = axisY = -1;
        SDLJoystickHandler h = SDLControllerManager.mJoystickHandler;
        SDLJoystickHandler.SDLJoystick j = h == null ? null : h.getJoystick(id);
        if (j == null) return;
        boolean z = false, rz = false, triggers = false;
        for (InputDevice.MotionRange r : j.axes) {
            int a = r.getAxis();
            if (a == MotionEvent.AXIS_Z) z = true;
            if (a == MotionEvent.AXIS_RZ) rz = true;
            if (a == MotionEvent.AXIS_LTRIGGER || a == MotionEvent.AXIS_BRAKE) triggers = true;
        }
        if (z && rz && triggers) { rightX = MotionEvent.AXIS_Z; rightY = MotionEvent.AXIS_RZ; }
        else { rightX = MotionEvent.AXIS_RX; rightY = MotionEvent.AXIS_RY; }
        for (int i = 0; i < j.axes.size(); i++) {
            int a = j.axes.get(i).getAxis();
            if (a == rightX) axisX = i;
            if (a == rightY) axisY = i;
        }
        if (axisX < 0 || axisY < 0) axisX = axisY = -1;
    }

    private static float norm(InputDevice d, MotionEvent e, int axis) {
        InputDevice.MotionRange r = d == null ? null : d.getMotionRange(axis, e.getSource());
        float v = e.getAxisValue(axis);
        return r == null || r.getRange() <= 0 ? v : (v - r.getMin()) / r.getRange() * 2f - 1f;
    }

    private float lastGx, lastGy;
    /** Stick travel the games ignore, plus a little; extra for up and down; rest band in radians per second. */
    private static final float FLOOR = 0.29f, PITCH = 1.6f, REST_LO = 0.015f, REST_HI = 0.05f;

    @Override public void onSensorChanged(SensorEvent ev) {
        boolean touch = TouchPad.active();
        if (touch) restore();   // a previous physical pad must not retain its last gyro offset
        if (!touch && axisX < 0) {   // no movement seen yet: take the first controller there is
            for (int id : InputDevice.getDeviceIds()) { find(id); if (axisX >= 0) break; }
            if (axisX < 0) return;
        }
        if (!always && !(touch ? TouchPad.aiming() : aiming)) {
            if (touch) TouchPad.gyro(0, 0); else restore();
            return;
        }
        // Into the screen's frame (the game's display may be turned from the device's natural way up).
        float vx = ev.values[0], vy = ev.values[1], sx, sy;
        switch (activity.getWindowManager().getDefaultDisplay().getRotation()) {
            case Surface.ROTATION_90:  sx = -vy; sy = vx;  break;
            case Surface.ROTATION_180: sx = -vx; sy = -vy; break;
            case Surface.ROTATION_270: sx = vy;  sy = -vx; break;
            default:                   sx = vx;  sy = vy;
        }
        // Turning about the screen's upright axis looks left and right; tipping about its across axis looks up and
        // down (stick down is positive here, as Android gives it). A little rest band keeps a still hand still.
        // Up and down get more: the games turn slower that way than sideways (owner, 2026-12-09: "up seems to barely
        // work"), and wrists tip less than they turn.
        float gx = -sy * gain, gy = -sx * gain * PITCH;
        float rate = (float) Math.hypot(sx, sy), mag = (float) Math.hypot(gx, gy);
        if (rate < REST_LO || mag <= 0f) { gx = 0; gy = 0; }
        else {
            // The 360 games ignore about 27% of the right stick's travel near the centre, then ramp up gently: start
            // just past that dead zone and take the square root, so small turns move the camera at once and the
            // speed follows the hand ("feels a little dull"). Between the two rest rates gyro fades in, so a hand
            // holding still doesn't creep the camera and a slow turn doesn't jump.
            float out = Math.min(1f, FLOOR + (1f - FLOOR) * (float) Math.sqrt(Math.min(1f, mag)));
            float t = Math.min(1f, (rate - REST_LO) / (REST_HI - REST_LO));
            out *= t * t * (3f - 2f * t);
            gx = gx / mag * out; gy = gy / mag * out;
        }
        lastGx = gx; lastGy = gy;
        if (touch) TouchPad.gyro(gx, gy); else send(gx, gy);
    }

    private void send(float gx, float gy) {
        if (axisX < 0) return;
        float x = clamp(stickX + gx), y = clamp(stickY + gy);
        SDLControllerManager.onNativeJoy(device, axisX, x);
        SDLControllerManager.onNativeJoy(device, axisY, y);
        pushed = gx != 0 || gy != 0;
    }

    /** Gyro stops (trigger let go, paused): the stick goes back to where the thumb has it. */
    private void restore() {
        if (!pushed || axisX < 0) return;
        lastGx = lastGy = 0;
        SDLControllerManager.onNativeJoy(device, axisX, stickX);
        SDLControllerManager.onNativeJoy(device, axisY, stickY);
        pushed = false;
    }

    private static float clamp(float v) { return Math.max(-1f, Math.min(1f, v)); }

    @Override public void onAccuracyChanged(Sensor s, int accuracy) {}
}
