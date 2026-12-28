package com.crims.effectiveinstruments.client;

import com.crims.effectiveinstruments.aura.AuraAction;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.PresetMetadata;
import com.crims.effectiveinstruments.aura.SelectionRules;
import com.crims.effectiveinstruments.melody.ActivationPolicy;
import com.crims.effectiveinstruments.melody.HintVisibility;
import com.crims.effectiveinstruments.melody.NoteDomain;
import com.crims.effectiveinstruments.network.packet.SyncAuraCatalogS2CPacket;
import com.crims.effectiveinstruments.spell.CatalogResolver;
import com.crims.effectiveinstruments.spell.SpellAvailability;
import com.crims.effectiveinstruments.spell.SpellProviderMode;
import com.crims.effectiveinstruments.spell.SpellResourceMode;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Client-side cache of the server-resolved aura catalog
 * ({@link SyncAuraCatalogS2CPacket}). Built once per received revision; nothing
 * here touches a registry per frame.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientAuraCatalog {

    public record Entry(AuraPreset preset, CatalogResolver.Kind kind, SpellAvailability availability,
                        @Nullable SyncAuraCatalogS2CPacket.SpellView spell) {
        public boolean isSpell() {
            return kind != CatalogResolver.Kind.LEGACY;
        }
    }

    private record State(
            long revision,
            SpellProviderMode mode,
            SpellResourceMode resourceMode,
            boolean providerInstalled,
            boolean providerAvailable,
            String providerVersion,
            String providerReasonKey,
            ActivationPolicy defaultActivationPolicy,
            HintVisibility defaultHintVisibility,
            Map<String, Entry> entries,
            Map<ResourceLocation, SyncAuraCatalogS2CPacket.MappingView> stationary,
            Map<ResourceLocation, SyncAuraCatalogS2CPacket.MappingView> mobile,
            boolean received
    ) {}

    private static final State EMPTY = new State(0L, SpellProviderMode.AUTO, SpellResourceMode.INSTRUMENT,
            false, false, "", "", ActivationPolicy.LEGACY_ACTIVITY, HintVisibility.FULL,
            Map.of(), Map.of(), Map.of(), false);

    private static volatile State state = EMPTY;

    public static void accept(SyncAuraCatalogS2CPacket msg) {
        Map<String, Entry> entries = new LinkedHashMap<>();
        List<SyncAuraCatalogS2CPacket.EntryView> views = new ArrayList<>(msg.entries());
        views.sort(Comparator.comparingInt(SyncAuraCatalogS2CPacket.EntryView::sortOrder)
                .thenComparing(SyncAuraCatalogS2CPacket.EntryView::id));
        for (SyncAuraCatalogS2CPacket.EntryView v : views) {
            entries.put(v.id(), toEntry(v));
        }
        Map<ResourceLocation, SyncAuraCatalogS2CPacket.MappingView> stationary = new LinkedHashMap<>();
        for (SyncAuraCatalogS2CPacket.MappingView m : msg.stationary()) stationary.put(m.instrumentId(), m);
        Map<ResourceLocation, SyncAuraCatalogS2CPacket.MappingView> mobile = new LinkedHashMap<>();
        for (SyncAuraCatalogS2CPacket.MappingView m : msg.mobile()) mobile.put(m.instrumentId(), m);
        state = new State(msg.revision(), msg.mode(), msg.resourceMode(), msg.providerInstalled(),
                msg.providerAvailable(), msg.providerVersion(), msg.providerReasonKey(),
                msg.defaultActivationPolicy(), msg.defaultHintVisibility(),
                entries, stationary, mobile, true);
        com.crims.effectiveinstruments.client.event.AuraOverlayInjector.onCatalogChanged();
    }

    private static Entry toEntry(SyncAuraCatalogS2CPacket.EntryView v) {
        List<AuraPreset.EffectEntry> effects = new ArrayList<>();
        for (SyncAuraCatalogS2CPacket.EffectView e : v.effects()) {
            MobEffect effect = ForgeRegistries.MOB_EFFECTS.getValue(e.effectId());
            if (effect != null) effects.add(new AuraPreset.EffectEntry(effect, e.amplifier()));
        }
        Set<BuffTier> tiers = EnumSet.noneOf(BuffTier.class);
        if ((v.tiersMask() & 1) != 0) tiers.add(BuffTier.STATIONARY);
        if ((v.tiersMask() & 2) != 0) tiers.add(BuffTier.MOBILE);
        if (tiers.isEmpty()) tiers.add(BuffTier.STATIONARY);
        CatalogResolver.Kind kind = CatalogResolver.Kind.values()[v.kind()];
        AuraAction action = v.actionSpellId() != null
                ? new AuraAction.SpellCast(AuraAction.SpellCast.PROVIDER_IRONS, v.actionSpellId(),
                        Math.max(1, v.actionLevel()), AuraAction.Placement.PERFORMER, 0)
                : new AuraAction.LegacyEffects(effects);
        AuraPreset preset = new AuraPreset(v.id(), v.displayName(), v.description(), v.color(),
                action instanceof AuraAction.LegacyEffects ? effects : List.of(),
                0, -1, v.enabled(), v.sortOrder(), v.icon(), v.iconSelected(), tiers, v.showInSelector(),
                SyncAuraCatalogS2CPacket.polarityOf(v), action, PresetMetadata.CODE_DEFINED);
        return new Entry(preset, kind, SpellAvailability.values()[v.availability()], v.spell());
    }

    public static void clear() {
        state = EMPTY;
    }

    public static boolean received() {
        return state.received();
    }

    public static long revision() {
        return state.revision();
    }

    public static SpellResourceMode resourceMode() {
        return state.resourceMode();
    }

    public static SpellProviderMode providerMode() {
        return state.mode();
    }

    public static boolean providerAvailable() {
        return state.providerAvailable();
    }

    public static Optional<Entry> entry(String auraId) {
        return Optional.ofNullable(state.entries().get(auraId));
    }

    public static boolean hasMobileMapping(ResourceLocation instrumentId) {
        return state.mobile().containsKey(instrumentId);
    }

    public static List<AuraPreset> allowedStationary(@Nullable ResourceLocation instrumentId) {
        return allowed(BuffTier.STATIONARY, instrumentId);
    }

    public static List<AuraPreset> allowedMobile(@Nullable ResourceLocation instrumentId) {
        return allowed(BuffTier.MOBILE, instrumentId);
    }

    public static List<AuraPreset> allowed(BuffTier tier, @Nullable ResourceLocation instrumentId) {
        State s = state;
        Map<String, SelectionRules.PresetView> views = new LinkedHashMap<>();
        for (Entry e : s.entries().values()) views.put(e.preset().id(), SelectionRules.PresetView.of(e.preset()));
        SelectionRules.MappingView mapping = mappingView(s, tier, instrumentId);
        List<AuraPreset> out = new ArrayList<>();
        for (String id : SelectionRules.allowedIds(tier, mapping, views, views.values())) {
            Entry e = s.entries().get(id);
            if (e != null) out.add(e.preset());
        }
        return out;
    }

    public static boolean isMapped(BuffTier tier, @Nullable ResourceLocation instrumentId) {
        return rawMapping(state, tier, instrumentId) != null;
    }

    @Nullable
    public static AuraPreset mappedDefault(BuffTier tier, @Nullable ResourceLocation instrumentId) {
        State s = state;
        SyncAuraCatalogS2CPacket.MappingView m = rawMapping(s, tier, instrumentId);
        if (m == null) return null;
        Entry e = s.entries().get(m.defaultAuraId());
        return e == null ? null : e.preset();
    }

    // --- 1.8.0 Melodic Pattern Queries ---

    public static ActivationPolicy activationPolicy(BuffTier tier, @Nullable ResourceLocation instrumentId) {
        State s = state;
        SyncAuraCatalogS2CPacket.MappingView m = rawMapping(s, tier, instrumentId);
        return m != null ? m.policy() : s.defaultActivationPolicy();
    }

    public static HintVisibility hintVisibility(BuffTier tier, @Nullable ResourceLocation instrumentId) {
        State s = state;
        SyncAuraCatalogS2CPacket.MappingView m = rawMapping(s, tier, instrumentId);
        return m != null ? m.hintVisibility() : s.defaultHintVisibility();
    }

    public static String noteDomainId(BuffTier tier, @Nullable ResourceLocation instrumentId) {
        SyncAuraCatalogS2CPacket.MappingView m = rawMapping(state, tier, instrumentId);
        if (m != null) return m.domainId();
        return NoteDomain.forInstrument(instrumentId == null ? null : instrumentId.toString(), tier).id();
    }

    public static List<SyncAuraCatalogS2CPacket.PatternView> patterns(BuffTier tier, @Nullable ResourceLocation instrumentId) {
        SyncAuraCatalogS2CPacket.MappingView m = rawMapping(state, tier, instrumentId);
        return m == null ? List.of() : m.patterns();
    }

    @Nullable
    public static SyncAuraCatalogS2CPacket.PatternView pattern(BuffTier tier, @Nullable ResourceLocation instrumentId,
                                                               @Nullable String auraId) {
        if (auraId == null) return null;
        for (SyncAuraCatalogS2CPacket.PatternView pv : patterns(tier, instrumentId)) {
            if (pv.auraId().equals(auraId)) return pv;
        }
        return null;
    }

    @Nullable
    private static SyncAuraCatalogS2CPacket.MappingView rawMapping(State s, BuffTier tier, @Nullable ResourceLocation instrumentId) {
        if (instrumentId == null) return null;
        return (tier == BuffTier.MOBILE ? s.mobile() : s.stationary()).get(instrumentId);
    }

    @Nullable
    private static SelectionRules.MappingView mappingView(State s, BuffTier tier, @Nullable ResourceLocation instrumentId) {
        SyncAuraCatalogS2CPacket.MappingView m = rawMapping(s, tier, instrumentId);
        return m == null ? null : new SelectionRules.MappingView(m.defaultAuraId(), m.allowed());
    }

    private ClientAuraCatalog() {}
}
