// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/**
 * Where the touch controls sit (docs/design/2026-12-22-touch, sheet v5): laid out for two thumbs, around what the
 * games draw themselves. Positions are fractions of the safe rectangle; a radius is a fraction of its height,
 * held to a thumb's size on small and large screens. Only the controls keep to the safe rectangle: the stick's
 * side and the look side run out to the edges of the glass.
 * No Android types.
 */
public final class TouchLayout {
    // The controls, in drawing order. These numbers are also each control's TouchArt id.
    public static final int FIRE = 0, COVER = 1, AIM = 2, USE = 3, MELEE = 4, RELOAD = 5, EYE = 6, WEAPONS = 7,
            TACCOM = 8, ZOOM = 9, STICK = 10, PANEL = 11, PAUSE = 12, SCORES = 13,
            // a menu's own four tags, at the side edges: the pad's triggers and bumpers, for the lobbies' tabs and lists
            LT = 14, LB = 15, RB = 16, RT = 17, COUNT = 18;
    // What hit() answers for a touch on no control: the stick's side, or the look side; in a menu, the whole
    // glass, which is swiped to move and tapped to choose (TouchInput).
    public static final int MOVE = 18, LOOK = 19, SURFACE = 20;
    /** The stick's side is this much of the width, below this much of the height. */
    public static final float STICK_SIDE = .42f, STICK_TOP = .18f;
    /** The stick's knob, as a part of its ring. */
    public static final float KNOB = .089f / .194f;
    /** A corner tag is this many times wider than it is high. */
    public static final float TAG_WIDE = 1.65f;
    /**
     * At 100% size no button is drawn with a radius under MIN_DP or over MAX_DP (dp). On a large screen
     * everything shrinks together, Fire and the stick too, so the largest button is MAX_DP; on a small one
     * only the buttons that would be under MIN_DP are raised to it (raising all of them together would lay the
     * cogs over each other on a phone).
     */
    public static final float MIN_DP = 20, MAX_DP = 46;
    /** A thumb gets a little more than what is drawn: this much of the radius, or this many dp, whichever is more. */
    public static final float REACH = 1.06f, REACH_DP = 6;
    /** The tags' top edge is this far (dp) under the top of the glass that can be used. */
    public static final float TAG_GAP_DP = 8;
    /** The editor's bar: smaller, larger, Reset, Done. */
    public static final int BAR_ITEMS = 4;
    // Zoom is a little left of the sheet's place: at 20 dp it would lie over Melee on a 16:9 phone.
    // The three tags' centres across, from the sheet (their left edges there are .3125, .65 and .6975 of the
    // width). Their y is 0: they hug the top (see origin).
    private static final float[] DEFAULT_X = {.8775f, .836f, .765f, .735f, .8075f, .9425f, .8775f, .30f,
            .054f, .735f, .158f, .334f, .67f, .719f, 0, 0, 0, 0};
    private static final float[] DEFAULT_Y = {.642f, .878f, .711f, .903f, .503f, .422f, .344f, .88f,
            .417f, .56f, .675f, 0, 0, 0, 0, 0, 0, 0};
    // For a tag: half its height.
    private static final float[] RADIUS = {.111f, .086f, .075f, .064f, .064f, .064f, .050f, .064f,
            .056f, .042f, .194f, .0275f, .0275f, .0275f, .034f, .034f, .034f, .034f};
    private static final float LARGEST = .086f;   // the largest button that is not Fire or the stick
    // A menu keeps its middle, its top and its bottom clear: the games' menus have their text there (owner,
    // 2026-12-24: "those arrows are over the menu", and never a touch button over a menu's own text). The whole
    // glass is swiped to move and tapped to choose, and what buttons there are live in the two strips at the side
    // edges, about the middle of the height, as two columns of five rows: on the left LB, LT and the three tags
    // the game's set has along the top; on the right RB, RT and B, X and Y as three small cogs (Y on top, X,
    // then B). There is no A: a tap anywhere is A. A menu is laid out the same for either hand.
    // Where the four games write in their menus, measured on Thor screenshots (2026-12-23/24) as parts of the
    // 16:9 picture: nothing left of .069 (Gears 2's lobby; its menu .075, Gears 1, 3 and Judgment .10), nothing
    // right of .925 (Gears 2's gamertag; Gears 3's lobby .90), nothing above .096 (Gears 3's lobby header), and
    // nothing under .921 (Gears 2's copyright line; the hint lines end at .875 to .91).
    // In a cutscene only A is there, in the lower corner under the look thumb, placed from the corner in radii
    // so it sits the same on every shape and at every size setting; its tags stay along the top (a cutscene has
    // its words at the bottom).
    /** A face button's radius in a menu's column and in a cutscene, as RADIUS has them. */
    public static final float MENU_RADIUS = .049f, CUTSCENE_RADIUS = .075f;
    /** In radii: the room a cutscene's A keeps at the side and under it (the run of blood). */
    public static final float FACE_SIDE = .2f, FACE_LOW = .4f;
    /** A menu's column of cogs is this far (dp) inside the safe rectangle. */
    public static final float COLUMN_IN_DP = 4;
    /** A tag in a menu's columns is this many times wider than it is high: narrower than along the top, to keep to the strip. */
    public static final float EDGE_WIDE = 1.25f;
    /** The strip at each side of the 16:9 picture that every menu leaves empty, as a part of the picture's width. */
    public static final float EDGE_STRIP = .06f;
    /** A column's tag is never drawn narrower than this (dp), however little of the strip is inside the safe rectangle. */
    public static final float EDGE_MIN_DP = 28;
    /** Every row of a menu's columns gives a thumb at least this much height (dp). */
    public static final float TARGET_DP = 44;
    /** The columns keep to this much of the safe height, about its middle. */
    public static final float COLUMN_HIGH = .8f;
    /** Under this part of the picture's height, from its bottom, no menu has text: the caption's band. */
    public static final float CAPTION_BAND = .074f;
    /** The caption keeps this far (dp) from the bottom of the glass that can be used. */
    public static final float CAPTION_GAP_DP = 3;
    /** The picture the games draw: this wide for its height, in the middle of the glass. */
    public static final float PICTURE = 16f / 9;
    /** A menu's rows from the top: for a tag or a face button its row, else -1. LB over LT and RB over RT, as on a pad. */
    public static int row(int i) {
        return i == LB || i == RB ? 0 : i == LT || i == RT ? 1 : i == PANEL || i == EYE ? 2 : i == PAUSE || i == USE ? 3 : i == SCORES || i == MELEE ? 4 : -1;
    }
    /** Which face button a control is (0 A, 1 B, 2 X, 3 Y), or -1. */
    public static int face(int i) { return i == COVER ? 0 : i == MELEE ? 1 : i == USE ? 2 : i == EYE ? 3 : -1; }    /**
     * Which set is laid out: TouchPolicy.FULL, MENU or CUTSCENE. Set it, then fit. Only FULL uses the places and
     * sizes the player gave things in the editor; the editor itself always works on FULL.
     */
    public int state = TouchPolicy.FULL;
    private int fitted = -1;
    /** Whether a control is there at all in this state: drawn, and able to take a touch. */
    public boolean shown(int i) {
        if (i >= LT) return state == TouchPolicy.MENU;
        if (state == TouchPolicy.MENU) return tag(i) || i == MELEE || i == USE || i == EYE;   // no stick, no A
        return state == TouchPolicy.FULL || tag(i) || i == STICK || i == COVER;
    }
    // A menu's tags: the bumpers and triggers on their own sides as on a pad (LB, LT on the left and RB, RT on
    // the right, for either hand), and the three top tags under LT. All of them one size, inside the safe
    // rectangle and inside the strip no menu writes in. A row is as high as its cog or tag and TAG_GAP_DP (at
    // 100% size), and never under TARGET_DP.
    public final float[] x = new float[COUNT], y = new float[COUNT], scale = new float[COUNT];
    public final float[] cx = new float[COUNT], cy = new float[COUNT], radius = new float[COUNT];
    public float left, top, width = 1, height = 1, unit = 1, density = 1;
    public boolean swapped;
    /** Zoom is there to be pressed only while Aim is on. */
    public boolean zoomOn;
    /** The line between the stick's side and the look side. */
    public float divider;
    /** The whole glass, for what may leave the safe rectangle (the stick under a thumb at the very edge). */
    public float fullLeft, fullTop, fullRight = 1, fullBottom = 1;
    /** The tags' top edge, and the middle of the editor's bar (always under the tags). */
    public float tagEdge, barY;
    private float viewW, viewH, viewTop = Float.NaN, viewBottom = Float.NaN;
    private final float[] rowY = new float[5];
    private float rowSmall, rowLarge;   // half the height of a menu's upper two rows, and of its lower three
    private boolean changed;

