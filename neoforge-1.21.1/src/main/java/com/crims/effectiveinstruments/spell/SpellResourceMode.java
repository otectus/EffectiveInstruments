package com.crims.effectiveinstruments.spell;

/**
 * What a musical spell cast costs ({@code ironsSpellbooks.resourceMode}).
 */
public enum SpellResourceMode {
    /**
     * EI's existing instrument durability economy only (per note / per mobile pulse).
     * No player mana is charged.
     */
    INSTRUMENT,
    /**
     * Durability as above, plus the spell's native mana cost (after
     * {@code SpellOnCastEvent} modification) deducted once per committed cast from
     * the performing player's own mana. NPC performers are never mana-funded and
     * never drain their owner's mana; they stay instrument-funded in this mode.
     */
    MANA_AND_INSTRUMENT
}
