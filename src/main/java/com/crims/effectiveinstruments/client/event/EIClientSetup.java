package com.crims.effectiveinstruments.client.event;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.client.particle.AuraNoteParticleProvider;
import com.crims.effectiveinstruments.particle.EIParticleTypes;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(
        bus = Mod.EventBusSubscriber.Bus.MOD,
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
    public static void onRegisterOverlays(net.minecraftforge.client.event.RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("performance_status", (gui, g, partialTick, width, height) -> {
            if (net.minecraft.client.Minecraft.getInstance().screen != null) return;
            if (!com.crims.effectiveinstruments.config.EIClientConfig.SHOW_PERFORMANCE_STATUS.get()) return;
            net.minecraft.network.chat.Component line = com.crims.effectiveinstruments.client.ClientPerformanceStatus.line();
            if (line == null) return;
            var font = net.minecraft.client.Minecraft.getInstance().font;
            int x = width - font.width(line) - 6;
            int y = height - 40;
            g.drawString(font, line, x, y, 0xFFFFFFFF, true);
        });
    }

    @SubscribeEvent
    public static void onClientConfigReloaded(net.minecraftforge.fml.event.config.ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == com.crims.effectiveinstruments.config.EIClientConfig.SPEC) {
            AuraOverlayInjector.sendPresentationPrefs();
        }
    }
}
