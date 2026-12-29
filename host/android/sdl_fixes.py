"""Emergence Native fixes to SDL's Android Java, applied to a copy at build time (the SDL submodule stays
as upstream has it). Each fix: a file under SDL's android-project/app/src/main/java, the exact text it
replaces (must occur once) and its replacement. tools/build_apks.py compiles the copy.

Game rumble on the AYN Thor (owner, 2026-12-05: "Rumble isn't working in gears 2 at least, still - maybe
pitch that to all engines"): SDL marks a pad rumble-capable only when the pad has motors of its own; the
Thor's built-in pad has none, so the native side refused every game rumble before the host's haptic
handler (EnHaptics, which sends it to the device vibrator) was reached. A built-in pad of a handheld that
can vibrate is now marked capable, and each pad's rumble route is logged once ("rumble: <pad>: pad
motor / device vibrator / none").

The pad blinking out (player report on a Thor, 2026-12-21: "stuck for 4-5 seconds or keeps registered the last
control"; its log has the pad gone and back 3.01 s later): SDL looks for controllers only every three seconds, so a
pad Android lost for a moment kept its last input held for up to three seconds and was then dead for up to three
more. Android's own notice is used as well now: what was held is let go at once, a pad that comes back is taken in at
once, and one that is really gone is dropped after GONE_MS. Each blink is logged ("pad gone", "pad back after N ms").

Locks: SDL calls pollInputDevices with its joystick lock held, and the poll calls back into that lock. The notice
arrives on the main thread without it, so SDL's own call must never wait for a poll that is under way (tryLock);
the one under way does the same work.

Touch controls (2026-12-22): SDL's own poll also registers the touch controls' pad (org.libsdl.app.TouchPad), before
the physical pads, so it is there from the first poll and no notice can remove it.

Pads called "... Keyboard" (2026-12-27, GitHub issue 14): SDL refuses them by name; a real pad is handed over without
that word (org.libsdl.app.PadName).
"""

