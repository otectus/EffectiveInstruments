package com.crims.effectiveinstruments.compat.irons_spellbooks;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.spell.CastOutcome;
import com.crims.effectiveinstruments.spell.CastResult;
import com.crims.effectiveinstruments.spell.FieldStats;
import com.crims.effectiveinstruments.spell.PerformanceCastContext;
import com.crims.effectiveinstruments.spell.ProviderStatus;
import com.crims.effectiveinstruments.spell.SpellAvailability;
import com.crims.effectiveinstruments.spell.SpellCheck;
import com.crims.effectiveinstruments.spell.SpellCooldownLedger;
import com.crims.effectiveinstruments.spell.SpellInfo;
import com.crims.effectiveinstruments.spell.SpellProvider;
import com.crims.effectiveinstruments.spell.SpellProviders;
import com.crims.effectiveinstruments.spell.StopReason;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.registry.AttributeRegistry;
import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import io.redspace.ironsspellbooks.api.util.Utils;
import io.redspace.ironsspellbooks.capabilities.magic.MagicManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The Iron's Spells 'n Spellbooks {@link SpellProvider}. Lives entirely in
 * {@code compat/irons_spellbooks/}; common code only sees the interface.
 *
 * <p>Available only when (a) the version-gated mixin plugin decided to apply the
 * hooks, (b) every gameplay hook actually applied, and (c) all eight curated spells
 * resolve in the native registry. Anything else is reported with a readable reason
 * and the scheduler never calls into Iron's.
 */
public final class IronsSpellProvider implements SpellProvider {

    static final String ID = "irons_spellbooks";
    /** Gameplay hooks that must all be applied (simple class names, see IronsHookPlugin). */
    static final Set<String> REQUIRED_HOOKS = Set.of("AoeEntityMixin", "HealingAoeMixin", "EarthquakeAoeMixin",
            "PoisonSplashMixin", "PoisonCloudMixin", "FrostwaveSpellMixin", "HeatSurgeSpellMixin",
            "ShockwaveSpellMixin", "FortifySpellMixin", "CleanseSpellMixin");
    private static final String PROP_DECISION = "effectiveinstruments.irons.hooks.decision";
    private static final String PROP_APPLIED = "effectiveinstruments.irons.hooks.applied";
    private static final String PROP_PRESENTATION = "effectiveinstruments.irons.hooks.presentation";

    private static IronsSpellProvider instance;
    private final Map<ResourceLocation, NativeSpellAdapter> adapters = CuratedSpellAdapters.all();
    private volatile ProviderStatus status;

    private IronsSpellProvider(ProviderStatus status) {
        this.status = status;
    }

