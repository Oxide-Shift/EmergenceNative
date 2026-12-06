// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

/**
 * Something about an install the player should read. getMessage() is the English sentence,
 * written for the player. code() names the kind of problem and values() are the changing parts
 * of the sentence in order, so the app can show the sentence in the player's language from a
 * template per code ("{0}", "{1}", ...); for a code it does not know it shows getMessage().
 */
public final class InstallProblem extends Exception {
    private final String code;
    private final String[] values;

    public InstallProblem(String message) {
        this("", message);
    }

    public InstallProblem(String code, String message, String... values) {
        super(message);
        this.code = code;
        this.values = values == null ? new String[0] : values;
    }

    public String code() {
        return code;
    }

    public String[] values() {
        return values.clone();
    }
}
