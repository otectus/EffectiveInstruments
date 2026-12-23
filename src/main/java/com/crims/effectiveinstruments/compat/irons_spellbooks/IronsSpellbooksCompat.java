package com.crims.effectiveinstruments.compat.irons_spellbooks;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.performer.OwnerResolver;
import com.crims.effectiveinstruments.spell.ProviderStatus;
import com.crims.effectiveinstruments.spell.SpellProviders;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModList;

/**
 * Iron's Spells 'n Spellbooks bootstrap. One entry point for both integrations:
 * <ul>
 *   <li>summon performers / summon ownership (1.6.0, reflection-only so it keeps
 *       working across Iron's API families, including the 3.4.x legacy line);</li>
 *   <li>the 1.7.0 spell provider, bootstrapped independently of NPC enablement —
 *       disabling {@code npcs.irons_spellbooks} never disables player spell auras.
 *       The provider is only loaded when the version-gated hook plugin decided to
 *       apply its hooks; otherwise its unavailability reason is recorded without
 *       touching any version-specific Iron's class.</li>
 * </ul>
 */
public final class IronsSpellbooksCompat {

    public static final String MODID = "irons_spellbooks";

    private static final String HOOK_DECISION = "effectiveinstruments.irons.hooks.decision";
    private static final String SET_SUMMON_OWNER_EVENT = "io.redspace.ironsspellbooks.api.events.SetSummonOwnerEvent";
    private static final String[] HOOK_TARGETS = {
            "io.redspace.ironsspellbooks.entity.spells.AoeEntity",
            "io.redspace.ironsspellbooks.entity.spells.HealingAoe",
            "io.redspace.ironsspellbooks.entity.spells.EarthquakeAoe",
            "io.redspace.ironsspellbooks.entity.spells.poison_cloud.PoisonSplash",
            "io.redspace.ironsspellbooks.entity.spells.poison_cloud.PoisonCloud",
            "io.redspace.ironsspellbooks.spells.ice.FrostwaveSpell",
            "io.redspace.ironsspellbooks.spells.fire.HeatSurgeSpell",
            "io.redspace.ironsspellbooks.spells.lightning.ShockwaveSpell",
            "io.redspace.ironsspellbooks.spells.holy.FortifySpell",
            "io.redspace.ironsspellbooks.spells.holy.CleanseSpell",
            "io.redspace.ironsspellbooks.capabilities.magic.MagicManager",
            "io.redspace.ironsspellbooks.api.util.CameraShakeManager"
    };

    private static boolean available = false;
    private static boolean initialized = false;
    private static volatile boolean ownershipCache = false;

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
        MinecraftForge.EVENT_BUS.register(IronsSpellbooksEventHandler.class);
        OwnerResolver.register(new IronsSpellbooksOwnerProvider());
        EffectiveInstrumentsMod.LOGGER.info("EI Iron's Spells adapter active");

        // 1.7.0: last-known summon ownership, fed by Iron's own SetSummonOwnerEvent.
        if (classPresent(SET_SUMMON_OWNER_EVENT)) {
            MinecraftForge.EVENT_BUS.addListener(IronsOwnershipCache::onSetSummonOwner);
            MinecraftForge.EVENT_BUS.addListener(IronsOwnershipCache::onEntityLeave);
            ownershipCache = true;
        }

        // 1.7.0: spell provider — only behind the hook plugin's decision. Loading the
        // hook targets (without initialising them) guarantees the plugin has decided
        // and that every applied hook has reported in, even if nothing touched those
        // classes yet; on other Iron's versions missing targets are simply skipped.
        for (String target : HOOK_TARGETS) {
            classPresent(target);
        }
        String decision = System.getProperty(HOOK_DECISION, "");
        if (decision.startsWith("apply:")) {
            IronsSpellProvider.bootstrap();
        } else {
            String why = decision.startsWith("skip:") ? decision.substring(5)
                    : "hook plugin never ran (mixin config not loaded)";
            String key = why.startsWith("unsupported") ? "spell.effectiveinstruments.provider.unsupported_version"
                    : "spell.effectiveinstruments.provider.hooks_missing";
            SpellProviders.recordUnavailable(new ProviderStatus(MODID, true, false, version, key, why));
            EffectiveInstrumentsMod.LOGGER.warn("EI Iron's spell provider unavailable for {}: {}", version, why);
        }
    }

    public static boolean isAvailable() { return available; }

    static boolean ownershipCacheActive() { return ownershipCache; }

    private static boolean classPresent(String fqn) {
        try {
            Class.forName(fqn, false, IronsSpellbooksCompat.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    private IronsSpellbooksCompat() {}
}
