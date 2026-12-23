package com.crims.effectiveinstruments.performer;

import com.crims.effectiveinstruments.config.EIServerConfig;
import net.minecraftforge.common.ForgeConfigSpec;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;

/**
 * 1.7.0: the one place the {@code [npcs]} policy is enforced (handoff §5.4). Every
 * per-adapter toggle is read here, keyed by the adapter's package segment under
 * {@code compat/} (which equals its config section name). Reading through this class
 * also makes every toggle safe before the SERVER config is loaded (spec defaults).
 *
 * <p>Precedence: {@code npcs.enabled} → the adapter's {@code enabled} → (for
 * performing) {@code npcs.allowPerformers} → the adapter's performer switch.
 * {@code npcs.ars_nouveau.allowFamiliars} is a reserved key and has no effect; it is
 * reported as such by {@code /effectiveinstruments npcs adapters}.
 */
public final class NpcPolicy {

    private record Toggles(@Nullable ForgeConfigSpec.BooleanValue enabled,
                           @Nullable ForgeConfigSpec.BooleanValue performers,
                           @Nullable ForgeConfigSpec.BooleanValue offensive) {}

    private static final Map<String, Toggles> ADAPTERS = Map.of(
            "recruits", new Toggles(EIServerConfig.NPCS_RECRUITS_ENABLED, EIServerConfig.NPCS_RECRUITS_ALLOW_PERFORMERS,
                    EIServerConfig.NPCS_RECRUITS_ALLOW_OFFENSIVE_AURAS),
            "guardvillagers", new Toggles(EIServerConfig.NPCS_GUARDVILLAGERS_ENABLED,
                    EIServerConfig.NPCS_GUARDVILLAGERS_ALLOW_PERFORMERS, null),
            "easy_npc", new Toggles(EIServerConfig.NPCS_EASY_NPC_ENABLED, EIServerConfig.NPCS_EASY_NPC_ALLOW_PERFORMERS, null),
            "doggytalents", new Toggles(EIServerConfig.NPCS_DOGGYTALENTS_ENABLED,
                    EIServerConfig.NPCS_DOGGYTALENTS_ALLOW_PERFORMERS, null),
            "irons_spellbooks", new Toggles(EIServerConfig.NPCS_IRONS_SPELLBOOKS_ENABLED,
                    EIServerConfig.NPCS_IRONS_SPELLBOOKS_ALLOW_PERFORMERS, null),
            "ars_nouveau", new Toggles(EIServerConfig.NPCS_ARS_NOUVEAU_ENABLED,
                    EIServerConfig.NPCS_ARS_NOUVEAU_ALLOW_STARBUNCLE, null),
            "touhou_little_maid", new Toggles(EIServerConfig.NPCS_TOUHOU_LITTLE_MAID_ENABLED,
                    EIServerConfig.NPCS_TOUHOU_LITTLE_MAID_ALLOW_PERFORMERS,
                    EIServerConfig.NPCS_TOUHOU_LITTLE_MAID_ALLOW_OFFENSIVE_AURAS),
            "mca", new Toggles(EIServerConfig.NPCS_MCA_ENABLED, null, null));

    /** Config keys that exist but are reserved (diagnostics). */
    public static final List<String> RESERVED_KEYS = List.of("npcs.ars_nouveau.allowFamiliars");

    public static boolean frameworkEnabled() {
        return EIServerConfig.safe(EIServerConfig.NPCS_ENABLED, Boolean.TRUE);
    }

    public static boolean performersAllowed() {
        return frameworkEnabled() && EIServerConfig.safe(EIServerConfig.NPCS_ALLOW_PERFORMERS, Boolean.TRUE);
    }

    /** {@code npcs.allowTargets}: when false, adapter-recognised NPCs never receive aura effects. */
    public static boolean targetsAllowed() {
        return !frameworkEnabled() || EIServerConfig.safe(EIServerConfig.NPCS_ALLOW_TARGETS, Boolean.TRUE);
    }

    public static boolean respectScoreboardTeams() {
        return EIServerConfig.safe(EIServerConfig.NPCS_RESPECT_SCOREBOARD_TEAMS, Boolean.TRUE);
    }

    public static boolean adapterEnabled(String adapter) {
        if (!frameworkEnabled()) return false;
        Toggles t = ADAPTERS.get(adapter);
        return t == null || t.enabled() == null || EIServerConfig.safe(t.enabled(), Boolean.TRUE);
    }

    public static boolean adapterPerformersAllowed(String adapter) {
        if (!performersAllowed() || !adapterEnabled(adapter)) return false;
        Toggles t = ADAPTERS.get(adapter);
        return t == null || t.performers() == null || EIServerConfig.safe(t.performers(), Boolean.TRUE);
    }

    public static boolean adapterOffensiveAllowed(String adapter) {
        Toggles t = ADAPTERS.get(adapter);
        return t == null || t.offensive() == null || EIServerConfig.safe(t.offensive(), Boolean.TRUE);
    }

    public static boolean mcaRespectRelationships() {
        return EIServerConfig.safe(EIServerConfig.NPCS_MCA_RESPECT_RELATIONSHIPS, Boolean.TRUE);
    }

    public static boolean recruitsRespectFaction() {
        return EIServerConfig.safe(EIServerConfig.NPCS_RECRUITS_RESPECT_FACTION, Boolean.TRUE);
    }

    public static boolean dogRequireSittingOrDocile() {
        return EIServerConfig.safe(EIServerConfig.NPCS_DOGGYTALENTS_REQUIRE_SITTING_OR_DOCILE, Boolean.TRUE);
    }

    public static boolean pehkuiRespectScale() {
        return EIServerConfig.safe(EIServerConfig.NPCS_PEHKUI_RESPECT_SCALE_FOR_RADIUS, Boolean.TRUE);
    }

    /** Adapter key of a compat class ({@code compat.<adapter>.…}), or {@code null}. */
    @Nullable
    public static String adapterOf(Class<?> type) {
        String pkg = type.getPackageName();
        String marker = ".compat.";
        int i = pkg.indexOf(marker);
        if (i < 0) return null;
        String rest = pkg.substring(i + marker.length());
        int dot = rest.indexOf('.');
        return dot < 0 ? rest : rest.substring(0, dot);
    }

    /** Whether a provider object from {@code compat/<adapter>/} is currently allowed to answer. */
    public static boolean providerEnabled(Object provider) {
        String adapter = adapterOf(provider.getClass());
        return adapter == null || adapterEnabled(adapter);
    }

    private NpcPolicy() {}
}
