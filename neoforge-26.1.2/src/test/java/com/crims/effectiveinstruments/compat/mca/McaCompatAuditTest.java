package com.crims.effectiveinstruments.compat.mca;

import com.crims.effectiveinstruments.compat.ars_nouveau.ArsNouveauEventHandler;
import com.crims.effectiveinstruments.compat.doggytalents.DoggyTalentsEventHandler;
import com.crims.effectiveinstruments.compat.easy_npc.EasyNpcEventHandler;
import com.crims.effectiveinstruments.compat.guardvillagers.GuardVillagersEventHandler;
import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsSpellbooksEventHandler;
import com.crims.effectiveinstruments.compat.recruits.RecruitsEventHandler;
import com.crims.effectiveinstruments.compat.touhou_little_maid.TouhouMaidEventHandler;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.event.InstrumentStateHandler;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audit regression tests covering SE-005 (ZombieVillagerEntityMCA exclusion),
 * SE-012 (chore/policy checks), XM-002 (EntityInteractSpecific listener),
 * XM-012 (LivingDeathEvent LOWEST priority), and SE-021 (updated Tier-1 MCA config comment).
 */
class McaCompatAuditTest {

    private static class FakeVillagerMca {}
    private static class FakeZombieVillagerMca {}
    private static class FakeZombieSub extends FakeVillagerMca {}
    private enum FakeChore { NONE, CHOP, FISH }

    @Test
    void mcaVillagerPredicateExcludesZombieVillagers() {
        FakeVillagerMca living = new FakeVillagerMca();
        FakeZombieVillagerMca zombie = new FakeZombieVillagerMca();
        FakeZombieSub zombieSubclass = new FakeZombieSub();

        assertTrue(MCAReflection.isMcaVillagerInstance(FakeVillagerMca.class, FakeZombieVillagerMca.class, living));
        assertFalse(MCAReflection.isMcaVillagerInstance(FakeVillagerMca.class, FakeZombieVillagerMca.class, zombie));
        assertFalse(MCAReflection.isMcaVillagerInstance(FakeVillagerMca.class, FakeZombieSub.class, zombieSubclass));
        assertFalse(MCAReflection.isMcaVillagerInstance(FakeVillagerMca.class, FakeZombieVillagerMca.class, null));
    }

    @Test
    void mcaChoreHelperTreatsOnlyNonNoneAsBusy() {
        assertFalse(MCAReflection.isBusyChoreObject(null));
        assertFalse(MCAReflection.isBusyChoreObject(FakeChore.NONE));
        assertFalse(MCAReflection.isBusyChoreObject("NONE"));
        assertTrue(MCAReflection.isBusyChoreObject(FakeChore.CHOP));
        assertTrue(MCAReflection.isBusyChoreObject(FakeChore.FISH));
    }

    @Test
    void allLivingDeathHandlersRunAtLowestPriority() {
        Class<?>[] handlers = {
                InstrumentStateHandler.class,
                MCAEventHandler.class,
                RecruitsEventHandler.class,
                GuardVillagersEventHandler.class,
                EasyNpcEventHandler.class,
                DoggyTalentsEventHandler.class,
                ArsNouveauEventHandler.class,
                TouhouMaidEventHandler.class,
                IronsSpellbooksEventHandler.class
        };
        for (Class<?> handler : handlers) {
            boolean found = false;
            for (Method m : handler.getDeclaredMethods()) {
                if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == LivingDeathEvent.class) {
                    SubscribeEvent ann = m.getAnnotation(SubscribeEvent.class);
                    assertNotNull(ann, handler.getSimpleName() + "#" + m.getName() + " missing @SubscribeEvent");
                    assertEquals(EventPriority.LOWEST, ann.priority(),
                            handler.getSimpleName() + "#" + m.getName() + " must use EventPriority.LOWEST (XM-012)");
                    found = true;
                }
            }
            assertTrue(found, "Expected LivingDeathEvent handler on " + handler.getSimpleName());
        }
    }

    @Test
    void instrumentStateHandlerHooksBothEntityInteractSpecificAndEntityInteract() throws Exception {
        Method specific = InstrumentStateHandler.class.getDeclaredMethod(
                "onEntityInteractSpecific", PlayerInteractEvent.EntityInteractSpecific.class);
        Method plain = InstrumentStateHandler.class.getDeclaredMethod(
                "onEntityInteract", PlayerInteractEvent.EntityInteract.class);
        assertNotNull(specific.getAnnotation(SubscribeEvent.class));
        assertNotNull(plain.getAnnotation(SubscribeEvent.class));
    }

    @Test
    void mcaConfigCommentReflectsTier1PerformerStatus() {
        String comment = EIServerConfig.SPEC.getLevelComment(java.util.List.of("npcs", "mca"));
        assertNotNull(comment, "[npcs.mca] comment should exist");
        assertFalse(comment.toLowerCase(java.util.Locale.ROOT).contains("target-only"),
                "[npcs.mca] comment must not claim target-only (SE-021): " + comment);
    }
}
