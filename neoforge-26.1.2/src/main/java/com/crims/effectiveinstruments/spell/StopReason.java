package com.crims.effectiveinstruments.spell;

/**
 * Why a performance session ended. Every value removes the performer's EI-owned
 * native fields; native status effects already applied always expire naturally.
 */
public enum StopReason {
    CLOSED,
    SILENCE,
    BROKEN,
    DEATH,
    LOGOUT,
    DIMENSION_CHANGE,
    REMOVED,
    RELOAD,
    AURA_CHANGED,
    TIER_SUPPRESSED,
    SERVER_STOPPING,
    VETO,
    FAULT,
    REPLACED,
    /** 1.7.0: the aura master switch ({@code general.enabled}) was turned off. */
    DISABLED
}
