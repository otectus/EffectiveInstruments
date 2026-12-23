package com.crims.effectiveinstruments.spell;

/**
 * Bounded counts of EI-owned native spell state for one performer (diagnostics).
 */
public record FieldStats(int families, int entities) {
    public static final FieldStats NONE = new FieldStats(0, 0);
}
