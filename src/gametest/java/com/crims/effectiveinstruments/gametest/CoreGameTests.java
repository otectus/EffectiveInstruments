package com.crims.effectiveinstruments.gametest;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.aura.AuraSelections;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.EffectLedger;
import com.crims.effectiveinstruments.aura.MobileInstrumentAuraMapping;
import com.crims.effectiveinstruments.aura.SelectionMode;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.event.StationaryInstrumentNoteService;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;

import java.util.List;
import java.util.UUID;

/**
 * 1.7.0 backend-independent GameTests (handoff §7): they drive the production
 * note, selection and effect-ledger paths with shipped datapack data and run in
 * every profile, with or without instrument backends installed.
 */
final class CoreGameTests {

    static final ResourceLocation LYRE = new ResourceLocation("genshinstrument", "windsong_lyre");
    static final ResourceLocation FLUTE = new ResourceLocation("immersive_melodies", "flute");

    static List<TestFunction> tests() {
        return List.of(
                GameTestSupport.test("core", "shipped_datapack_loaded", 20, CoreGameTests::shippedData),
                GameTestSupport.test("core", "first_note_applies_immediately", 20, CoreGameTests::firstNote),
                GameTestSupport.test("core", "first_offensive_flute_choice_sticks", 20, CoreGameTests::firstFluteChoice),
                GameTestSupport.test("core", "off_mode_applies_nothing", 20, CoreGameTests::offMode),
                GameTestSupport.test("core", "master_switch_blocks_application", 20, CoreGameTests::masterSwitch),
                GameTestSupport.test("core", "ledger_overlap_keeps_survivor", 20, CoreGameTests::ledgerOverlap),
                GameTestSupport.test("core", "ledger_leaves_stronger_outside_effect", 20, CoreGameTests::ledgerOutside),
                GameTestSupport.test("core", "melodic_api_and_world_overrides_contract", 60, CoreGameTests::melodicApiAndOverrides),
                GameTestSupport.test("core", "npc_pattern_policy_and_prop_guards", 60, CoreGameTests::npcPatternPolicyAndPropGuards));
    }

    private static void shippedData(GameTestHelper helper) {
        helper.assertTrue(AuraRegistry.getAllPresets().size() >= 84, "expected the 84 shipped presets, got "
                + AuraRegistry.getAllPresets().size());
        helper.assertTrue(MobileInstrumentAuraMapping.getMappingCount() >= 11, "expected 11 mobile mappings");
        helper.assertTrue(com.crims.effectiveinstruments.aura.InstrumentAuraMapping.getMappingCount() >= 31,
                "expected 31 stationary mappings");
        helper.succeed();
    }

    /** §2.1: the first qualifying note applies that tick. */
    private static void firstNote(GameTestHelper helper) {
        ServerPlayer p = GameTestSupport.player(helper, "ei_first_note", 0, 0);
        AuraPreset aura = AuraRegistry.getById("zephyrs_blessing").orElseThrow();
        if (aura.isSpell()) {
            helper.succeed(); // Iron's profile: covered by the native suite
            return;
        }
        StationaryInstrumentNoteService.processPlayedNote(p, LYRE, null, null, StationaryInstrumentNoteService.NotePhase.TAP);
        MobEffect first = aura.effects().get(0).effect();
        helper.assertTrue(p.hasEffect(first), "first note did not apply " + first);
        helper.assertTrue("zephyrs_blessing".equals(AuraManager.getState(p.getUUID()).getActiveAuraId()), "default not resolved");
        AuraManager.onInstrumentClose(p);
        helper.assertFalse(p.hasEffect(first), "closing released the effect");
        GameTestSupport.logout(p);
        helper.succeed();
    }

    /** §2.1 / player report 8042181: the very first mobile choice is honoured; a rapid second one is throttled. */
    private static void firstFluteChoice(GameTestHelper helper) {
        ServerPlayer p = GameTestSupport.player(helper, "ei_flute", 0, 0);
        ImmersiveMelodiesAuraHandler.selectMobile(p, FLUTE, AuraSelections.Choice.explicit("gale_shock_mobile"));
        AuraPreset resolved = MobileInstrumentAuraMapping.resolveFor(p.getServer(), p.getUUID(), FLUTE);
        helper.assertTrue(resolved != null && "gale_shock_mobile".equals(resolved.id()),
                "first choice lost: " + (resolved == null ? "null" : resolved.id()));
        ImmersiveMelodiesAuraHandler.selectMobile(p, FLUTE, AuraSelections.Choice.DEFAULT);
        helper.assertTrue("gale_shock_mobile".equals(MobileInstrumentAuraMapping.resolveFor(p.getServer(), p.getUUID(), FLUTE).id()),
                "a second choice within 5 ticks must be throttled");
        AuraSelections.get(p.getServer()).set(p.getUUID(), BuffTier.MOBILE, FLUTE, AuraSelections.Choice.DEFAULT);
        GameTestSupport.logout(p);
        helper.succeed();
    }

