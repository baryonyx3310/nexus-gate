package com.nexusgate.client;

import com.intra.lib.gui.TechPanel;
import net.minecraft.client.gui.GuiGraphics;

/** Shared panel look (graphite body, ceramic header strip, cyan latch) used by the smaller gate screens. */
final class Terminal {
    static final int CYAN = TechPanel.CYAN;
    static final int CYAN_BRIGHT = TechPanel.CYAN_BRIGHT;
    static final int GRAY = TechPanel.GRAY;
    static final int WHITE = TechPanel.WHITE;

    private Terminal() {}

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        TechPanel.panel(g, x, y, w, h);
    }
}
