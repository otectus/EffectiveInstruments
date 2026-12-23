package com.crims.effectiveinstruments.spell;

import com.crims.effectiveinstruments.aura.AuraPreset;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Immutable server snapshot of every preset's effective action, presentation and
 * availability for one configuration revision. Built by {@code AuraRegistry} after
 * the SERVER config is loaded and swapped in atomically on the server thread; the
 * client receives a bounded copy of it ({@code SyncAuraCatalogS2CPacket}) so the
 * server, never a client's local files, decides what an aura does.
 *
 * @param revision       monotonically increasing per registry swap
 * @param mode           provider mode in effect
 * @param resourceMode   resource policy in effect
 * @param providerStatus provider health at resolution time
 * @param entries        per preset id, in registry order
 */
public record ResolvedAuraCatalog(
        long revision,
        SpellProviderMode mode,
        SpellResourceMode resourceMode,
        ProviderStatus providerStatus,
        Map<String, Entry> entries
) {
    /**
     * @param effective  the preset the server executes (spell action substituted where resolved)
     * @param source     the preset as loaded from disk
     * @param resolution why the effective action was chosen
     * @param spell      provider facts for spell kinds (baseline caster), or {@code null}
     */
    public record Entry(AuraPreset effective, AuraPreset source, CatalogResolver.Resolution resolution,
                        @Nullable SpellInfo spell) {
        public boolean runnable() {
            return effective.enabled() && resolution.availability().available();
        }
    }

    public ResolvedAuraCatalog {
        entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
    }

    public static ResolvedAuraCatalog empty() {
        return new ResolvedAuraCatalog(0L, SpellProviderMode.AUTO, SpellResourceMode.INSTRUMENT,
                ProviderStatus.absent("irons_spellbooks"), Map.of());
    }

    public Optional<Entry> get(String id) {
        return Optional.ofNullable(entries.get(id));
    }

    /** Count of entries whose effective action is a spell. */
    public long spellEntryCount() {
        return entries.values().stream().filter(e -> e.resolution().isSpell()).count();
    }
}
