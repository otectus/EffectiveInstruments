package com.crims.effectiveinstruments.compat.genshin;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import net.neoforged.fml.ModList;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Quarantined bootstrap for Genshin Instruments on MC 26.1.2.
 * Imports no GI or Architectury classes. No GI/Arch 26.1.2 release is available yet;
 * reports unavailable if an unsupported jar were somehow present.
 */
public final class GenshinInstrumentsCompat {

    /** Mod id as declared in Genshin Instruments' {@code neoforge.mods.toml}. */
    public static final String MODID = "genshinstrument";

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
        available = false;
        adapterLabel = "unsupported";
        EffectiveInstrumentsMod.LOGGER.warn(
                "Genshin Instruments is installed, but MC 26.1.2 has no verified GI/Architectury release adapter yet — stationary tier compat disabled");
    }

    public static boolean isAvailable() {
        return available;
    }

    public static String adapterLabel() {
        return adapterLabel;
    }

    private GenshinInstrumentsCompat() {}
}