    /** Common-setup bootstrap, called by {@link IronsSpellbooksCompat#initCommon()}. */
    static synchronized void bootstrap() {
        if (instance != null) return;
        String version = ModList.get().getModContainerById(ID)
                .map(c -> c.getModInfo().getVersion().toString()).orElse(null);
        ProviderStatus st = evaluate(version);
        instance = new IronsSpellProvider(st);
        SpellProviders.register(instance);
        if (st.available()) {
            MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, IronsFieldRegistry::onEntityJoin);
            MinecraftForge.EVENT_BUS.addListener(IronsFieldRegistry::onEntityLeave);
            MinecraftForge.EVENT_BUS.addListener(IronsSpellProvider::onServerTick);
            EffectiveInstrumentsMod.LOGGER.info("EI Iron's spell provider active for {} ({} curated spells)",
                    version, instance.adapters.size());
        } else {
            EffectiveInstrumentsMod.LOGGER.warn("EI Iron's spell provider unavailable: {}", st.detail());
        }
        // The catalog may already have been resolved without a provider (integrated
        // server boots after common setup, so normally it has not).
        if (AuraRegistry.isLoaded() && AuraRegistry.catalog().revision() > 0) {
            AuraRegistry.resolveCatalog(AuraRegistry.ChangeReason.PROVIDER_REFRESH);
        }
    }

    private static ProviderStatus evaluate(@Nullable String version) {
        String decision = System.getProperty(PROP_DECISION, "");
        if (decision.isEmpty()) {
            return new ProviderStatus(ID, true, false, version, "spell.effectiveinstruments.provider.hooks_missing",
                    "hook plugin never ran (mixin config not loaded)");
        }
        if (decision.startsWith("skip:")) {
            String why = decision.substring(5);
            String key = why.startsWith("unsupported") ? "spell.effectiveinstruments.provider.unsupported_version"
                    : "spell.effectiveinstruments.provider.hooks_missing";
            return new ProviderStatus(ID, true, false, version, key, why);
        }
        Set<String> applied = new HashSet<>(Arrays.asList(System.getProperty(PROP_APPLIED, "").split(",")));
        List<String> missing = new ArrayList<>();
        for (String hook : REQUIRED_HOOKS) {
            if (!applied.contains(hook)) missing.add(hook);
        }
        if (!missing.isEmpty()) {
            return new ProviderStatus(ID, true, false, version, "spell.effectiveinstruments.provider.hooks_missing",
                    "hooks not applied: " + missing);
        }
        List<String> unresolved = new ArrayList<>();
        for (NativeSpellAdapter a : CuratedSpellAdapters.all().values()) {
            AbstractSpell spell = SpellRegistry.getSpell(a.spellId);
            if (spell == null || spell == SpellRegistry.none() || !a.spellId.equals(spell.getSpellResource())) {
                unresolved.add(a.spellId.toString());
            }
        }
        if (!unresolved.isEmpty()) {
            return new ProviderStatus(ID, true, false, version, "spell.effectiveinstruments.provider.spells_missing",
                    "spells not registered: " + unresolved);
        }
        String presentation = System.getProperty(PROP_PRESENTATION, "");
        return new ProviderStatus(ID, true, true, version, null,
                "hooks applied (" + REQUIRED_HOOKS.size() + " gameplay; presentation: "
                        + (presentation.isEmpty() ? "none" : presentation) + ")");
    }

    // --- SpellProvider --------------------------------------------------------

    @Override
    public String id() {
        return ID;
    }

    @Override
    public ProviderStatus status() {
        return status;
    }

    @Override
    public SpellCheck check(ResourceLocation spellId, int requestedLevel) {
        if (!status.available()) return SpellCheck.of(SpellAvailability.PROVIDER_UNAVAILABLE, status.detail());
        AbstractSpell spell = SpellRegistry.getSpell(spellId);
        if (spell == null || spell == SpellRegistry.none() || !spellId.equals(spell.getSpellResource())) {
            return SpellCheck.of(SpellAvailability.UNKNOWN_SPELL, "no registered spell " + spellId);
        }
        NativeSpellAdapter adapter = adapters.get(spellId);
        if (adapter == null) {
            return new SpellCheck(SpellAvailability.NO_ADAPTER, spell.getMinLevel(), spell.getMaxLevel(), null, null,
                    "registered, but no reviewed EI adapter (only the eight curated spells are auto-cast)");
        }
        if (!spell.isEnabled()) {
            return new SpellCheck(SpellAvailability.SPELL_DISABLED, spell.getMinLevel(), spell.getMaxLevel(),
                    adapter.support(), adapter.placement().name(), "disabled in Iron's spell config");
        }
        return new SpellCheck(SpellAvailability.AVAILABLE, spell.getMinLevel(), spell.getMaxLevel(),
                adapter.support(), adapter.placement().name(), null);
    }

    @Override
    public Optional<SpellInfo> describe(ResourceLocation spellId, int level, @Nullable LivingEntity caster) {
        NativeSpellAdapter adapter = adapters.get(spellId);
        AbstractSpell spell = SpellRegistry.getSpell(spellId);
        if (adapter == null || spell == null || spell == SpellRegistry.none()) return Optional.empty();
        int lvl = Math.max(spell.getMinLevel(), Math.min(spell.getMaxLevel(), level));
        int color;
        try {
            color = Utils.packRGB(spell.getSchoolType().getTargetingColor());
        } catch (Throwable t) {
            color = 0xFFFFFF;
        }
        float radius;
        int lifetime;
        if (caster != null) {
            radius = safeRadius(adapter, spell, lvl, caster);
            lifetime = adapter.fieldLifetimeTicks(spell, lvl, caster);
        } else {
            radius = baselineRadius(adapter, spell, lvl);
            lifetime = baselineLifetime(adapter, lvl);
        }
        int castTicks = caster == null ? spell.getCastTime(lvl) : nativeCastTicks(spellId, lvl, caster);
        return Optional.of(new SpellInfo(spellId, spell.getComponentId(), spell.getSpellIconResource(), color, lvl,
                castTicks, spell.getSpellCooldown(), radius, lifetime, spell.getManaCost(lvl)));
    }

    @Override
    public boolean isCastingNatively(LivingEntity entity) {
        return IronsCastExecutor.isCastingNatively(entity);
    }

    @Override
    public int nativeCooldownRemaining(ServerPlayer player, ResourceLocation spellId) {
        AbstractSpell spell = SpellRegistry.getSpell(spellId);
        if (spell == null || spell == SpellRegistry.none()) return 0;
        return IronsCastExecutor.nativeCooldownRemaining(MagicData.getPlayerMagicData(player), spell);
    }

    @Override
    public int effectiveCooldownTicks(ResourceLocation spellId, LivingEntity caster) {
        AbstractSpell spell = SpellRegistry.getSpell(spellId);
        if (spell == null || spell == SpellRegistry.none()) return 0;
        try {
            if (caster instanceof ServerPlayer sp) {
                return MagicManager.getEffectiveSpellCooldown(spell, sp, io.redspace.ironsspellbooks.api.spells.CastSource.NONE);
            }
            double reduction = attributeOr(caster, AttributeRegistry.COOLDOWN_REDUCTION.get(), 1.0);
            return (int) (spell.getSpellCooldown() * (2 - Utils.softCapFormula(reduction)));
        } catch (Throwable t) {
            return spell.getSpellCooldown();
        }
    }

    @Override
    public int nativeCastTicks(ResourceLocation spellId, int level, LivingEntity caster) {
        AbstractSpell spell = SpellRegistry.getSpell(spellId);
        if (spell == null || spell == SpellRegistry.none()) return 0;
        try {
            return spell.getEffectiveCastTime(level, caster);
        } catch (Throwable t) {
            return spell.getCastTime(level);
        }
    }

    @Override
    public float nativeRadius(ResourceLocation spellId, int level, LivingEntity caster) {
        NativeSpellAdapter adapter = adapters.get(spellId);
        AbstractSpell spell = SpellRegistry.getSpell(spellId);
        if (adapter == null || spell == null || spell == SpellRegistry.none()) return 0f;
        int lvl = Math.max(spell.getMinLevel(), Math.min(spell.getMaxLevel(), level));
        return safeRadius(adapter, spell, lvl, caster);
    }

    @Override
    public CastResult execute(PerformanceCastContext context) {
        if (!status.available()) {
            return CastResult.of(CastOutcome.UNAVAILABLE, SpellAvailability.PROVIDER_UNAVAILABLE.translationKey(), status.detail());
        }
        NativeSpellAdapter adapter = adapters.get(context.action().spellId());
        if (adapter == null) {
            return CastResult.of(CastOutcome.UNAVAILABLE, SpellAvailability.NO_ADAPTER.translationKey(),
                    "no reviewed adapter for " + context.action().spellId());
        }
        return IronsCastExecutor.execute(context, adapter);
    }

    @Override
    public void stopPerformer(UUID performerId, StopReason reason) {
        IronsFieldRegistry.stopPerformer(performerId, reason);
    }

    @Override
    public void stopAll(StopReason reason) {
        IronsFieldRegistry.stopAll(reason);
    }

    @Override
    public FieldStats fieldStats(UUID performerId) {
        return IronsFieldRegistry.stats(performerId);
    }

    @Override
    public List<String> diagnostics(@Nullable UUID performerId) {
        List<String> out = new ArrayList<>();
        out.add("Iron's provider: " + (status.available() ? "available" : "UNAVAILABLE") + " version=" + status.version()
                + " (" + status.detail() + ")");
        out.add("Owned field families (server): " + IronsFieldRegistry.familyCount()
                + " | open hook scopes: " + IronsCastScope.depth());
        if (performerId != null) {
            for (IronsFieldRegistry.Family f : IronsFieldRegistry.familiesOf(performerId)) {
                out.add("  field " + f.spellId() + " entities=" + f.entities().size() + " radius="
                        + String.format(java.util.Locale.ROOT, "%.1f", f.radius()) + " expiresAt=" + f.expiryTick());
            }
        }
        return out;
    }

    // --- Helpers --------------------------------------------------------------

    private static float safeRadius(NativeSpellAdapter adapter, AbstractSpell spell, int level, LivingEntity caster) {
        try {
            return adapter.nativeRadius(spell, level, caster);
        } catch (Throwable t) {
            return baselineRadius(adapter, spell, level);
        }
    }

    /** Native radius for a caster with base attributes (UI only). */
    private static float baselineRadius(NativeSpellAdapter adapter, AbstractSpell spell, int level) {
        if (adapter instanceof CuratedSpellAdapters.Earthquake) return 8f;
        try {
            return adapter.nativeRadius(spell, level, null);
        } catch (Throwable t) {
            return 0f;
        }
    }

    private static int baselineLifetime(NativeSpellAdapter adapter, int level) {
        try {
            return adapter.fieldLifetimeTicks(null, level, null);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static double attributeOr(LivingEntity e, Attribute attribute, double fallback) {
        return e.getAttributes().hasAttribute(attribute) ? e.getAttributeValue(attribute) : fallback;
    }

    static int maxOwnedEntities() {
        try {
            return EIServerConfig.IRONS_MAX_OWNED_SPELL_ENTITIES_PER_PERFORMER.get();
        } catch (IllegalStateException e) {
            return 4;
        }
    }

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        // No scope may outlive the tick that opened it.
        IronsCastScope.sanitize();
        MinecraftServer server = event.getServer();
        if (server == null) return;
        IronsFieldRegistry.tick(server, SpellCooldownLedger.clock(server), AuraRegistry.revision());
    }

    private static long debugWindowStart = Long.MIN_VALUE;
    private static int debugLines = 0;

    /** Bounded debug logging ({@code ironsSpellbooks.debugSpells}). */
    static void debug(String fmt, Object... args) {
        boolean on;
        try {
            on = EIServerConfig.IRONS_DEBUG_SPELLS.get();
        } catch (IllegalStateException e) {
            on = false;
        }
        if (!on) return;
        long now = System.currentTimeMillis() / 1000L;
        if (now != debugWindowStart) {
            debugWindowStart = now;
            debugLines = 0;
        }
        if (debugLines++ >= 16) return;
        EffectiveInstrumentsMod.LOGGER.info("[EI irons] " + fmt, args);
    }
}