FIXES = [
    (
        "org/libsdl/app/SDLControllerManager.java",
        """                    SDLControllerManager.nativeAddJoystick(joystick.device_id, joystick.name, joystick.desc,
""",
        """                    String padName = PadName.of(joystick.name, joystickDevice.getSources(), joystick.axes.size(), getButtonMask(joystickDevice));   // Emergence Native
                    if (padName != null && !padName.equals(joystick.name)) Log.i("SDL", "pad name: " + joystick.name + " given as " + padName);
                    SDLControllerManager.nativeAddJoystick(joystick.device_id, padName, joystick.desc,
""",
    ),
    (
        "org/libsdl/app/SDLControllerManager.java",
        """                        if (vibrators.length > 0) {
                            can_rumble = true;
                        }
""",
        """                        if (vibrators.length > 0) {
                            can_rumble = true;
                        } else {
                            // Emergence Native: a pad with no motor of its own rumbles through the device
                            // vibrator, sent there by the host's haptic handler (EnHaptics). Not limited to
                            // built-in pads: the AYN Thor's built-in pad sits on USB and Android reports it as
                            // external (IsExternal: true in dumpsys input, 2026-12-05).
                            try {
                                Vibrator handheld = (Vibrator) SDL.getContext().getSystemService(Context.VIBRATOR_SERVICE);
                                can_rumble = handheld != null && handheld.hasVibrator();
                            } catch (RuntimeException ignored) {
                            }
                        }
                        Log.i("SDL", "rumble: " + joystickDevice.getName() + ": "
                                + (vibrators.length > 0 ? "pad motor" : can_rumble ? "device vibrator" : "none"));
""",
    ),
    (
        "org/libsdl/app/SDLControllerManager.java",
        """    static void pollInputDevices() {
        mJoystickHandler.pollInputDevices();
    }
""",
        """    static void pollInputDevices() {
        TouchPad.poll();   // Emergence Native: the touch controls' pad goes in first, under SDL's lock (TouchPad)
        mJoystickHandler.pollInputDevices();
    }

    /** Emergence Native: lets go of everything held on every pad (the game's window lost the controller). */
    public static void releaseAll() {
        if (mJoystickHandler != null) mJoystickHandler.release(-1);
    }
""",
    ),
    (
        "org/libsdl/app/SDLControllerManager.java",
        """    synchronized void pollInputDevices() {
        int[] deviceIds = InputDevice.getDeviceIds();
""",
        """    void pollInputDevices() {
        if (polling.isHeldByCurrentThread() || !polling.tryLock()) return;   // SDL's lock is held here: never wait
        try { pollNow(); } finally { polling.unlock(); }
        watch();
    }

    // ---- Emergence Native: Android's own notice of a pad coming or going (host/android/sdl_fixes.py) ----

    private static final long GONE_MS = 250;
    private final java.util.concurrent.locks.ReentrantLock polling = new java.util.concurrent.locks.ReentrantLock();
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean watching;
    private long goneAt;

    /** Main thread, without SDL's lock: may wait for a poll that is under way. */
    private final Runnable pollFromNotice = new Runnable() {
        @Override
        public void run() {
            polling.lock();
            try { pollNow(); } finally { polling.unlock(); }
        }
    };

    private synchronized void watch() {
        if (watching) return;
        watching = true;
        try {
            android.hardware.input.InputManager im = (android.hardware.input.InputManager)
                    SDL.getContext().getApplicationContext().getSystemService(Context.INPUT_SERVICE);
            im.registerInputDeviceListener(new android.hardware.input.InputManager.InputDeviceListener() {
                @Override
                public void onInputDeviceAdded(int id) {
                    if (!SDLControllerManager.isDeviceSDLJoystick(id)) return;
                    InputDevice d = InputDevice.getDevice(id);
                    Log.i("SDL", "pad " + (goneAt == 0 ? "added" : "back after " + (android.os.SystemClock.uptimeMillis() - goneAt) + " ms")
                            + ": " + (d == null ? "?" : d.getName()));
                    goneAt = 0;
                    main.removeCallbacks(pollFromNotice);
                    pollFromNotice.run();   // the new one goes in before the old one goes out: the player stays connected
                }

                @Override
                public void onInputDeviceRemoved(int id) {
                    SDLJoystick j = getJoystick(id);
                    if (j == null) return;
                    goneAt = android.os.SystemClock.uptimeMillis();
                    Log.i("SDL", "pad gone: " + j.name);
                    release(id);
                    main.removeCallbacks(pollFromNotice);
                    main.postDelayed(pollFromNotice, GONE_MS);
                }

                @Override
                public void onInputDeviceChanged(int id) {
                }
            }, main);
        } catch (RuntimeException e) {
            Log.w("SDL", "pads are looked for every three seconds only: " + e);
        }
    }

    private static final int[] BUTTONS = {
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
        KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
        KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR, KeyEvent.KEYCODE_BUTTON_START,
        KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
    };

    /** Every stick centred, trigger and button up, on one pad or on all (-1). */
    void release(int id) {
        ArrayList<SDLJoystick> pads;
        synchronized (this) { pads = new ArrayList<SDLJoystick>(mJoysticks); }
        for (SDLJoystick j : pads) {
            if (id != -1 && j.device_id != id) continue;
            for (int i = 0; i < j.axes.size(); i++) {
                // A stick rests in the middle of its range, a trigger (0 to 1) at the low end.
                SDLControllerManager.onNativeJoy(j.device_id, i, j.axes.get(i).getMin() < 0 ? 0f : -1f);
            }
            for (int i = 0; i < j.hats.size() / 2; i++) SDLControllerManager.onNativeHat(j.device_id, i, 0, 0);
            for (int code : BUTTONS) SDLControllerManager.onNativePadUp(j.device_id, code, 0);
        }
    }

    private void pollNow() {
        int[] deviceIds = InputDevice.getDeviceIds();
""",
    ),
    (
        "org/libsdl/app/SDLControllerManager.java",
        """                    mJoysticks.add(joystick);
""",
        """                    synchronized (this) { mJoysticks.add(joystick); }
""",
    ),
    (
        "org/libsdl/app/SDLControllerManager.java",
        """                        mJoysticks.remove(i);
""",
        """                        synchronized (this) { mJoysticks.remove(i); }
""",
    ),
]


def apply(java_root):
    """Applies the fixes to the copy of SDL's Java under java_root (a pathlib.Path)."""
    for relative, old, new in FIXES:
        path = java_root / relative
        text = path.read_text(encoding="utf-8")
        if text.count(old) != 1:
            raise SystemExit(f"SDL fix no longer fits {relative}: expected text found {text.count(old)} times")
        path.write_text(text.replace(old, new), encoding="utf-8", newline="\n")
