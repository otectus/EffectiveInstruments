package com.crims.effectiveinstruments.gametest;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;

import static com.crims.effectiveinstruments.gametest.GameTestSupport.player;

/**
 * Legacy GI 5.1 NeoForge-EventBus GameTests. Uses pure reflection (zero Architectury or GI 5.2
 * functional-interface links) so it runs only against {@code -PdevRuntimeGenshinLegacy=true}.
 */
final class Genshin51LegacyGameTests {

    private static final ResourceLocation HORN = ResourceLocation.fromNamespaceAndPath("genshinstrument", "nightwind_horn");

    static List<TestFunction> tests() {
        return List.of(
                GameTestSupport.test("gi51", "legacy_tap_and_held_release_contract", 40,
                        Genshin51LegacyGameTests::legacyContract),
                GameTestSupport.test("gi51", "legacy_melodic_pattern_and_release_immunity", 40,
                        Genshin51LegacyGameTests::legacyMelodicPattern)
        );
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void legacyContract(GameTestHelper h) {
        try {
            ClassLoader cl = Genshin51LegacyGameTests.class.getClassLoader();
            Class<? extends Event> noteCls = (Class<? extends Event>) Class.forName(
                    "com.cstav.genshinstrument.event.NoteSoundPlayedEvent", true, cl);
            Class<? extends Event> heldCls = (Class<? extends Event>) Class.forName(
                    "com.cstav.genshinstrument.event.HeldNoteSoundPlayedEvent", true, cl);
            Class<? extends Event> openCls = (Class<? extends Event>) Class.forName(
                    "com.cstav.genshinstrument.event.InstrumentOpenStateChangedEvent", true, cl);
            Class<?> openProviderCls = Class.forName(
                    "com.cstav.genshinstrument.attachment.instrumentopen.InstrumentOpenProvider", true, cl);
            Class<?> noteSoundCls = Class.forName("com.cstav.genshinstrument.sound.NoteSound", true, cl);
            Class<?> heldNoteCls = Class.forName("com.cstav.genshinstrument.sound.held.HeldNoteSound", true, cl);
            Class<?> metaCls = Class.forName("com.cstav.genshinstrument.networking.packet.instrument.NoteSoundMetadata", true, cl);
            Class<?> phaseCls = Class.forName("com.cstav.genshinstrument.networking.packet.instrument.util.HeldSoundPhase", true, cl);
            Class<?> iidCls = Class.forName("com.cstav.genshinstrument.sound.held.InitiatorID", true, cl);

            Method setOpenHand = openProviderCls.getMethod("setOpen", Player.class, InteractionHand.class);
            Method setClosed = openProviderCls.getMethod("setClosed", Player.class);

            ServerPlayer p = player(h, "gi51-leg", 0, 0);
            Item hornItem = BuiltInRegistries.ITEM.getOptional(HORN).orElse(null);
            h.assertTrue(hornItem != null && hornItem != Items.AIR, "missing horn");
            ItemStack horn = new ItemStack(hornItem);
            InstrumentDurability.set(horn, 3);
            p.setItemInHand(InteractionHand.MAIN_HAND, horn);

            Constructor<?> openCtor = openCls.getConstructor(boolean.class, Player.class, Optional.class, Optional.class);
            setOpenHand.invoke(null, p, InteractionHand.MAIN_HAND);
            NeoForge.EVENT_BUS.post((Event) openCtor.newInstance(true, p, Optional.empty(), Optional.of(InteractionHand.MAIN_HAND)));

            Object noteSound = noteSoundCls.getConstructor(int.class, ResourceLocation.class).newInstance(0, HORN);
            Object meta = metaCls.getConstructor(BlockPos.class, int.class, int.class, ResourceLocation.class, Optional.class)
                    .newInstance(p.blockPosition(), 0, 100, HORN, Optional.empty());
            Object heldNote = heldNoteCls.getConstructor(ResourceLocation.class, int.class, noteSoundCls, noteSoundCls, noteSoundCls,
                            float.class, float.class, float.class, float.class, float.class, float.class)
                    .newInstance(HORN, 0, noteSound, noteSound, noteSound, 1.0f, 0.1f, 0.1f, 0.1f, 0.1f, 1.0f);
            Object iid = iidCls.getMethod("fromEntity", Entity.class).invoke(null, p);
            Object phaseAttack = Enum.valueOf((Class) phaseCls, "ATTACK");
            Object phaseRelease = Enum.valueOf((Class) phaseCls, "RELEASE");

            long now = h.getLevel().getGameTime();
            Event tapEvent = (Event) noteCls.getConstructor(Entity.class, noteSoundCls, metaCls).newInstance(p, noteSound, meta);
            NeoForge.EVENT_BUS.post(tapEvent);
            h.assertFalse(tapEvent instanceof ICancellableEvent c && c.isCanceled(), "non-broken tap should not cancel");
            h.assertTrue(InstrumentDurability.getCurrent(horn) == 2, "tap must charge 1 durability");
            h.assertTrue(AuraManager.getState(p.getUUID()).notesInWindow(now) == 1, "tap must record 1 note");

            Constructor<?> heldCtor = heldCls.getConstructor(Entity.class, heldNoteCls, metaCls, phaseCls, iidCls);
            Event attackOk = (Event) heldCtor.newInstance(p, heldNote, meta, phaseAttack, iid);
            NeoForge.EVENT_BUS.post(attackOk);
            h.assertFalse(attackOk instanceof ICancellableEvent c && c.isCanceled(), "non-breaking attack should pass");
            h.assertTrue(InstrumentDurability.getCurrent(horn) == 1, "attack must charge 1 durability");
            h.assertTrue(AuraManager.getState(p.getUUID()).notesInWindow(now) == 2, "attack must record 1 note");

            Event releaseOk = (Event) heldCtor.newInstance(p, heldNote, meta, phaseRelease, iid);
            NeoForge.EVENT_BUS.post(releaseOk);
            h.assertFalse(releaseOk instanceof ICancellableEvent c && c.isCanceled(), "RELEASE must not cancel");
            h.assertTrue(InstrumentDurability.getCurrent(horn) == 1, "RELEASE must not wear");
            h.assertTrue(AuraManager.getState(p.getUUID()).notesInWindow(now) == 2, "RELEASE must not increment note count");

            Event attackBreak = (Event) heldCtor.newInstance(p, heldNote, meta, phaseAttack, iid);
            NeoForge.EVENT_BUS.post(attackBreak);
            h.assertFalse(attackBreak instanceof ICancellableEvent c && c.isCanceled(), "attack breaking horn must still pass");
            h.assertTrue(InstrumentDurability.isBroken(horn), "horn should now be broken");
            h.assertFalse(AuraManager.isActive(p.getUUID(), now), "breaking attack should close active aura");

            Event releaseAfterBreak = (Event) heldCtor.newInstance(p, heldNote, meta, phaseRelease, iid);
            NeoForge.EVENT_BUS.post(releaseAfterBreak);
            h.assertFalse(releaseAfterBreak instanceof ICancellableEvent c && c.isCanceled(), "RELEASE must NEVER cancel even when broken");
            h.assertFalse(AuraManager.isActive(p.getUUID(), now), "RELEASE must not re-activate aura");

            Event brokenTap = (Event) noteCls.getConstructor(Entity.class, noteSoundCls, metaCls).newInstance(p, noteSound, meta);
            NeoForge.EVENT_BUS.post(brokenTap);
            h.assertTrue(!(brokenTap instanceof ICancellableEvent c) || c.isCanceled(), "broken note check");
            h.assertTrue(AuraManager.getState(p.getUUID()).notesInWindow(now) == 0, "broken note must not increment count");

            setClosed.invoke(null, p);
            NeoForge.EVENT_BUS.post((Event) openCtor.newInstance(false, p, Optional.empty(), Optional.of(InteractionHand.MAIN_HAND)));
            GameTestSupport.logout(p);
            h.succeed();
        } catch (ReflectiveOperationException t) {
            throw new AssertionError("GI 5.1 legacy reflection test failed", t);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void legacyMelodicPattern(GameTestHelper h) {
        ServerPlayer p = player(h, "gi51-melodic", 0, 0);
        Runnable cleanup = () -> {
            AuraManager.onInstrumentClose(p);
            try {
                com.crims.effectiveinstruments.data.WorldMappingOverrides.put(
                        com.crims.effectiveinstruments.aura.BuffTier.STATIONARY, HORN.toString(), null, "cleanup");
            } catch (java.io.IOException ignored) {}
            com.crims.effectiveinstruments.aura.AuraRegistry.rebuild(
                    com.crims.effectiveinstruments.aura.AuraRegistry.ChangeReason.RELOAD);
            GameTestSupport.logout(p);
        };
        try {
            com.google.gson.JsonObject hornRow = new com.google.gson.JsonObject();
            hornRow.addProperty("default", "moonlit_passage");
            com.google.gson.JsonArray allowed = new com.google.gson.JsonArray();
            allowed.add("moonlit_passage");
            hornRow.add("allowed", allowed);
            hornRow.addProperty("activationPolicy", "SELECTED_PATTERN");
            com.google.gson.JsonObject pats = new com.google.gson.JsonObject();
            com.google.gson.JsonArray seq = new com.google.gson.JsonArray();
            seq.add("L1"); seq.add("H1");
            pats.add("moonlit_passage", seq);
            hornRow.add("patterns", pats);
            com.crims.effectiveinstruments.data.WorldMappingOverrides.put(
                    com.crims.effectiveinstruments.aura.BuffTier.STATIONARY, HORN.toString(), hornRow, "gametest");
            com.crims.effectiveinstruments.aura.AuraRegistry.rebuild(
                    com.crims.effectiveinstruments.aura.AuraRegistry.ChangeReason.RELOAD);

            ClassLoader cl = Genshin51LegacyGameTests.class.getClassLoader();
            Class<? extends Event> heldCls = (Class<? extends Event>) Class.forName(
                    "com.cstav.genshinstrument.event.HeldNoteSoundPlayedEvent", true, cl);
            Class<? extends Event> openCls = (Class<? extends Event>) Class.forName(
                    "com.cstav.genshinstrument.event.InstrumentOpenStateChangedEvent", true, cl);
            Class<?> openProviderCls = Class.forName(
                    "com.cstav.genshinstrument.attachment.instrumentopen.InstrumentOpenProvider", true, cl);
            Class<?> noteSoundCls = Class.forName("com.cstav.genshinstrument.sound.NoteSound", true, cl);
            Class<?> heldNoteCls = Class.forName("com.cstav.genshinstrument.sound.held.HeldNoteSound", true, cl);
            Class<?> metaCls = Class.forName("com.cstav.genshinstrument.networking.packet.instrument.NoteSoundMetadata", true, cl);
            Class<?> phaseCls = Class.forName("com.cstav.genshinstrument.networking.packet.instrument.util.HeldSoundPhase", true, cl);
            Class<?> iidCls = Class.forName("com.cstav.genshinstrument.sound.held.InitiatorID", true, cl);

            Item hornItem = BuiltInRegistries.ITEM.getOptional(HORN).orElse(null);
            h.assertTrue(hornItem != null && hornItem != Items.AIR, "missing horn");
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(hornItem));

            Constructor<?> openCtor = openCls.getConstructor(boolean.class, Player.class, Optional.class, Optional.class);
            openProviderCls.getMethod("setOpen", Player.class, InteractionHand.class).invoke(null, p, InteractionHand.MAIN_HAND);
            NeoForge.EVENT_BUS.post((Event) openCtor.newInstance(true, p, Optional.empty(), Optional.of(InteractionHand.MAIN_HAND)));

            Object s0 = noteSoundCls.getConstructor(int.class, ResourceLocation.class).newInstance(0, HORN);
            Object s7 = noteSoundCls.getConstructor(int.class, ResourceLocation.class).newInstance(7, HORN);
            Object meta = metaCls.getConstructor(BlockPos.class, int.class, int.class, ResourceLocation.class, Optional.class)
                    .newInstance(p.blockPosition(), 0, 100, HORN, Optional.empty());
            Constructor<?> heldNoteCtor = heldNoteCls.getConstructor(ResourceLocation.class, int.class, noteSoundCls, noteSoundCls, noteSoundCls,
                    float.class, float.class, float.class, float.class, float.class, float.class);
            Object held0 = heldNoteCtor.newInstance(HORN, 0, s0, s0, s0, 1.0f, 0.1f, 0.1f, 0.1f, 0.1f, 1.0f);
            Object held7 = heldNoteCtor.newInstance(HORN, 7, s7, s7, s7, 1.0f, 0.1f, 0.1f, 0.1f, 0.1f, 1.0f);
            Object iid = iidCls.getMethod("fromEntity", Entity.class).invoke(null, p);
            Object phaseAttack = Enum.valueOf((Class) phaseCls, "ATTACK");
            Object phaseRelease = Enum.valueOf((Class) phaseCls, "RELEASE");
            Constructor<?> heldCtor = heldCls.getConstructor(Entity.class, heldNoteCls, metaCls, phaseCls, iidCls);

            GameTestSupport.runTickSteps(h, cleanup,
                    () -> {
                        try {
                            NeoForge.EVENT_BUS.post((Event) heldCtor.newInstance(p, held0, meta, phaseAttack, iid));
                            AuraManager.PlayerAuraState st = AuraManager.getState(p.getUUID());
                            long now = h.getLevel().getGameTime();
                            h.assertTrue(st != null && st.patternMatchedCount(now) == 1 && st.getActiveAuraId() == null,
                                    "GI 5.1 legacy ATTACK L1 should reach 1/2");
                            NeoForge.EVENT_BUS.post((Event) heldCtor.newInstance(p, held7, meta, phaseRelease, iid));
                            h.assertTrue(st.patternMatchedCount(now) == 1 && st.getActiveAuraId() == null,
                                    "GI 5.1 legacy RELEASE H1 must not advance pattern");
                        } catch (Exception ex) {
                            throw new AssertionError(ex);
                        }
                    },
                    () -> {
                        try {
                            NeoForge.EVENT_BUS.post((Event) heldCtor.newInstance(p, held7, meta, phaseAttack, iid));
                            h.assertTrue("moonlit_passage".equals(AuraManager.getState(p.getUUID()).getActiveAuraId()),
                                    "GI 5.1 legacy ATTACK H1 should complete L1->H1 and activate moonlit_passage");
                            openProviderCls.getMethod("setClosed", Player.class).invoke(null, p);
                            NeoForge.EVENT_BUS.post((Event) openCtor.newInstance(false, p, Optional.empty(), Optional.of(InteractionHand.MAIN_HAND)));
                        } catch (Exception ex) {
                            throw new AssertionError(ex);
                        }
                    }
            );
        } catch (Exception t) {
            cleanup.run();
            throw new AssertionError("GI 5.1 legacy melodic pattern test failed", t);
        }
    }

    private Genshin51LegacyGameTests() {}
}
