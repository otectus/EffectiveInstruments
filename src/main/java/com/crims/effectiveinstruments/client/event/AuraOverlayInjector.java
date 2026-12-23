package com.crims.effectiveinstruments.client.event;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.client.ClientAuraCatalog;
import com.crims.effectiveinstruments.client.ClientInstrumentData;
import com.crims.effectiveinstruments.client.ClientPerformanceStatus;
import com.crims.effectiveinstruments.client.ClientSpellStatus;
import com.crims.effectiveinstruments.client.widget.AuraIcons;
import com.crims.effectiveinstruments.client.widget.AuraSelectorWidget;
import com.crims.effectiveinstruments.client.widget.SelectorController;
import com.crims.effectiveinstruments.compat.genshin.client.GenshinInstrumentScreenBridge;
import com.crims.effectiveinstruments.compat.immersivemelodies.client.ImmersiveMelodiesScreenBridge;
import com.crims.effectiveinstruments.config.EIClientConfig;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import com.crims.effectiveinstruments.network.packet.ClientPresentationC2SPacket;
import com.crims.effectiveinstruments.network.packet.InstrumentOpenC2SPacket;
import com.crims.effectiveinstruments.network.packet.SyncAuraSelectionS2CPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;

/**
 * Injects the aura selector into instrument screens.
 *
 * <ul>
 *   <li><b>Stationary</b> (Genshin Instruments, Even More Instruments, allow-listed
 *       screens): an {@link AuraSelectorWidget} screen child.</li>
 *   <li><b>Mobile</b> (Immersive Melodies): drawn on {@code Render.Post} and
 *       hit-tested on {@code MouseButtonPressed.Pre}, because IM rebuilds its widgets.</li>
 * </ul>
 * 1.7.0: both use one {@link SelectorController}. The client keeps no aura
 * overrides of its own — the selected state is always the server's
 * ({@link SyncAuraSelectionS2CPacket}), sent after open, after every choice
 * (accepted or rejected), after reloads and on login. Keyboard: Alt+arrows /
 * Alt+Enter on both paths (note keys stay free for playing).
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(bus = Mod.EventBusSubscriber.Bus.FORGE, modid = EffectiveInstrumentsMod.MODID, value = Dist.CLIENT)
public class AuraOverlayInjector {

    @Nullable private static SelectorController controller;
    @Nullable private static AuraSelectorWidget stationaryWidget;
    @Nullable private static Screen stationaryScreen;
    @Nullable private static Screen imScreen;
    /** Last server answer, kept so a controller built after it still shows the right state. */
    @Nullable private static SyncAuraSelectionS2CPacket lastSelection;

    /** True while an EI overlay is attached to an open instrument screen. */
    public static boolean anyOverlayOpen() {
        return stationaryScreen != null || imScreen != null;
    }

    @SubscribeEvent
    public static void onScreenInit(final ScreenEvent.Init.Post event) {
        if (!EIClientConfig.SHOW_OVERLAY.get()) return;
        if (!ClientAuraCatalog.received()) return;
        Screen screen = event.getScreen();
        boolean genshin = GenshinInstrumentScreenBridge.isInstrumentScreen(screen);
        boolean allowlisted = EIClientConfig.SCREEN_CLASS_ALLOWLIST.get().contains(screen.getClass().getName());
        boolean mobile = ImmersiveMelodiesScreenBridge.isImmersiveMelodiesScreen(screen);
        if (mobile) {
            openMobile(screen);
            return;
        }
        if (!genshin && !allowlisted) return;

        ResourceLocation instrumentId = genshin ? GenshinInstrumentScreenBridge.getInstrumentId(screen) : null;
        boolean sameScreen = screen == stationaryScreen && controller != null;
        if (!sameScreen) {
            controller = new SelectorController(BuffTier.STATIONARY, instrumentId);
            applyLast(controller);
            if (instrumentId != null) EIPacketHandler.sendToServer(new InstrumentOpenC2SPacket(instrumentId, false));
        }
        stationaryScreen = screen;
        // Init.Post re-fires on resize: build a fresh widget for the new width.
        stationaryWidget = new AuraSelectorWidget(screen.width, controller);
        event.addListener(stationaryWidget);
    }

    private static void openMobile(Screen screen) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        ResourceLocation imId = findHeldImInstrument(player);
        if (imId == null) {
            player.displayClientMessage(Component.translatable("message.effectiveinstruments.im_overlay_hold_required")
                    .withStyle(net.minecraft.ChatFormatting.YELLOW), true);
            return;
        }
        if (screen != imScreen || controller == null || controller.tier() != BuffTier.MOBILE) {
            controller = new SelectorController(BuffTier.MOBILE, imId);
            applyLast(controller);
            EIPacketHandler.sendToServer(new InstrumentOpenC2SPacket(imId, true));
        }
        imScreen = screen;
        controller.layout(screen.width);
        if (!ClientAuraCatalog.isMapped(BuffTier.MOBILE, imId)) {
            player.displayClientMessage(Component.translatable("selector.effectiveinstruments.reason.no_mapping")
                    .withStyle(net.minecraft.ChatFormatting.GRAY), true);
        }
    }

    private static void applyLast(SelectorController c) {
        if (lastSelection != null) c.accept(lastSelection);
    }

    @SubscribeEvent
    public static void onScreenRenderPost(final ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        GuiGraphics g = event.getGuiGraphics();
        if (controller == null) return;
        if (screen == stationaryScreen && stationaryWidget != null) {
            drawStatusLines(g, controller.x() + controller.width(), controller.y() + controller.height() + 3);
            return;
        }
        if (screen != imScreen) return;
        controller.render(g, event.getMouseX(), event.getMouseY());
        drawStatusLines(g, controller.x() + controller.width(), controller.y() + controller.height() + 3);
    }

    /** Spell status, selection reason and performance status, right-aligned. */
    private static void drawStatusLines(GuiGraphics g, int rightX, int y) {
        var font = Minecraft.getInstance().font;
        int line = y;
        for (Component c : new Component[]{ClientSpellStatus.statusLine(),
                controller == null ? null : controller.reasonLine(),
                EIClientConfig.SHOW_PERFORMANCE_STATUS.get() ? ClientPerformanceStatus.line() : null}) {
            if (c == null) continue;
            g.drawString(font, c, rightX - font.width(c), line, 0xFFFFFFFF, true);
            line += 10;
        }
    }

    @SubscribeEvent
    public static void onImMousePressed(final ScreenEvent.MouseButtonPressed.Pre event) {
        if (imScreen == null || event.getScreen() != imScreen || controller == null) return;
        if (controller.click(event.getMouseX(), event.getMouseY(), event.getButton())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onKeyPressed(final ScreenEvent.KeyPressed.Pre event) {
        if (controller == null) return;
        Screen s = event.getScreen();
        if (s != imScreen && s != stationaryScreen) return;
        if (controller.key(event.getKeyCode(), event.getModifiers())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onScreenClose(final ScreenEvent.Closing event) {
        Screen closed = event.getScreen();
        if (closed == stationaryScreen || closed == imScreen) clearOverlay(true);
    }

    private static void clearOverlay(boolean notifyServer) {
        if (notifyServer && imScreen != null && controller != null && controller.instrumentId() != null) {
            EIPacketHandler.sendToServer(new InstrumentOpenC2SPacket(controller.instrumentId(), true, true));
        }
        controller = null;
        stationaryWidget = null;
        stationaryScreen = null;
        imScreen = null;
    }

    /** Defensive: overlay state never outlives its host screen (non-Closing swaps). */
    @SubscribeEvent
    public static void onClientTick(final TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Screen current = Minecraft.getInstance().screen;
        if (imScreen != null && current != imScreen) clearOverlay(true);
        if (stationaryScreen != null && current != stationaryScreen) clearOverlay(false);
    }

    @SubscribeEvent
    public static void onPlayerLogin(final ClientPlayerNetworkEvent.LoggingIn event) {
        sendPresentationPrefs();
    }

    /** Report particlesMode / reducedMotion so the server can limit EI-originated native presentation. */
    public static void sendPresentationPrefs() {
        if (Minecraft.getInstance().getConnection() == null) return;
        try {
            EIPacketHandler.sendToServer(new ClientPresentationC2SPacket(
                    EIClientConfig.PARTICLES_MODE.get().ordinal(), EIClientConfig.REDUCED_MOTION.get()));
        } catch (Throwable t) {
            EffectiveInstrumentsMod.LOGGER.debug("[EI] could not send presentation prefs: {}", t.toString());
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(final ClientPlayerNetworkEvent.LoggingOut event) {
        clearOverlay(false);
        lastSelection = null;
        ClientAuraCatalog.clear();
        ClientSpellStatus.clear();
        ClientPerformanceStatus.clear();
        ClientInstrumentData.clear();
        AuraIcons.clearCache();
    }

    /** The server's authoritative choice (open, select, reject, reload, login). */
    public static void onServerSelection(SyncAuraSelectionS2CPacket msg) {
        lastSelection = msg;
        if (controller != null) controller.accept(msg);
    }

    /** The catalog changed (reload): rebuild the offered choices in place. */
    public static void onCatalogChanged() {
        if (controller != null) {
            controller.rebuild();
            Screen s = imScreen != null ? imScreen : stationaryScreen;
            if (s != null) {
                if (stationaryWidget != null && s == stationaryScreen) stationaryWidget.relayout(s.width);
                else controller.layout(s.width);
            }
        }
    }

    /** Held item with a mobile mapping (main hand first), else any Immersive Melodies item. */
    @Nullable
    private static ResourceLocation findHeldImInstrument(LocalPlayer player) {
        ResourceLocation fallback = null;
        for (ItemStack stack : player.getHandSlots()) {
            if (stack.isEmpty()) continue;
            ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (itemId == null) continue;
            if (ClientAuraCatalog.isMapped(BuffTier.MOBILE, itemId)) return itemId;
            if (fallback == null && "immersive_melodies".equals(itemId.getNamespace())) fallback = itemId;
        }
        return fallback;
    }
}