    /** §8A: Off plays without an aura. */
    private static void offMode(GameTestHelper helper) {
        ServerPlayer p = GameTestSupport.player(helper, "ei_off", 0, 0);
        AuraSelections.get(p.getServer()).set(p.getUUID(), BuffTier.STATIONARY, LYRE, AuraSelections.Choice.OFF);
        StationaryInstrumentNoteService.processPlayedNote(p, LYRE, null, null, StationaryInstrumentNoteService.NotePhase.TAP);
        AuraManager.PlayerAuraState s = AuraManager.getState(p.getUUID());
        helper.assertTrue(s.getMode() == SelectionMode.OFF && s.getActiveAuraId() == null, "Off still resolved an aura");
        helper.assertTrue(p.getActiveEffects().isEmpty(), "Off applied an effect");
        AuraSelections.get(p.getServer()).set(p.getUUID(), BuffTier.STATIONARY, LYRE, AuraSelections.Choice.DEFAULT);
        GameTestSupport.logout(p);
        helper.succeed();
    }

    /** §2.2: general.enabled=false stops application on the immediate path too. */
    private static void masterSwitch(GameTestHelper helper) {
        ServerPlayer p = GameTestSupport.player(helper, "ei_switch", 0, 0);
        boolean before = EIServerConfig.ENABLED.get();
        try {
            EIServerConfig.ENABLED.set(false);
            StationaryInstrumentNoteService.processPlayedNote(p, LYRE, null, null, StationaryInstrumentNoteService.NotePhase.TAP);
            helper.assertTrue(p.getActiveEffects().isEmpty(), "auras applied with general.enabled=false");
        } finally {
            EIServerConfig.ENABLED.set(before);
        }
        GameTestSupport.logout(p);
        helper.succeed();
    }

    /** §4: two performers' equal contributions — releasing one keeps the other's effect. */
    private static void ledgerOverlap(GameTestHelper helper) {
        Pig pig = GameTestSupport.mob(helper, EntityType.PIG, 2, 0);
        MobEffect speed = GameTestSupport.effect("minecraft:speed");
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        helper.assertTrue(EffectLedger.apply(a, pig, speed, 0, 200, true, true), "A not accepted");
        helper.assertTrue(EffectLedger.apply(b, pig, speed, 0, 200, true, true), "B not accepted");
        EffectLedger.release(helper.getLevel().getServer(), a, null);
        helper.assertTrue(pig.hasEffect(speed), "B's surviving contribution was removed");
        EffectLedger.release(helper.getLevel().getServer(), b, null);
        helper.assertFalse(pig.hasEffect(speed), "no contribution left, effect should be gone");
        helper.succeed();
    }

    /** §4: a stronger outside effect is never removed by EI cleanup. */
    private static void ledgerOutside(GameTestHelper helper) {
        Pig pig = GameTestSupport.mob(helper, EntityType.PIG, -2, 0);
        MobEffect speed = GameTestSupport.effect("minecraft:speed");
        pig.addEffect(new MobEffectInstance(speed, 2400, 2));
        UUID a = UUID.randomUUID();
        EffectLedger.apply(a, pig, speed, 0, 200, true, false);
        EffectLedger.release(helper.getLevel().getServer(), a, null);
        MobEffectInstance now = pig.getEffect(speed);
        helper.assertTrue(now != null && now.getAmplifier() == 2, "outside effect was touched");
        helper.succeed();
    }

