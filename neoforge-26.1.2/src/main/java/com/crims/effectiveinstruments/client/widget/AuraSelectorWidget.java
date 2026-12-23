package com.crims.effectiveinstruments.client.widget;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Stationary-screen host for a {@link SelectorController} (1.7.0). The widget is a
 * screen child so it receives clicks and narration; layout, drawing and keyboard
 * handling live in the controller shared with the Immersive Melodies overlay.
 */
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
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        controller.render(g, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
        return controller.click(event.x(), event.y(), event.button());
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return controller.key(event.key(), event.modifiers());
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, getMessage());
        int focus = controller.focusIndex();
        if (focus >= 0) output.add(NarratedElementType.HINT, controller.narration(focus));
        else output.add(NarratedElementType.USAGE, Component.translatable("narration.effectiveinstruments.selector.usage"));
    }
}
