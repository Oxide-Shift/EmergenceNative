// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** One game's collectibles in the launcher: the finder (CollectiblesView) on a page of its own. */
final class CollectiblesScreen extends Screens.Screen {
    private final Games.Game g;

    CollectiblesScreen(MainActivity a, Games.Game g) { super(a); this.g = g; }

    @Override Screens.Screen fresh() { return new CollectiblesScreen(a, g); }
    @Override void scene(BreachView b) {
        if (a.wide) b.scene(0.86f, 0.3f, 70, 0.7f, 0.9f, g.kind, g.tint);
        else b.scene(0.5f, 1.05f, 120, 0.5f, 0f, g.kind, g.tint);
    }

    @Override View build() {
        ScrollView[] s = new ScrollView[1];
        LinearLayout col = page(s);
        col.addView(header(g.title.replace(":", ""), T.t("Collectibles")));
        a.collectibleGame(g);
        CollectiblesView list = new CollectiblesView(a.ui, g, false);
        list.reader = new CollectiblesView.Reader() {
            @Override public boolean open(Collectibles.Item it, CollectibleLore.Entry e) { return a.readCollectible(it, e); }
            @Override public void close() { a.closeCollectible(); }
        };
        Kit.add(col, list, -1, -2, 16);
        focus = list.first;
        return s[0];
    }
}
