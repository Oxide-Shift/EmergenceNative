// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

/** Android's key and motion events as QuickBinds inputs, for the launcher and the game alike. */
public final class QuickPad {
    private QuickPad() {}

    public static int id(KeyEvent e) { return QuickBinds.fromKey(e.getKeyCode(), e.getScanCode()); }

    public static boolean isStick(MotionEvent e) {
        return (e.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK && e.getActionMasked() == MotionEvent.ACTION_MOVE;
    }

    /** What is pushed on this pad now, given what was (QuickBinds.pushed). */
    public static int pushed(MotionEvent e, int was) {
        boolean r = onR(e.getDevice());
        return QuickBinds.pushed(was, e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y),
                e.getAxisValue(r ? MotionEvent.AXIS_RX : MotionEvent.AXIS_Z), e.getAxisValue(r ? MotionEvent.AXIS_RY : MotionEvent.AXIS_RZ),
                e.getAxisValue(MotionEvent.AXIS_HAT_X), e.getAxisValue(MotionEvent.AXIS_HAT_Y),
                Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)),
                Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)));
    }

    /** The right stick is on Z and RZ on most pads; on RX and RY only where the pad has no RZ (there RX and RY are free). */
    private static boolean onR(InputDevice d) {
        return d != null && d.getMotionRange(MotionEvent.AXIS_RZ) == null && d.getMotionRange(MotionEvent.AXIS_RY) != null;
    }

    /** A copy of the event with these pushes (QuickBinds bits) at rest. The caller recycles it. */
    static MotionEvent without(MotionEvent e, int bits) {
        int n = e.getPointerCount();
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[n];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[n];
        boolean r = onR(e.getDevice());
        for (int i = 0; i < n; i++) {
            e.getPointerProperties(i, props[i] = new MotionEvent.PointerProperties());
            e.getPointerCoords(i, coords[i] = new MotionEvent.PointerCoords());
            for (int b = 0; b < QuickBinds.BITS; b++) if ((bits & 1 << b) != 0) for (int axis : axes(b, r)) coords[i].setAxisValue(axis, 0f);
        }
        return MotionEvent.obtain(e.getDownTime(), e.getEventTime(), e.getAction(), n, props, coords, e.getMetaState(), e.getButtonState(),
                e.getXPrecision(), e.getYPrecision(), e.getDeviceId(), e.getEdgeFlags(), e.getSource(), e.getFlags());
    }

    // ---- the triggers, for the player's own buttons (PadMap) ----

    /** The left and the right trigger as this pad sends them, 0 to 1. */
    static float lt(MotionEvent e) { return Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)); }
    static float rt(MotionEvent e) { return Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)); }

    /** Whether this pad's triggers are axes. Then a trigger's key, where the pad sends one as well, says nothing new. */
    static boolean axisTriggers(InputDevice d) {
        return d != null && (d.getMotionRange(MotionEvent.AXIS_LTRIGGER) != null || d.getMotionRange(MotionEvent.AXIS_BRAKE) != null)
                && (d.getMotionRange(MotionEvent.AXIS_RTRIGGER) != null || d.getMotionRange(MotionEvent.AXIS_GAS) != null);
    }

    /** A copy of the event with the triggers at these values. The caller recycles it. */
    static MotionEvent withTriggers(MotionEvent e, float lt, float rt) {
        int n = e.getPointerCount();
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[n];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[n];
        for (int i = 0; i < n; i++) {
            e.getPointerProperties(i, props[i] = new MotionEvent.PointerProperties());
            e.getPointerCoords(i, coords[i] = new MotionEvent.PointerCoords());
            coords[i].setAxisValue(MotionEvent.AXIS_LTRIGGER, lt); coords[i].setAxisValue(MotionEvent.AXIS_BRAKE, lt);
            coords[i].setAxisValue(MotionEvent.AXIS_RTRIGGER, rt); coords[i].setAxisValue(MotionEvent.AXIS_GAS, rt);
        }
        return MotionEvent.obtain(e.getDownTime(), e.getEventTime(), e.getAction(), n, props, coords, e.getMetaState(), e.getButtonState(),
                e.getXPrecision(), e.getYPrecision(), e.getDeviceId(), e.getEdgeFlags(), e.getSource(), e.getFlags());
    }

    /** A pad with everything at rest, for one that has sent no stick or trigger yet. The caller recycles it. */
    static MotionEvent rest(int device, long time) {
        MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties()};
        MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
        return MotionEvent.obtain(time, time, MotionEvent.ACTION_MOVE, 1, props, coords, 0, 0, 1f, 1f, device, 0, InputDevice.SOURCE_JOYSTICK, 0);
    }

    private static int[] axes(int bit, boolean r) {
        switch (bit) {
            case 0: case 1: return new int[]{MotionEvent.AXIS_Y};
            case 2: case 3: return new int[]{MotionEvent.AXIS_X};
            case 4: case 5: return new int[]{r ? MotionEvent.AXIS_RY : MotionEvent.AXIS_RZ};
            case 6: case 7: return new int[]{r ? MotionEvent.AXIS_RX : MotionEvent.AXIS_Z};
            case 8: case 9: return new int[]{MotionEvent.AXIS_HAT_Y};
            case 10: case 11: return new int[]{MotionEvent.AXIS_HAT_X};
            case 12: return new int[]{MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE};
            default: return new int[]{MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS};
        }
    }
}