    /**
     * 1.8.0: world operator pattern overrides, deterministic seed stability/reroll,
     * REQUIRE_MANUAL_VERIFIED blocking legacy activity-only API calls, same-tick chord
     * rejection, and verified NoteContext advancing, activating, and switching auras cleanly.
     */
    private static void melodicApiAndOverrides(GameTestHelper helper) {
        ServerPlayer p = GameTestSupport.player(helper, "ei_melodic_api", 0, 0);
        com.google.gson.JsonArray allowed = new com.google.gson.JsonArray();
        allowed.add("zephyrs_blessing");
        allowed.add("zephyrs_wrath");
        Runnable cleanup = () -> {
            AuraManager.onInstrumentClose(p);
            try {
                com.crims.effectiveinstruments.data.WorldMappingOverrides.put(
                        BuffTier.STATIONARY, LYRE.toString(), null, "gametest-cleanup");
            } catch (java.io.IOException ignored) {}
            AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
            GameTestSupport.logout(p);
        };
        try {
            com.google.gson.JsonObject row = new com.google.gson.JsonObject();
            row.addProperty("default", "zephyrs_blessing");
            row.add("allowed", allowed);
            row.addProperty("activationPolicy", "PATTERN_SELECTS_AURA");
            com.google.gson.JsonObject pats = new com.google.gson.JsonObject();
            com.google.gson.JsonArray bSeq = new com.google.gson.JsonArray();
            bSeq.add("L1"); bSeq.add("M3"); bSeq.add("H5");
            pats.add("zephyrs_blessing", bSeq);
            com.google.gson.JsonArray wSeq = new com.google.gson.JsonArray();
            wSeq.add("H7"); wSeq.add("M4"); wSeq.add("L2");
            pats.add("zephyrs_wrath", wSeq);
            row.add("patterns", pats);
            com.crims.effectiveinstruments.data.WorldMappingOverrides.put(
                    BuffTier.STATIONARY, LYRE.toString(), row, "gametest");
            AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
            AuraManager.onInstrumentOpen(p, new com.crims.effectiveinstruments.aura.InstrumentSession(
                    LYRE, null, null, p.level().dimension()));
        } catch (RuntimeException | Error | java.io.IOException e) {
            cleanup.run();
            throw new AssertionError("setup failed", e);
        }

        GameTestSupport.runTickSteps(helper, cleanup,
                () -> {
                    // 1. Unverified legacy API calls must NOT bypass required pattern order.
                    com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNotePlayed(p);
                    com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNotePlayed(
                            p, new com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.NoteContext(
                                    LYRE, null, null, com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.NotePhase.TAP));
                    AuraManager.PlayerAuraState st = AuraManager.getState(p.getUUID());
                    helper.assertTrue(st != null && st.getActiveAuraId() == null && st.isUnverifiedBlocked(),
                            "legacy activity-only API must be blocked under REQUIRE_MANUAL_VERIFIED");
                    helper.assertTrue(p.getActiveEffects().isEmpty(), "blocked unverified API applied effects");

                    // Same-tick distinct notes (L1 + M3 in one tick) are rejected as an unverified chord!
                    com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNotePlayed(
                            p, new com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.VerifiedNoteContext(
                                    LYRE, null, null, com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.NotePhase.TAP, "L1"));
                    com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNotePlayed(
                            p, new com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.VerifiedNoteContext(
                                    LYRE, null, null, com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.NotePhase.TAP, "M3"));
                    helper.assertTrue(st.patternMatchedCount(helper.getLevel().getGameTime()) == 0,
                            "simultaneous distinct same-tick notes must reset as chord");
                },
                () -> com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNotePlayed(
                        p, new com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.VerifiedNoteContext(
                                LYRE, null, null, com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.NotePhase.TAP, "L1")),
                () -> {
                    com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNotePlayed(
                            p, new com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.VerifiedNoteContext(
                                    LYRE, null, null, com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.NotePhase.TAP, "M3"));
                    AuraManager.PlayerAuraState st = AuraManager.getState(p.getUUID());
                    long t = helper.getLevel().getGameTime();
                    helper.assertTrue(st.patternMatchedCount(t) == 2 && st.getActiveAuraId() == null,
                            "partial 2/3 pattern must not activate early");
                    helper.assertFalse(com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNotePlayed(
                            p, new com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.VerifiedNoteContext(
                                    LYRE, null, null, com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.NotePhase.RELEASE, "H5")),
                            "RELEASE phase must never advance or count");
                    helper.assertTrue(st.patternMatchedCount(t) == 2, "RELEASE changed matched note count");
                },
                () -> {
                    com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNotePlayed(
                            p, new com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.VerifiedNoteContext(
                                    LYRE, null, null, com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.NotePhase.TAP, "H5"));
                    AuraManager.PlayerAuraState st = AuraManager.getState(p.getUUID());
                    helper.assertTrue("zephyrs_blessing".equals(st.getActiveAuraId()),
                            "completed L1-M3-H5 did not select zephyrs_blessing");
                    AuraPreset blessing = AuraRegistry.getById("zephyrs_blessing").orElseThrow();
                    if (!blessing.isSpell()) {
                        helper.assertTrue(p.hasEffect(blessing.effects().get(0).effect()),
                                "matched positive pattern did not apply effect");
                    }
                },
                () -> com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNotePlayed(
                        p, new com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.VerifiedNoteContext(
                                LYRE, null, null, com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.NotePhase.TAP, "H7")),
                () -> com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNotePlayed(
                        p, new com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.VerifiedNoteContext(
                                LYRE, null, null, com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.NotePhase.TAP, "M4")),
                () -> {
                    com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNotePlayed(
                            p, new com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.VerifiedNoteContext(
                                    LYRE, null, null, com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.NotePhase.TAP, "L2"));
                    AuraManager.PlayerAuraState st = AuraManager.getState(p.getUUID());
                    helper.assertTrue("zephyrs_wrath".equals(st.getActiveAuraId()),
                            "second pattern did not switch active aura to zephyrs_wrath");
                    AuraPreset blessing = AuraRegistry.getById("zephyrs_blessing").orElseThrow();
                    if (!blessing.isSpell()) {
                        helper.assertFalse(p.hasEffect(blessing.effects().get(0).effect()),
                                "switching aura via pattern must release previous EffectLedger contribution");
                    }
                    try {
                        com.google.gson.JsonObject genRow = new com.google.gson.JsonObject();
                        genRow.addProperty("default", "zephyrs_blessing");
                        genRow.add("allowed", allowed);
                        genRow.addProperty("activationPolicy", "PATTERN_SELECTS_AURA");
                        com.google.gson.JsonObject genObj = new com.google.gson.JsonObject();
                        genObj.addProperty("enabled", true);
                        genObj.addProperty("length", 5);
                        genRow.add("generatePatterns", genObj);
                        com.crims.effectiveinstruments.data.WorldMappingOverrides.put(
                                BuffTier.STATIONARY, LYRE.toString(), genRow, "gametest");
                        AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
                        List<String> seqBeforeReload = AuraRegistry.resolvedPatterns(BuffTier.STATIONARY, LYRE)
                                .anyPatternFor("zephyrs_blessing");
                        helper.assertTrue(seqBeforeReload != null && seqBeforeReload.size() == 5, "expected 5-note generated pattern");
                        AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
                        List<String> seqAfterReload = AuraRegistry.resolvedPatterns(BuffTier.STATIONARY, LYRE)
                                .anyPatternFor("zephyrs_blessing");
                        helper.assertTrue(seqBeforeReload.equals(seqAfterReload),
                                "generated pattern must stay identical across reload");
                        com.crims.effectiveinstruments.data.WorldPatternSeed.reroll("gametest");
                        AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
                        List<String> seqAfterReroll = AuraRegistry.resolvedPatterns(BuffTier.STATIONARY, LYRE)
                                .anyPatternFor("zephyrs_blessing");
                        helper.assertFalse(seqBeforeReload.equals(seqAfterReroll),
                                "explicit seed reroll should produce a new generated pattern");
                    } catch (java.io.IOException e) {
                        throw new AssertionError(e);
                    }
                }
        );
    }

