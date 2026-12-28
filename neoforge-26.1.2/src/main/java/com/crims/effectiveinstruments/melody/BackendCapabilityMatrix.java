package com.crims.effectiveinstruments.melody;

import com.crims.effectiveinstruments.compat.genshin.GenshinInstrumentsCompat;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesCompat;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesFreePlay;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 1.8.0: authoritative runtime capability matrix across supported instrument
 * backends and performance paths. Imports no optional mod classes.
 */
public final class BackendCapabilityMatrix {

    public enum PathKind {
        STATIONARY_MANUAL_GI("stationary.genshin_manual"),
        MOBILE_MANUAL_IM("mobile.im_freeplay"),
        MOBILE_AUTOPLAY_IM("mobile.im_autoplay"),
        NPC_SYNTHETIC_GOAL("npc.synthetic_goal"),
        API_VERIFIED_NOTE("api.verified_note"),
        API_LEGACY_ACTIVITY("api.legacy_activity");

        private final String id;

        PathKind(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }
    }

    public static NoteIdentityCapability capabilityOf(PathKind kind) {
        return switch (kind) {
            case STATIONARY_MANUAL_GI -> GenshinInstrumentsCompat.isAvailable()
                    ? NoteIdentityCapability.NOTE_IDENTITY_VERIFIED
                    : NoteIdentityCapability.UNAVAILABLE;
            case MOBILE_MANUAL_IM -> {
                if (!ImmersiveMelodiesCompat.isAvailable()) yield NoteIdentityCapability.UNAVAILABLE;
                yield ImmersiveMelodiesFreePlay.hookApplied()
                        ? NoteIdentityCapability.NOTE_IDENTITY_VERIFIED
                        : NoteIdentityCapability.ACTIVITY_ONLY;
            }
            case MOBILE_AUTOPLAY_IM -> ImmersiveMelodiesCompat.isAvailable()
                    ? NoteIdentityCapability.ACTIVITY_ONLY
                    : NoteIdentityCapability.UNAVAILABLE;
            case NPC_SYNTHETIC_GOAL, API_LEGACY_ACTIVITY -> NoteIdentityCapability.ACTIVITY_ONLY;
            case API_VERIFIED_NOTE -> NoteIdentityCapability.NOTE_IDENTITY_VERIFIED;
        };
    }

    /** Ordered snapshot of every path's capability for diagnostics and status commands. */
    public static Map<String, NoteIdentityCapability> snapshot() {
        Map<String, NoteIdentityCapability> out = new LinkedHashMap<>();
        for (PathKind k : PathKind.values()) {
            out.put(k.id(), capabilityOf(k));
        }
        return out;
    }

    /** Compact single-line summary for {@code /effectiveinstruments diagnose} and {@code data}. */
    public static String summaryLine() {
        return "stationary_gi=" + capabilityOf(PathKind.STATIONARY_MANUAL_GI)
                + " (" + GenshinInstrumentsCompat.adapterLabel() + ")"
                + " | im_manual=" + capabilityOf(PathKind.MOBILE_MANUAL_IM)
                + " | im_autoplay=" + capabilityOf(PathKind.MOBILE_AUTOPLAY_IM)
                + " | npc_goal=" + capabilityOf(PathKind.NPC_SYNTHETIC_GOAL)
                + " | api_verified=" + capabilityOf(PathKind.API_VERIFIED_NOTE);
    }

    private BackendCapabilityMatrix() {}
}
