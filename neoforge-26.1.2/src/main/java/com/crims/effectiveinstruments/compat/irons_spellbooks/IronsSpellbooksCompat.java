package com.crims.effectiveinstruments.compat.irons_spellbooks;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.performer.OwnerResolver;
import com.crims.effectiveinstruments.spell.ProviderStatus;
import com.crims.effectiveinstruments.spell.SpellProviders;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Iron's Spells 'n Spellbooks bootstrap on MC 26.1.2. Keeps the reflection-only
 * summon adapter intact while reporting the spell provider unavailable until an
 * audited Iron's release exists for MC 26.1.2.
 */
public final class IronsSpellbooksCompat {

    public static final String MODID = "irons_spellbooks";

    private static boolean available = false;
    private static boolean initialized = false;

    public static synchronized void initCommon() {
        if (initialized) return;
        initialized = true;
        if (!ModList.get().isLoaded(MODID)) {
            EffectiveInstrumentsMod.LOGGER.debug("EI Iron's Spells adapter: mod absent");
            return;
        }
        String version = ModList.get().getModContainerById(MODID)
                .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
        if (!IronsSpellbooksReflection.tryResolve()) {
            EffectiveInstrumentsMod.LOGGER.warn(
                    "EI Iron's Spells adapter: ModList reports loaded but reflection failed; inert");
            SpellProviders.recordUnavailable(new ProviderStatus(MODID, true, false, version,
                    "spell.effectiveinstruments.provider.unsupported_version", "IMagicSummon not found"));
            return;
        }
        available = true;
        NeoForge.EVENT_BUS.register(IronsSpellbooksEventHandler.class);
        OwnerResolver.register(new IronsSpellbooksOwnerProvider());
        EffectiveInstrumentsMod.LOGGER.info("EI Iron's Spells summon adapter active");

        SpellProviders.recordUnavailable(new ProviderStatus(MODID, true, false, version,
                "spell.effectiveinstruments.provider.unsupported_version",
                "no audited Iron's Spells build for Minecraft 26.1.2"));
        EffectiveInstrumentsMod.LOGGER.warn("EI Iron's spell provider unavailable for {}: no audited 26.1.2 hooks", version);
    }

    public static boolean isAvailable() { return available; }

    static boolean ownershipCacheActive() { return false; }

    private IronsSpellbooksCompat() {}
}
