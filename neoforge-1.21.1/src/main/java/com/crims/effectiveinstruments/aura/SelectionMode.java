package com.crims.effectiveinstruments.aura;

/**
 * 1.7.0: what a performer chose for one instrument and tier (handoff §6, §8A).
 * <ul>
 *   <li>{@link #DEFAULT} — "Use instrument default": follows the mapping's default,
 *       including after a pack changes it. An absent (legacy) preference means this.</li>
 *   <li>{@link #OFF} — "Off / Practice": the instrument plays normally, Effective
 *       Instruments originates no aura or spell.</li>
 *   <li>{@link #EXPLICIT} — one specific aura from the instrument's allowed list.</li>
 * </ul>
 */
public enum SelectionMode {
    DEFAULT, OFF, EXPLICIT;

    public static SelectionMode byOrdinal(int ordinal) {
        SelectionMode[] v = values();
        return ordinal >= 0 && ordinal < v.length ? v[ordinal] : DEFAULT;
    }

    public String serializedName() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public static SelectionMode fromSerialized(String s) {
        for (SelectionMode m : values()) if (m.serializedName().equals(s)) return m;
        return DEFAULT;
    }
}
