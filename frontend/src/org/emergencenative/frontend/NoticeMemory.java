package org.emergencenative.frontend;

/**
 * Which notices this device has shown, as one line of ids with a space between them (an id has none).
 * Up to 0.7.5 only the last id was kept, so a notice that came back after another one was shown a second time
 * (the trailer, after the 0.7.4 hotfix notice). A value from those versions is one id and reads the same here.
 */
final class NoticeMemory {
    private static final int KEPT = 60;

    private NoticeMemory() {}

    static boolean seen(String shown, String id) {
        return (" " + shown + " ").contains(" " + id + " ");
    }

    static String with(String shown, String id) {
        if (seen(shown, id)) return shown;
        String all = (shown.trim() + " " + id).trim();
        String[] ids = all.split(" +");
        if (ids.length <= KEPT) return all;
        StringBuilder b = new StringBuilder();
        for (int i = ids.length - KEPT; i < ids.length; i++) b.append(b.length() == 0 ? "" : " ").append(ids[i]);
        return b.toString();
    }
}