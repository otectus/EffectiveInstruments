package com.crims.effectiveinstruments.spell;

/**
 * Structured result of one attempted musical cast, reported to the scheduler and UI.
 */
public enum CastOutcome {
    /** The native spell was performed once. */
    CAST(true, "spell.effectiveinstruments.outcome.cast"),
    /** A native or EI cooldown / minimum interval is still running. */
    COOLDOWN(false, "spell.effectiveinstruments.outcome.cooldown"),
    /** Nothing admissible in range (or no valid ground for a placed field). */
    NO_TARGET(false, "spell.effectiveinstruments.outcome.no_target"),
    /** MANA_AND_INSTRUMENT mode and the performer cannot pay the native mana cost. */
    INSUFFICIENT_MANA(false, "spell.effectiveinstruments.outcome.insufficient_mana"),
    /** A pre-cast event listener (native SpellPreCastEvent or EI PerformanceSpellCastEvent) vetoed it. */
    CANCELLED(false, "spell.effectiveinstruments.outcome.cancelled"),
    /** Native casting restriction (adventure mode, unlearned spell, ...) refused it. */
    DENIED(false, "spell.effectiveinstruments.outcome.denied"),
    /** The performer is already casting an ordinary spell; retried later, never interrupted. */
    DEFERRED(false, "spell.effectiveinstruments.outcome.deferred"),
    /** Provider or spell unavailable / disabled. */
    UNAVAILABLE(false, "spell.effectiveinstruments.outcome.unavailable"),
    /** The native call threw after the commit reservation; the session was stopped. */
    FAULT(true, "spell.effectiveinstruments.outcome.fault");

    private final boolean committed;
    private final String translationKey;

    CastOutcome(boolean committed, String translationKey) {
        this.committed = committed;
        this.translationKey = translationKey;
    }

    /** True when the commit reservation (EI interval + cooldown lock) was consumed. */
    public boolean committed() {
        return committed;
    }

    public String translationKey() {
        return translationKey;
    }
}
