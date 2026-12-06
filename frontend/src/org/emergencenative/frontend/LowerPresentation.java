// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.app.Presentation;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.view.Display;

/**
 * The lower screen during play. The game host activity creates one when a game starts and dismisses it when
 * the session ends:
 *
 *   LowerPresentation lower = LowerPresentation.open(activity, game, host);   // null on single-screen devices
 *
 * Not used by the shell itself yet: it needs a game host inside this app, and it has not run on a Thor or a
 * Pocket Duo. Nothing here hard-codes a display id or a device model.
 */
final class LowerPresentation extends Presentation {
    private final Games.Game game;
    private final SessionPanel.Host host;
    private LowerScreenView view;

    private LowerPresentation(Context outer, Display display, Games.Game game, SessionPanel.Host host) {
        super(outer, display);
        this.game = game; this.host = host;
    }

    static LowerPresentation open(Context activity, Games.Game game, SessionPanel.Host host) {
        DisplayManager dm = activity.getSystemService(DisplayManager.class);
        Display[] found = dm == null ? new Display[0] : dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        if (found.length == 0) return null;
        LowerPresentation p = new LowerPresentation(activity, found[0], game, host);
        try { p.show(); } catch (android.view.WindowManager.InvalidDisplayException e) { return null; }
        return p;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // "Running" is all that can be claimed until the host reports pause acknowledgements.
        view = new LowerScreenView(getContext(), game, T.t("Running"), Ui.OK, host);
        setContentView(view);
    }

    @Override public void onBackPressed() { if (view == null || !view.back()) super.onBackPressed(); }
}
