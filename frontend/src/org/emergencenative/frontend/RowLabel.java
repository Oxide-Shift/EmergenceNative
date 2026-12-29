// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.graphics.Canvas;
import android.graphics.Paint;

/**
 * The words of a row in the in-game overlay (Gyro aim, Performance overlay) fitted to the room beside its segments:
 * one line, else two smaller ones, else smaller still. In some languages they are far longer than in English, and the
 * segments were drawn over their end (Russian, 2026-12-27).
 */
final class RowLabel {
    private final String label;
    private String first, second = "";
    private float size, wide, laidFor = -1;

    RowLabel(String label) { this.label = first = label; }

    /** Lays the label out for this much room; the width it takes. */
    float lay(Paint text, float room) {
        if (laidFor != room) {
            laidFor = room;
            first = label; second = "";
            text.setTextSize(Ui.dpf(15));
            int cut = label.lastIndexOf(' ');
            if (text.measureText(label) > room && cut > 0) {
                first = label.substring(0, cut); second = label.substring(cut + 1);
                text.setTextSize(Ui.dpf(13));
            }
            float w = Math.max(text.measureText(first), text.measureText(second));
            if (w > room && room > 0) text.setTextSize(Math.max(Ui.dpf(9.5f), text.getTextSize() * room / w));
            size = text.getTextSize();
            wide = Math.max(text.measureText(first), text.measureText(second));
        }
        text.setTextSize(size);
        return wide;
    }

    void draw(Canvas c, Paint text, float x, float cy) {
        if (second.isEmpty()) { c.drawText(first, x, cy + size * 0.34f, text); return; }
        c.drawText(first, x, cy - Ui.dpf(3), text);
        c.drawText(second, x, cy - Ui.dpf(3) + size * 1.15f, text);
    }
}