    public TouchLayout() { reset(); }
    public void reset() {
        for (int i = 0; i < COUNT; i++) { x[i] = DEFAULT_X[i]; y[i] = DEFAULT_Y[i]; scale[i] = 1; }
    }
    public static boolean tag(int i) { return i >= PANEL && i <= RT; }
    public static float bound(float v, float lo, float hi) {
        return Float.isNaN(v) || Float.isInfinite(v) ? lo : Math.max(lo, Math.min(hi, v));
    }
    /** Half the width a control takes up: its radius, or a tag's half width. */
    public float halfWidth(int i) { return tag(i) ? radius[i] * wide() : radius[i]; }
    /** How many times wider than high a tag is in the set that is laid out. */
    public float wide() { return fitted == TouchPolicy.MENU ? EDGE_WIDE : TAG_WIDE; }
    /** How far from its centre a button still answers a thumb. */
    public float reach(int i) { return Math.max(radius[i] * REACH, radius[i] + REACH_DP * density); }
    /**
     * The whole view, and the top of the glass that can be used where the tags are (under a cutout, but not
     * pushed down by the screen's round corners: the tags are nowhere near them). Used by the next fit.
     */
    public void view(float w, float h, float usableTop) { view(w, h, usableTop, h); }
    /** And the bottom of the glass that can be seen (over a cutout): a menu's caption, which takes no touch, sits on it. */
    public void view(float w, float h, float usableTop, float usableBottom) { viewW = w; viewH = h; viewTop = usableTop; viewBottom = usableBottom; }
    /**
     * The middle of a menu's caption down the screen, for a caption this high from its middle: in the band under
     * the picture's lowest text (and in the bar under the picture where the glass is taller than 16:9), never
     * off the glass that can be seen. It takes no touch, so the gesture strips do not push it up into the text.
     */
    public float captionY(float half) {
        float glassH = fullBottom - fullTop, pictureH = Math.min(glassH, (fullRight - fullLeft) / PICTURE);
        float free = fullTop + (glassH + pictureH) / 2 - pictureH * CAPTION_BAND;
        float low = (framed() && !Float.isNaN(viewBottom) ? viewBottom : fullBottom) - half - CAPTION_GAP_DP * density;
        return Math.min((free + fullBottom) / 2, low);
    }
    private boolean framed() { return viewW > 0 && viewH > 0; }
    private float put(float old, float v) { if (old != v) changed = true; return v; }
    // The stick's rest ring stays on its own side of the divider; a tag may sit as high as the tags' edge.
    private float boundX(int i, float v) {
        float hw = halfWidth(i), lo = left + hw, hi = left + width - hw;
        if (i == STICK) { if (swapped) lo = Math.min(hi, divider + hw); else hi = Math.max(lo, divider - hw); }
        return bound(v, lo, hi);
    }
    // A tag's place down the screen is counted from the tags' edge (0: its top edge is on it), a cog's from the safe top.
    private float origin(int i) { return tag(i) ? tagEdge + radius[i] : top; }
    private float boundY(int i, float v) {
        float r = radius[i];
        return bound(v, (tag(i) ? Math.min(top, tagEdge) : top) + r, top + height - r);
    }
    /** Lays everything out in the safe rectangle. True when anything is somewhere else, or another size, than before. */
    public boolean fit(float l, float t, float w, float h, float density, float size, boolean swap) {
        swap &= state != TouchPolicy.MENU;   // a menu is the same for either hand
        changed = swapped != swap || this.density != density || fitted != state;
        fitted = state;
        boolean full = state == TouchPolicy.FULL;
        left = put(left, l); top = put(top, t); width = put(width, Math.max(1, w)); height = put(height, Math.max(1, h));
        swapped = swap; this.density = density;
        boolean framed = framed();
        fullLeft = put(fullLeft, framed ? 0 : left); fullTop = put(fullTop, framed ? 0 : top);
        fullRight = put(fullRight, framed ? viewW : left + width); fullBottom = put(fullBottom, framed ? viewH : top + height);
        tagEdge = Float.isNaN(viewTop) ? top : viewTop + TAG_GAP_DP * density;
        float s = bound(size, .7f, 1.4f);
        // The look maths' own measure (a drag of this length is a full push at 100% sensitivity).
        unit = put(unit, Math.min(27 * density, Math.min(width / 25, height / 12)) * s);
        divider = put(divider, left + width * (swap ? 1 - STICK_SIDE : STICK_SIDE));
        float base = Math.min(height, MAX_DP * density / LARGEST), tagsEnd = tagEdge;
        // A menu's two columns. The strip no menu writes in ends EDGE_STRIP into the picture; a tag is no wider
        // than what the safe rectangle has of it, whatever the size setting (but never under EDGE_MIN_DP).
        float edgeTag = 0, columnX = 0;
        if (state == TouchPolicy.MENU) {
            float gap = TAG_GAP_DP * density * s, glassW = fullRight - fullLeft, pictureW = Math.min(glassW, (fullBottom - fullTop) * PICTURE);
            float strip = fullLeft + (glassW - pictureW) / 2 + pictureW * EDGE_STRIP - left;
            edgeTag = Math.min(RADIUS[LT] * base * s, Math.max(EDGE_MIN_DP * density, strip) / 2 / EDGE_WIDE);
            float cog = Math.min(Math.min(width, height) / 4, Math.max(MENU_RADIUS * base, MIN_DP * density) * s);
            columnX = Math.min(left + width - cog - COLUMN_IN_DP * density, left + width - edgeTag * EDGE_WIDE);
            float least = TARGET_DP * density / 2, small = Math.max(edgeTag + gap / 2, least), large = Math.max(cog + gap / 2, small);
            float all = small * 4 + large * 6, room = height * COLUMN_HIGH;
            if (all > room) {
                // too high for the middle of the screen: the rows give up as much of their gaps as it takes, and
                // if that is not enough the columns run on towards the corners
                float small0 = Math.max(edgeTag, least), large0 = Math.max(cog, small0), tight = small0 * 4 + large0 * 6;
                float keep = tight >= room ? 0 : (room - tight) / (all - tight);
                small = small0 + (small - small0) * keep; large = large0 + (large - large0) * keep;
                all = small * 4 + large * 6;
                if (all > height) { float k = height / all; small *= k; large *= k; all = height; }
            }
            rowSmall = small; rowLarge = large;
            float y0 = top + (height - all) / 2;
            rowY[0] = y0 + small; rowY[1] = y0 + small * 3; rowY[2] = y0 + small * 4 + large; rowY[3] = rowY[2] + large * 2; rowY[4] = rowY[3] + large * 2;
        }
        for (int i = 0; i < COUNT; i++) {
            scale[i] = bound(scale[i], .65f, 1.8f);
            int f = full || !shown(i) ? -1 : face(i);
            float r = (f < 0 ? RADIUS[i] : state == TouchPolicy.MENU ? MENU_RADIUS : CUTSCENE_RADIUS) * base;
            if (i != FIRE && i != STICK && !tag(i)) r = Math.max(r, MIN_DP * density);
            r = Math.min(Math.min(width, height) / 4, r * s * (full ? scale[i] : 1));
            if (state == TouchPolicy.MENU && tag(i)) r = edgeTag;
            radius[i] = put(radius[i], r);
            float px, py;
            if (f >= 0 && state == TouchPolicy.MENU) {
                // the column at the right edge, about the middle of the height: Y, X, B under RB and RT
                px = left + width - r - COLUMN_IN_DP * density;
                py = rowY[row(i)];
            } else if (f >= 0) {
                // a cutscene's A, from the corner
                px = swap ? left + r * (1 + FACE_SIDE) : left + width - r * (1 + FACE_SIDE);
                py = top + height - r * (1 + FACE_LOW);
            } else if (state == TouchPolicy.MENU && tag(i)) {
                // RB and RT over the cogs, on their middle line; the left column against the safe rectangle's edge
                px = i == RB || i == RT ? columnX : left + r * EDGE_WIDE;
                py = rowY[row(i)];
            } else {
                float fx = full ? x[i] : DEFAULT_X[i];
                px = left + (swap ? 1 - fx : fx) * width;
                py = origin(i) + (full ? y[i] : DEFAULT_Y[i]) * height;
            }
            cx[i] = put(cx[i], boundX(i, px));
            cy[i] = put(cy[i], boundY(i, py));
            if (tag(i) && shown(i) && state != TouchPolicy.MENU) tagsEnd = Math.max(tagsEnd, tagEdge + radius[i] * 2);
        }
        // The bar and the line of help over it stay clear of the tags along the top.
        barY = put(barY, Math.max(top + height * .23f, tagsEnd + unit * 3.2f));
        return changed;
    }
    /**
     * The control under a point, else MOVE or LOOK (anywhere, out to the edges of the glass), else -1 (the strip
     * above the stick's side); in a menu, else SURFACE. A point belongs to the control whose drawn edge is nearest, so two neighbours
     * never take each other's place and a touch on what is drawn is always that control's (in a menu's columns: to the control whose row it is in). While editing:
     * controls only, the stick among them.
     */
    public int hit(float px, float py, boolean editing) {
        int best = -1;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < COUNT; i++) {
            // what is not there in this state (a menu, a cutscene; a menu's tags in the game) takes nothing: its place is the side's
            if (!shown(i) || (!editing && (i == STICK || (i == ZOOM && !zoomOn)))) continue;
            float dx = px - cx[i], dy = py - cy[i], r = radius[i], d;
            if (tag(i)) {
                // a tag is small: a thumb gets a little more than what is drawn, and in a menu's column never under TARGET_DP
                float wide = wide(), hw = r * wide * 1.12f, hh = r * 1.8f;
                if (state == TouchPolicy.MENU) { float least = TARGET_DP * density / 2; hw = Math.max(hw, least); hh = Math.max(hh, least); }
                if (Math.abs(dx) > hw || Math.abs(dy) > hh) continue;
                d = Math.max(Math.abs(dx) - r * wide, Math.abs(dy) - r);
            } else {
                float reach = reach(i), far = (float) Math.sqrt(dx * dx + dy * dy);
                if (far > reach) continue;
                // the stick's ring is mostly empty: what is measured is its cog, so a button inside the ring can be picked
                d = far - (i == STICK ? r * KNOB : r);
            }
            // in a menu's column a touch is its row's, whatever is drawn larger above or under it
            if (state == TouchPolicy.MENU && row(i) >= 0) d = Math.abs(dy) - (row(i) < 2 ? rowSmall : rowLarge);
            if (d < bestD) { bestD = d; best = i; }
        }
        if (best >= 0 || editing) return best;
        if (state == TouchPolicy.MENU) return SURFACE;
        if ((px < divider) == swapped) return LOOK;
        return py >= top + height * STICK_TOP ? MOVE : -1;
    }
    /** The editor moves a control. It cannot be left with its middle under the editor's bar. */
    public void move(int i, float px, float py) {
        if (px >= left + width * .28f && px <= left + width * .72f && Math.abs(py - barY) < unit) py = py < barY ? barY - unit : barY + unit;
        float nx = (boundX(i, px) - left) / width;
        x[i] = swapped ? 1 - nx : nx;
        y[i] = (boundY(i, py) - origin(i)) / height;
    }
    /** Where the bar's button is, across. */
    public float barX(int item) { return left + width * (.335f + item * .11f); }
    /** The bar's own button under a point (0 smaller, 1 larger, 2 Reset, 3 Done), or -1: the rest of the bar lets a control under it be picked. */
    public int bar(float px, float py) {
        if (Math.abs(py - barY) > unit) return -1;
        for (int i = 0; i < BAR_ITEMS; i++) if (Math.abs(px - barX(i)) <= width * .045f) return i;
        return -1;
    }
}
