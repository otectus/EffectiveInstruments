package com.crims.effectiveinstruments.aura;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Production {@link TargetPolicy}: hard exclusions before category profiles,
 * genuine ignore in both polarities, offensive protection of self/owner/pets/allies,
 * teams, PvP and unresolved summon ownership, and deterministic priority + cap.
 */
class TargetPolicyTest {

    private static final Set<EntityCategory> ALL_GATED = EnumSet.of(EntityCategory.OTHER_PLAYER,
            EntityCategory.OTHER_PLAYER_PET, EntityCategory.VILLAGER, EntityCategory.IRON_GOLEM,
            EntityCategory.PASSIVE_MOB, EntityCategory.HOSTILE_MOB);

    private static TargetPolicy.Facts facts(EntityCategory c) {
        return new TargetPolicy.Facts(false, true, false, true, c, false, false, true, true, false, false);
    }

    @Test
    void ignoreMeansNeitherBuffNorAttack() {
        TargetPolicy.Facts ignored = facts(EntityCategory.IGNORED);
        assertFalse(TargetPolicy.decide(ignored, false, ALL_GATED).admitted(), "positive");
        assertFalse(TargetPolicy.decide(ignored, true, ALL_GATED).admitted(), "offensive");
        assertEquals(TargetPolicy.Exclusion.IGNORED, TargetPolicy.decide(ignored, true, ALL_GATED).exclusion());
    }

    @Test
    void offensiveNeverHitsSelfOwnerOrOwnPetsAndAllies() {
        TargetPolicy.Facts self = new TargetPolicy.Facts(true, true, false, true, EntityCategory.MUSICIAN,
                true, false, true, true, false, false);
        assertEquals(TargetPolicy.Exclusion.SELF_PROTECTED, TargetPolicy.decide(self, true, ALL_GATED).exclusion());
        assertTrue(TargetPolicy.decide(self, false, ALL_GATED).admitted());
        // NPC performer: its owner classifies as MUSICIAN; own pets / sibling summons / allied NPCs as OWN_PET.
        assertEquals(TargetPolicy.Exclusion.OWNER_PROTECTED,
                TargetPolicy.decide(facts(EntityCategory.MUSICIAN), true, ALL_GATED).exclusion());
        assertEquals(TargetPolicy.Exclusion.ALLY_PROTECTED,
                TargetPolicy.decide(facts(EntityCategory.OWN_PET), true, ALL_GATED).exclusion());
        // ...and support always reaches them, regardless of the category toggles.
        assertTrue(TargetPolicy.decide(facts(EntityCategory.OWN_PET), false, Set.of()).admitted());
        assertTrue(TargetPolicy.decide(facts(EntityCategory.MUSICIAN), false, Set.of()).admitted());
    }

    @Test
    void pvpOffProtectsPlayersAndTheirPetsFromPlayerSideCasts() {
        TargetPolicy.Facts player = new TargetPolicy.Facts(false, true, false, true, EntityCategory.OTHER_PLAYER,
                true, false, true, false, false, false);
        assertEquals(TargetPolicy.Exclusion.PVP_DISABLED, TargetPolicy.decide(player, true, ALL_GATED).exclusion());
        TargetPolicy.Facts pet = new TargetPolicy.Facts(false, true, false, true, EntityCategory.OTHER_PLAYER_PET,
                false, true, true, false, false, false);
        assertEquals(TargetPolicy.Exclusion.PVP_DISABLED, TargetPolicy.decide(pet, true, ALL_GATED).exclusion());
        // An ownerless NPC performer is not a PvP participant; the player toggle still gates it.
        TargetPolicy.Facts wild = new TargetPolicy.Facts(false, true, false, true, EntityCategory.OTHER_PLAYER,
                true, false, false, false, false, false);
        assertTrue(TargetPolicy.decide(wild, true, ALL_GATED).admitted());
        assertFalse(TargetPolicy.decide(wild, true, EnumSet.of(EntityCategory.HOSTILE_MOB)).admitted());
        // Support never needs PvP.
        assertTrue(TargetPolicy.decide(player, false, ALL_GATED).admitted());
    }

