package com.crims.effectiveinstruments.spell;

/**
 * Player-facing performance state, synced to the performing player's client
 * ({@code SpellStatusS2CPacket}) and shown on the instrument overlay / action bar.
 */
public enum SpellStatus {
    /** Not performing a spell aura. */
    IDLE("spell.effectiveinstruments.status.idle"),
    /** Music is active (legacy aura, or a spell session between states). */
    PLAYING("spell.effectiveinstruments.status.playing"),
    /** Warmup in progress before the first cast. */
    PREPARING("spell.effectiveinstruments.status.preparing"),
    /** Warmed up and about to cast. */
    READY("spell.effectiveinstruments.status.ready"),
    /** Waiting for a native cooldown or the EI minimum interval: "Spell ready in …". */
    COOLDOWN("spell.effectiveinstruments.status.cooldown"),
    /** Last attempt found nothing admissible in range. */
    NO_TARGETS("spell.effectiveinstruments.status.no_targets"),
    /** Denied: the reason key explains (broken instrument, mana, disabled, unavailable, ...). */
    DENIED("spell.effectiveinstruments.status.denied");

    private final String translationKey;

    SpellStatus(String translationKey) {
        this.translationKey = translationKey;
    }

    public String translationKey() {
        return translationKey;
    }

    public static SpellStatus byOrdinal(int ordinal) {
        SpellStatus[] v = values();
        return ordinal >= 0 && ordinal < v.length ? v[ordinal] : IDLE;
    }
}
