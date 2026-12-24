// Test stand-in for the one Android class ShaderSeed calls: the lines are kept so a test can read them.
package android.util;

import java.util.ArrayList;

public final class Log {
    public static final ArrayList<String> LINES = new ArrayList<String>();

    private Log() {}

    public static int i(String tag, String msg) { LINES.add("I " + msg); return 0; }
    public static int w(String tag, String msg) { LINES.add("W " + msg); return 0; }
}