    /**
     * 1.7.2 + 1.8.0 NPC & prop guard regression: MCA/suite temporary display props never qualify
     * or emit notes, and NpcPatternPolicy.REQUIRE_VERIFIED_EMITTER withholds unverified NPC
     * notes while admitting verified NPC cue sequences across ticks.
     */
    private static void npcPatternPolicyAndPropGuards(GameTestHelper helper) {
        ResourceLocation goatHornId = new ResourceLocation("minecraft", "goat_horn");
        var prevNpcPolicy = EIServerConfig.MELODIC_NPC_PATTERN_POLICY.get();
        var allay = GameTestSupport.mob(helper, EntityType.ALLAY, 1, 0);
        net.minecraft.world.item.ItemStack realHorn =
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOAT_HORN);
        Runnable cleanup = () -> {
            EIServerConfig.MELODIC_NPC_PATTERN_POLICY.set(prevNpcPolicy);
            AuraManager.onPlayerLogout(allay.getUUID());
            allay.discard();
            try {
                com.crims.effectiveinstruments.data.WorldMappingOverrides.put(
                        BuffTier.STATIONARY, goatHornId.toString(), null, "gametest-cleanup");
            } catch (java.io.IOException ignored) {}
            AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
        };
        try {
            com.google.gson.JsonObject row = new com.google.gson.JsonObject();
            row.addProperty("default", "zephyrs_blessing");
            com.google.gson.JsonArray allowed = new com.google.gson.JsonArray();
            allowed.add("zephyrs_blessing");
            row.add("allowed", allowed);
            row.addProperty("activationPolicy", "SELECTED_PATTERN");
            com.google.gson.JsonObject pats = new com.google.gson.JsonObject();
            com.google.gson.JsonArray seq = new com.google.gson.JsonArray();
            seq.add("C4"); seq.add("E4");
            pats.add("zephyrs_blessing", seq);
            row.add("patterns", pats);
            com.crims.effectiveinstruments.data.WorldMappingOverrides.put(
                    BuffTier.STATIONARY, goatHornId.toString(), row, "gametest");
            AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);

