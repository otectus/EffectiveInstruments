package com.crims.effectiveinstruments.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NpcInteractionGuardTest {

    public record StubRestraintView(boolean restrained) {}

    public static final class StubCrimeApi {
        static boolean restrainedFlag;
        static boolean custodyFlag;
        static boolean detentionFlag;

        public static Optional<StubRestraintView> restraints(MinecraftServer server, UUID id) {
            return Optional.of(new StubRestraintView(restrainedFlag));
        }

        public static Optional<Object> custody(MinecraftServer server, UUID id) {
            return custodyFlag ? Optional.of("held") : Optional.empty();
        }

        public static Optional<Object> detention(MinecraftServer server, UUID id) {
            return detentionFlag ? Optional.of("detained") : Optional.empty();
        }
    }

    public static final class StubActivitiesApi {
        static boolean inActivityFlag;

        public static boolean isEntityInActivity(UUID id) {
            return inActivityFlag;
        }
    }

    @Test
    void detectsRestraintCustodyDetentionAndActiveActivityViaReflection() throws Exception {
        Method restraints = StubCrimeApi.class.getMethod("restraints", MinecraftServer.class, UUID.class);
        Method restrained = StubRestraintView.class.getMethod("restrained");
        Method custody = StubCrimeApi.class.getMethod("custody", MinecraftServer.class, UUID.class);
        Method detention = StubCrimeApi.class.getMethod("detention", MinecraftServer.class, UUID.class);
        Method inActivity = StubActivitiesApi.class.getMethod("isEntityInActivity", UUID.class);

        UUID id = UUID.randomUUID();
        StubCrimeApi.restrainedFlag = false;
        StubCrimeApi.custodyFlag = false;
        StubCrimeApi.detentionFlag = false;
        StubActivitiesApi.inActivityFlag = false;

        assertFalse(NpcInteractionGuard.checkCrimeRestrained(null, id, restraints, restrained, custody, detention));
        assertFalse(NpcInteractionGuard.checkInActivity(id, inActivity, null, null, null));

        StubCrimeApi.restrainedFlag = true;
        assertTrue(NpcInteractionGuard.checkCrimeRestrained(null, id, restraints, restrained, custody, detention));

        StubCrimeApi.restrainedFlag = false;
        StubCrimeApi.custodyFlag = true;
        assertTrue(NpcInteractionGuard.checkCrimeRestrained(null, id, restraints, restrained, custody, detention));

        StubCrimeApi.custodyFlag = false;
        StubCrimeApi.detentionFlag = true;
        assertTrue(NpcInteractionGuard.checkCrimeRestrained(null, id, restraints, restrained, custody, detention));

        StubActivitiesApi.inActivityFlag = true;
        assertTrue(NpcInteractionGuard.checkInActivity(id, inActivity, null, null, null));
    }

    @Test
    void detectsSharedPersistentDataDetainedAndActivityMarkers() {
        assertFalse(NpcInteractionGuard.hasSharedMarker(null));
        assertFalse(NpcInteractionGuard.hasSharedMarker(new CompoundTag()));

        CompoundTag detained = new CompoundTag();
        detained.putBoolean(NpcInteractionGuard.CRIME_DETAINED_TAG, true);
        assertTrue(NpcInteractionGuard.hasSharedMarker(detained));

        CompoundTag inActivity = new CompoundTag();
        inActivity.putBoolean(NpcInteractionGuard.ACTIVITIES_ACTIVE_TAG, true);
        assertTrue(NpcInteractionGuard.hasSharedMarker(inActivity));

        CompoundTag cleared = new CompoundTag();
        cleared.putBoolean(NpcInteractionGuard.CRIME_DETAINED_TAG, false);
        cleared.putBoolean(NpcInteractionGuard.ACTIVITIES_ACTIVE_TAG, false);
        assertFalse(NpcInteractionGuard.hasSharedMarker(cleared));
    }

    @Test
    void failsOpenSafelyWhenOptionalModsAreAbsent() {
        UUID id = UUID.randomUUID();
        assertFalse(NpcInteractionGuard.isRestrainedOrDetained(null, id));
        assertFalse(NpcInteractionGuard.isEntityInActivity(id));
        assertFalse(NpcInteractionGuard.hasSharedBusyOrDetainedMarker(null));
    }
}
