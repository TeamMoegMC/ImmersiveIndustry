package com.teammoeg.immersiveindustry.content.power;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** The coil, stream and IE coke oven fuel gauge are independent layers. */
final class CombustorPanel {
    private static final ResourceLocation COKE_OVEN = new ResourceLocation("immersiveengineering", "textures/gui/coke_oven.png");
    static final int FLAME_X = 108, FLAME_Y = 59, FLAME_WIDTH = 9;

    private CombustorPanel() {}

    static void drawFuel(GuiGraphics g, int x, int y, int height) {
        int top = PlantMenu.FLAME_HEIGHT - height;
        g.blit(COKE_OVEN, x + FLAME_X, y + FLAME_Y, 193, 1, FLAME_WIDTH, PlantMenu.FLAME_HEIGHT);
        if (height > 0)
            g.blit(COKE_OVEN, x + FLAME_X, y + FLAME_Y + top, 179, 1 + top, FLAME_WIDTH, height);
    }

    static void drawProcess(GuiGraphics g, ResourceLocation atlas, int x, int y,
                            boolean running, boolean melting, int frame) {
        g.blit(atlas, x + 90, y + 23, 0, 90, 46, 32);
        if (running && !melting)
            g.blit(atlas, x + 97, y + 29, frame * 32, 124, 32, 22);
    }
}