    @Test
    void teammatesWithFriendlyFireOffAndUnresolvedSummonsAreProtected() {
        TargetPolicy.Facts team = new TargetPolicy.Facts(false, true, false, true, EntityCategory.HOSTILE_MOB,
                false, false, true, true, true, false);
        assertEquals(TargetPolicy.Exclusion.TEAM_PROTECTED, TargetPolicy.decide(team, true, ALL_GATED).exclusion());
        TargetPolicy.Facts summon = new TargetPolicy.Facts(false, true, false, true, EntityCategory.HOSTILE_MOB,
                false, false, true, true, false, true);
        assertEquals(TargetPolicy.Exclusion.OWNER_UNRESOLVED, TargetPolicy.decide(summon, true, ALL_GATED).exclusion());
        assertTrue(TargetPolicy.decide(summon, false, ALL_GATED).admitted(), "only offense needs the owner");
    }

    @Test
    void physicalValidityComesFirst() {
        assertEquals(TargetPolicy.Exclusion.DEAD, TargetPolicy.decide(new TargetPolicy.Facts(false, false, false, true,
                EntityCategory.OWN_PET, false, false, true, true, false, false), false, ALL_GATED).exclusion());
        assertEquals(TargetPolicy.Exclusion.SPECTATOR, TargetPolicy.decide(new TargetPolicy.Facts(false, true, true, true,
                EntityCategory.OTHER_PLAYER, true, false, true, true, false, false), false, ALL_GATED).exclusion());
        assertEquals(TargetPolicy.Exclusion.OTHER_DIMENSION, TargetPolicy.decide(new TargetPolicy.Facts(false, true, false,
                false, EntityCategory.HOSTILE_MOB, false, false, true, true, false, false), true, ALL_GATED).exclusion());
    }

    @Test
    void categoryProfileStillApplies() {
        assertFalse(TargetPolicy.decide(facts(EntityCategory.VILLAGER), true, EnumSet.of(EntityCategory.HOSTILE_MOB)).admitted());
        assertEquals(TargetPolicy.Exclusion.CATEGORY_DISABLED,
                TargetPolicy.decide(facts(EntityCategory.VILLAGER), true, EnumSet.of(EntityCategory.HOSTILE_MOB)).exclusion());
        assertTrue(TargetPolicy.decide(facts(EntityCategory.HOSTILE_MOB), true, EnumSet.of(EntityCategory.HOSTILE_MOB)).admitted());
    }

    private record T(String name, EntityCategory cat, double d2, UUID id) {}

    @Test
    void priorityIsCategoryThenDistanceThenUuidAndCapped() {
        UUID low = new UUID(0, 1);
        UUID high = new UUID(0, 2);
        List<T> in = List.of(
                new T("far-hostile", EntityCategory.HOSTILE_MOB, 100, UUID.randomUUID()),
                new T("near-hostile", EntityCategory.HOSTILE_MOB, 4, UUID.randomUUID()),
                new T("villager", EntityCategory.VILLAGER, 50, UUID.randomUUID()),
                new T("tie-b", EntityCategory.PASSIVE_MOB, 9, high),
                new T("tie-a", EntityCategory.PASSIVE_MOB, 9, low));
        List<T> out = TargetPolicy.prioritize(in, T::cat, T::d2, T::id, 4);
        assertEquals(List.of("villager", "tie-a", "tie-b", "near-hostile"), out.stream().map(T::name).toList());
        assertEquals(List.of(), TargetPolicy.prioritize(in, T::cat, T::d2, T::id, 0));
        // Deterministic: same input in another order, same result.
        List<T> shuffled = List.of(in.get(4), in.get(2), in.get(0), in.get(3), in.get(1));
        assertEquals(out, TargetPolicy.prioritize(shuffled, T::cat, T::d2, T::id, 4));
    }
}
