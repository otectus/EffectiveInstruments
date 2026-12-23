package com.crims.effectiveinstruments.spell;

import javax.annotation.Nullable;

/**
 * Snapshot of a spell provider's health, shown by diagnostics and synced to clients.
 *
 * @param providerId      provider id ({@code irons_spellbooks})
 * @param installed       the provider's mod is loaded
 * @param available       compatible version, hooks applied, adapters resolved
 * @param version         installed mod version string, or {@code null}
 * @param reasonKey       translation key for the unavailability reason (or {@code null})
 * @param detail          operator-facing detail (bounded), e.g. the failing hook
 */
public record ProviderStatus(
        String providerId,
        boolean installed,
        boolean available,
        @Nullable String version,
        @Nullable String reasonKey,
        String detail
) {
    public static ProviderStatus absent(String providerId) {
        return new ProviderStatus(providerId, false, false, null,
                "spell.effectiveinstruments.provider.absent", "mod not installed");
    }
}
