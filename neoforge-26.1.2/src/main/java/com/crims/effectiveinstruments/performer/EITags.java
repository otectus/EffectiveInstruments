package com.crims.effectiveinstruments.performer;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

import java.util.HashMap;
import java.util.Map;

/**
 * Centralized tag keys consumed by {@link TargetClassifier} (Phase 1) and the
 * {@code PerformerRegistry} performer-veto path. Tag JSON files live under
 * {@code data/effective_instruments/tags/entity_types/}; Phase 1 ships empty
 * defaults so modpack authors can extend without conflict.
 *
 * <p>Per spec §7 — these tags are the primary extensibility surface for
 * modpack authors who want to wire NPC compat without writing Java.
 */
public final class EITags {

    private EITags() {}

    /** Documented namespace — where the empty defaults ship and where datapacks add entries. */
    public static final String TAG_NAMESPACE = "effective_instruments";

    /** Documented key → the same path under the mod id ({@code effectiveinstruments:<path>}). */
    private static final Map<TagKey<EntityType<?>>, TagKey<EntityType<?>>> ALIASES = new HashMap<>();

    /** Force {@link com.crims.effectiveinstruments.aura.EntityCategory#OWN_PET} regardless of owner/team/faction. */
    public static final TagKey<EntityType<?>> ALWAYS_BUFF =
            entityTag("always_buff");

    /** Force {@link com.crims.effectiveinstruments.aura.EntityCategory#HOSTILE_MOB}. */
    public static final TagKey<EntityType<?>> ALWAYS_DEBUFF =
            entityTag("always_debuff");

    /** Skip target entirely — no aura applied regardless of polarity. */
    public static final TagKey<EntityType<?>> IGNORE =
            entityTag("ignore");

    /** Lift a Tier-3 entity into Tier-1 performer eligibility (assumes mainhand instrument detection). */
    public static final TagKey<EntityType<?>> FORCE_PERFORMER =
            entityTag("force_performer");

    /** Veto performer status even if a Tier-1 adapter matches. */
    public static final TagKey<EntityType<?>> NEVER_PERFORMER =
            entityTag("never_performer");

    /** Use VILLAGER bucket + the positive-targeting {@code includeVillagers} flag. */
    public static final TagKey<EntityType<?>> TREAT_AS_VILLAGER =
            entityTag("treat_as_villager");

    /** Use IRON_GOLEM bucket. */
    public static final TagKey<EntityType<?>> TREAT_AS_IRON_GOLEM =
            entityTag("treat_as_iron_golem");

    /** When this entity is a performer, treat its owner player as the aura source for cooldown sharing. */
    public static final TagKey<EntityType<?>> PLAYER_PROXY_OWNER =
            entityTag("player_proxy_owner");

    /** 1.7.0: opt-in hostile musicians (requires {@code npcs.enemyBards = true}). */
    public static final TagKey<EntityType<?>> ENEMY_BARD =
            entityTag("enemy_bard");

    /**
     * True if {@code type} is in {@code tag} or in its mod-id alias. Until 1.7.0 the
     * keys were created under the mod id ({@code effectiveinstruments:}) while the
     * documentation and the shipped defaults used {@code effective_instruments:},
     * so datapacks written to the documented path were silently ignored. Both
     * namespaces are honored so neither kind of existing datapack breaks.
     */
    public static boolean is(EntityType<?> type, TagKey<EntityType<?>> tag) {
        var holder = type.builtInRegistryHolder();
        if (holder.is(tag)) return true;
        TagKey<EntityType<?>> alias = ALIASES.get(tag);
        return alias != null && holder.is(alias);
    }

    private static TagKey<EntityType<?>> entityTag(String path) {
        TagKey<EntityType<?>> key = TagKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(TAG_NAMESPACE, path));
        ALIASES.put(key, TagKey.create(Registries.ENTITY_TYPE,
                Identifier.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, path)));
        return key;
    }
}