            net.minecraft.world.item.ItemStack propHorn =
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOAT_HORN);
            propHorn.getOrCreateTag().putBoolean(
                    com.crims.effectiveinstruments.compat.TemporaryPropFilter.SUITE_TEMPORARY_PROP_KEY, true);
            allay.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, propHorn);
            var wrappedProp = com.crims.effectiveinstruments.performer.PerformerRegistry.wrap(
                    allay, com.crims.effectiveinstruments.performer.PerformerTier.STATIONARY).orElseThrow();
            helper.assertTrue(wrappedProp.instrumentStack().isEmpty(),
                    "temporary display prop must never resolve as playable NPC instrument");
            helper.assertFalse(StationaryInstrumentNoteService.processNote(wrappedProp, propHorn),
                    "temporary display prop must never process NPC notes");

            allay.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, realHorn);
            EIServerConfig.MELODIC_NPC_PATTERN_POLICY.set(
                    com.crims.effectiveinstruments.melody.NpcPatternPolicy.REQUIRE_VERIFIED_EMITTER);
            int maxHornDur = com.crims.effectiveinstruments.durability.InstrumentDurability.getMax(realHorn);
            StationaryInstrumentNoteService.processNote(wrappedProp, realHorn);
            AuraManager.PlayerAuraState blockedState = AuraManager.getState(allay.getUUID());
            helper.assertTrue(blockedState == null || blockedState.getActiveAuraId() == null,
                    "unverified NPC cue must be blocked under REQUIRE_VERIFIED_EMITTER");
            helper.assertTrue(com.crims.effectiveinstruments.durability.InstrumentDurability.getCurrent(realHorn) == maxHornDur,
                    "blocked unverified NPC cue must not charge durability");
        } catch (RuntimeException | Error | java.io.IOException e) {
            cleanup.run();
            throw new AssertionError("NPC setup failed", e);
        }

        GameTestSupport.runTickSteps(helper, cleanup,
                () -> {
                    com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNpcNotePlayed(
                            allay, realHorn, com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.VerifiedNoteContext.held(
                                    goatHornId, net.minecraft.world.InteractionHand.MAIN_HAND, "C4"));
                    AuraManager.PlayerAuraState npcState = AuraManager.getState(allay.getUUID());
                    helper.assertTrue(npcState != null
                                    && npcState.patternMatchedCount(helper.getLevel().getGameTime()) == 1
                                    && npcState.getActiveAuraId() == null,
                            "1/2 NPC pattern must record 1 step and not activate early");
                },
                () -> {
                    com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.notifyNpcNotePlayed(
                            allay, realHorn, com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI.VerifiedNoteContext.held(
                                    goatHornId, net.minecraft.world.InteractionHand.MAIN_HAND, "E4"));
                    AuraManager.PlayerAuraState npcState = AuraManager.getState(allay.getUUID());
                    helper.assertTrue(npcState != null && "zephyrs_blessing".equals(npcState.getActiveAuraId()),
                            "completed verified NPC cue C4->E4 must activate zephyrs_blessing");
                }
        );
    }

    private CoreGameTests() {}
}
