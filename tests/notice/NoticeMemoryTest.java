package org.emergencenative.frontend;

/** Plain Java: a notice shows once, whatever came in between. Compile with NoticeMemory.java and run. */
public final class NoticeMemoryTest {
    private static int n;
    private static void ok(boolean b, String what) { if (!b) throw new AssertionError(what); n++; }

    public static void main(String[] a) {
        String s = "";
        ok(!NoticeMemory.seen(s, "trailer"), "nothing seen at first");
        s = NoticeMemory.with(s, "trailer");
        ok(s.equals("trailer") && NoticeMemory.seen(s, "trailer"), "remembered");
        s = NoticeMemory.with(s, "hotfix-0.7.4-touch");
        ok(NoticeMemory.seen(s, "trailer") && NoticeMemory.seen(s, "hotfix-0.7.4-touch"), "both, the case of 0.7.5");
        ok(NoticeMemory.with(s, "trailer").equals(s), "no double");
        ok(!NoticeMemory.seen("trailer-2", "trailer") && !NoticeMemory.seen("my-trailer", "trailer"), "whole ids only");
        ok(NoticeMemory.with("hotfix-0.7.4-touch", "x").equals("hotfix-0.7.4-touch x"), "a value from 0.7.5 is kept");
        for (int i = 0; i < 100; i++) s = NoticeMemory.with(s, "n" + i);
        ok(s.split(" ").length == 60 && NoticeMemory.seen(s, "n99") && !NoticeMemory.seen(s, "trailer"), "the newest 60 stay");
        System.out.println(n + " checks passed");
    }
}