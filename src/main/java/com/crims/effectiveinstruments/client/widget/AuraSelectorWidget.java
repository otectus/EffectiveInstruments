package com.crims.effectiveinstruments.client.widget;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Stationary-screen host for a {@link SelectorController} (1.7.0). The widget is a
 * screen child so it receives clicks and narration; layout, drawing and keyboard
 * handling live in the controller shared with the Immersive Melodies overlay.
 */
@OnlyIn(Dist.CLIENT)
public class AuraSelectorWidget extends AbstractWidget {

    private final SelectorController controller;

    public AuraSelectorWidget(int parentScreenWidth, SelectorController controller) {
        super(0, 0, 0, 0, Component.translatable("widget.effectiveinstruments.aura_selector"));
        this.controller = controller;
        relayout(parentScreenWidth);
    }

    public void relayout(int parentScreenWidth) {
        controller.layout(parentScreenWidth);
        setX(controller.x());
        setY(controller.y());
        this.width = controller.width();
        this.height = controller.height();
    }

    public SelectorController controller() {
        return controller;
    }

    @Override
    public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        controller.render(g, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return controller.click(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return controller.key(keyCode, modifiers);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, getMessage());
        int focus = controller.focusIndex();
        if (focus >= 0) output.add(NarratedElementType.HINT, controller.narration(focus));
        else output.add(NarratedElementType.USAGE, Component.translatable("narration.effectiveinstruments.selector.usage"));
    }
}
