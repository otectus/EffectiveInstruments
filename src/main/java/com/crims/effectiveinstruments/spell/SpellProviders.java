package com.crims.effectiveinstruments.spell;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * Holder for the (at most one) registered spell provider. Compat bootstraps
 * register here at common setup; common code only ever asks for the interface.
 */
public final class SpellProviders {

    @Nullable
    private static volatile SpellProvider provider;
    @Nullable
    private static volatile ProviderStatus lastKnownStatus;

    /** Register the provider implementation. Idempotent for the same instance. */
    public static synchronized void register(SpellProvider p) {
        provider = p;
    }

    /**
     * Record why no provider could be registered (unsupported version, hooks not
     * applied, ...) so diagnostics can show it even though there is no provider.
     */
    public static synchronized void recordUnavailable(ProviderStatus status) {
        lastKnownStatus = status;
    }

    /** The registered provider, even if currently unavailable. */
    public static Optional<SpellProvider> registered() {
        return Optional.ofNullable(provider);
    }

    /** The registered provider only when it reports itself available. */
    public static Optional<SpellProvider> available() {
        SpellProvider p = provider;
        if (p == null) return Optional.empty();
        return p.status().available() ? Optional.of(p) : Optional.empty();
    }

    /** Status for diagnostics/sync: the provider's own, the recorded failure, or "absent". */
    public static ProviderStatus status() {
        SpellProvider p = provider;
        if (p != null) return p.status();
        ProviderStatus recorded = lastKnownStatus;
        return recorded != null ? recorded : ProviderStatus.absent("irons_spellbooks");
    }

    /** Test-only reset. */
    public static synchronized void resetForTests() {
        provider = null;
        lastKnownStatus = null;
    }

    private SpellProviders() {}
}
