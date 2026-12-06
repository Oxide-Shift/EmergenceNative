"""Emergence Native fixes to SDL's Android Java, applied to a copy at build time (the SDL submodule stays
as upstream has it). Each fix: a file under SDL's android-project/app/src/main/java, the exact text it
replaces (must occur once) and its replacement. tools/build_apks.py compiles the copy.

Game rumble on the AYN Thor (owner, 2026-12-05: "Rumble isn't working in gears 2 at least, still - maybe
pitch that to all engines"): SDL marks a pad rumble-capable only when the pad has motors of its own; the
Thor's built-in pad has none, so the native side refused every game rumble before the host's haptic
handler (EnHaptics, which sends it to the device vibrator) was reached. A built-in pad of a handheld that
can vibrate is now marked capable, and each pad's rumble route is logged once ("rumble: <pad>: pad
motor / device vibrator / none").
"""

FIXES = [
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
]


def apply(java_root):
    """Applies the fixes to the copy of SDL's Java under java_root (a pathlib.Path)."""
    for relative, old, new in FIXES:
        path = java_root / relative
        text = path.read_text(encoding="utf-8")
        if text.count(old) != 1:
            raise SystemExit(f"SDL fix no longer fits {relative}: expected text found {text.count(old)} times")
        path.write_text(text.replace(old, new), encoding="utf-8", newline="\n")
