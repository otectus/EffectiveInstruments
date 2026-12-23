package com.crims.effectiveinstruments.aura;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 1.7.0: the one definition of "which auras may a performer choose for this
 * instrument, and what does a stored choice resolve to". Pure: the server feeds it
 * the published registry, the client feeds it the synced catalog, so the selector
 * shows exactly the choices the server accepts (handoff §6 "Selector consistency").
 *
 * <p>Allowed list:
 * <ul>
 *   <li>Mapped instrument: the mapping's allowed ids, in order, that exist, are
 *       enabled and support the tier. The stationary tier additionally requires
 *       {@code showInSelector}; mobile offensive presets ship hidden from the
 *       stationary selector but stay choosable on their own instrument.</li>
 *   <li>Unmapped instrument (the advertised fallback for supported third-party
 *       instruments): every enabled preset for the tier with {@code showInSelector}.</li>
 * </ul>
 */
public final class SelectionRules {

    /** The facts about one preset the rules need. */
    public record PresetView(String id, boolean enabled, boolean stationary, boolean mobile, boolean showInSelector) {
        public boolean supports(BuffTier tier) {
            return tier == BuffTier.STATIONARY ? stationary : mobile;
        }

        public static PresetView of(AuraPreset p) {
            return new PresetView(p.id(), p.enabled(), p.supports(BuffTier.STATIONARY),
                    p.supports(BuffTier.MOBILE), p.showInSelector());
        }
    }

    /** A mapping as the rules see it ({@code null} = unmapped). */
    public record MappingView(String defaultId, List<String> allowed) {}

    /** Why a choice resolved the way it did. */
    public enum Reason {
        /** The mapping default applies. */
        DEFAULT,
        /** The stored explicit choice applies. */
        EXPLICIT,
        /** Off / practice. */
        OFF,
        /** Default requested, but the instrument has no mapping: choose an aura. */
        NO_MAPPING,
        /** The stored choice was removed, disabled, wrong-tier or disallowed — default used. */
        SAVED_CHOICE_UNAVAILABLE,
        /** The mapping's default itself is unusable (removed/disabled/wrong tier). */
        DEFAULT_UNAVAILABLE
    }

    /** Resolved aura ({@code null} = none) with its reason. */
    public record Outcome(@Nullable String auraId, Reason reason) {}

    public static boolean usable(@Nullable PresetView p, BuffTier tier) {
        return p != null && p.enabled() && p.supports(tier);
    }

    /** Choosable aura ids for one instrument and tier, in display order. */
    public static List<String> allowedIds(BuffTier tier, @Nullable MappingView mapping,
                                          Map<String, PresetView> presets, Collection<PresetView> orderedPresets) {
        List<String> out = new ArrayList<>();
        if (mapping != null) {
            for (String id : mapping.allowed()) {
                PresetView p = presets.get(id);
                if (!usable(p, tier)) continue;
                if (tier == BuffTier.STATIONARY && !p.showInSelector()) continue;
                if (!out.contains(id)) out.add(id);
            }
            return out;
        }
        for (PresetView p : orderedPresets) {
            if (usable(p, tier) && p.showInSelector()) out.add(p.id());
        }
        return out;
    }

    /** Is an incoming explicit choice acceptable? */
    public static boolean accepts(BuffTier tier, String auraId, @Nullable MappingView mapping,
                                  Map<String, PresetView> presets, Collection<PresetView> orderedPresets) {
        return allowedIds(tier, mapping, presets, orderedPresets).contains(auraId);
    }

    /** Resolve a stored choice to the aura that actually runs. */
    public static Outcome resolve(BuffTier tier, SelectionMode mode, @Nullable String explicitId,
                                  @Nullable MappingView mapping, Map<String, PresetView> presets,
                                  Collection<PresetView> orderedPresets) {
        if (mode == SelectionMode.OFF) return new Outcome(null, Reason.OFF);
        boolean savedUnavailable = false;
        if (mode == SelectionMode.EXPLICIT && explicitId != null) {
            if (accepts(tier, explicitId, mapping, presets, orderedPresets)) {
                return new Outcome(explicitId, Reason.EXPLICIT);
            }
            savedUnavailable = true;
        }
        if (mapping == null) {
            return new Outcome(null, savedUnavailable ? Reason.SAVED_CHOICE_UNAVAILABLE : Reason.NO_MAPPING);
        }
        if (usable(presets.get(mapping.defaultId()), tier)) {
            return new Outcome(mapping.defaultId(), savedUnavailable ? Reason.SAVED_CHOICE_UNAVAILABLE : Reason.DEFAULT);
        }
        return new Outcome(null, Reason.DEFAULT_UNAVAILABLE);
    }

    private SelectionRules() {}
}
