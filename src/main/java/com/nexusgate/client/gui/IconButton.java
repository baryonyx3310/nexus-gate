package com.nexusgate.client.gui;

import net.minecraft.network.chat.Component;

import java.util.function.IntSupplier;

/** Small square TechButton that shows a station icon instead of a label (the "logo" button). */
public class IconButton extends com.intra.lib.gui.IconButton {
    public IconButton(int x, int y, int w, int h, Component narration, int accent, IntSupplier icon, OnPress onPress) {
        super(x, y, w, h, narration, accent, icon,
                (g, cx, cy, size, index, color) -> StationIcons.draw(g, cx, cy, size, index, color, 0), onPress);
    }
}
