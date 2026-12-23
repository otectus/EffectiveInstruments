package com.crims.effectiveinstruments.client.event;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.client.particle.AuraNoteParticleProvider;
import com.crims.effectiveinstruments.particle.EIParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;

@EventBusSubscriber(
        modid = EffectiveInstrumentsMod.MODID,
        value = Dist.CLIENT
)
public class EIClientSetup {

    @SubscribeEvent
    public static void onRegisterParticleProviders(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(EIParticleTypes.AURA_NOTE.get(), AuraNoteParticleProvider::new);
    }

    /**
     * 1.7.0: when the player edits {@code visuals.particlesMode} or
     * {@code visuals.reducedMotion}, tell the connected server so the native
     * presentation of EI-originated casts follows the new preference.
     */
    /** 1.7.0 (handoff §8A): compact performance status above the hotbar when no screen is open. */
    @SubscribeEvent
    public static void onRegisterOverlays(RegisterGuiLayersEvent event) {
        event.registerAboveAll(
                ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, "performance_status"),
                (g, deltaTracker) -> {
                    if (net.minecraft.client.Minecraft.getInstance().screen != null) return;
                    if (!com.crims.effectiveinstruments.config.EIClientConfig.SHOW_PERFORMANCE_STATUS.get()) return;
                    net.minecraft.network.chat.Component line = com.crims.effectiveinstruments.client.ClientPerformanceStatus.line();
                    if (line == null) return;
                    var font = net.minecraft.client.Minecraft.getInstance().font;
                    int x = g.guiWidth() - font.width(line) - 6;
                    int y = g.guiHeight() - 40;
                    g.drawString(font, line, x, y, 0xFFFFFFFF, true);
                });
    }

    @SubscribeEvent
    public static void onClientConfigReloaded(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == com.crims.effectiveinstruments.config.EIClientConfig.SPEC) {
            AuraOverlayInjector.sendPresentationPrefs();
        }
    }
}
