package com.crims.effectiveinstruments.compat.genshin;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import net.minecraftforge.fml.ModList;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Quarantined bootstrap for Genshin Instruments. <b>Imports no GI or Architectury
 * classes</b> — the only coupling is the mod id string. Selects the matching event
 * adapter (GI 5.2+ Architectury events vs legacy GI 5.0 Forge EventBus events)
 * before either adapter class is loaded, and registers exactly once.
 */
public final class GenshinInstrumentsCompat {

    /** Mod id as declared in Genshin Instruments' {@code mods.toml}. */
    public static final String MODID = "genshinstrument";

    private static final String NOTE_EVENT_CLASS = "com.cstav.genshinstrument.event.NoteSoundPlayedEvent";
    private static final String ARCH_EVENT_CLASS = "dev.architectury.event.Event";

    private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);
    private static volatile boolean available = false;
    private static volatile String adapterLabel = "none";

    public static void initCommon() {
        if (!INITIALIZED.compareAndSet(false, true)) return;
        if (!ModList.get().isLoaded(MODID)) {
            EffectiveInstrumentsMod.LOGGER.debug(
                    "Genshin Instruments not present — stationary tier compat inactive");
            return;
        }
        try {
            ClassLoader cl = GenshinInstrumentsCompat.class.getClassLoader();
            Class<?> noteEventClass = Class.forName(NOTE_EVENT_CLASS, false, cl);
            if (noteEventClass.isInterface()) {
                Class.forName(ARCH_EVENT_CLASS, false, cl);
                Genshin52EventAdapter.register();
                available = true;
                adapterLabel = "gi-5.2-architectury";
                EffectiveInstrumentsMod.LOGGER.info(
                        "Genshin Instruments detected — stationary tier compat enabled ({})", adapterLabel);
            } else if (net.minecraftforge.eventbus.api.Event.class.isAssignableFrom(noteEventClass)) {
                Genshin50LegacyEventAdapter.register();
                available = true;
                adapterLabel = "gi-5.0-forge";
                EffectiveInstrumentsMod.LOGGER.info(
                        "Genshin Instruments detected — stationary tier compat enabled ({})", adapterLabel);
            } else {
                available = false;
                adapterLabel = "unsupported";
                EffectiveInstrumentsMod.LOGGER.warn(
                        "Genshin Instruments {} has an unexpected event shape — stationary tier compat disabled",
                        NOTE_EVENT_CLASS);
            }
        } catch (Throwable t) {
            available = false;
            adapterLabel = "error";
            EffectiveInstrumentsMod.LOGGER.warn(
                    "Failed to initialize Genshin Instruments compat — stationary tier disabled: {}",
                    t.toString());
        }
    }

    public static boolean isAvailable() {
        return available;
    }

    public static String adapterLabel() {
        return adapterLabel;
    }

    private GenshinInstrumentsCompat() {}
}
