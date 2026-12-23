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
import net.minecraft.core.Holder;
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

    static final ResourceLocation LYRE = ResourceLocation.fromNamespaceAndPath("genshinstrument", "windsong_lyre");
    static final ResourceLocation FLUTE = ResourceLocation.fromNamespaceAndPath("immersive_melodies", "flute");

    static List<TestFunction> tests() {
        return List.of(
                GameTestSupport.test("core", "shipped_datapack_loaded", 20, CoreGameTests::shippedData),
                GameTestSupport.test("core", "first_note_applies_immediately", 20, CoreGameTests::firstNote),
                GameTestSupport.test("core", "first_offensive_flute_choice_sticks", 20, CoreGameTests::firstFluteChoice),
                GameTestSupport.test("core", "off_mode_applies_nothing", 20, CoreGameTests::offMode),
                GameTestSupport.test("core", "master_switch_blocks_application", 20, CoreGameTests::masterSwitch),
                GameTestSupport.test("core", "ledger_overlap_keeps_survivor", 20, CoreGameTests::ledgerOverlap),
                GameTestSupport.test("core", "ledger_leaves_stronger_outside_effect", 20, CoreGameTests::ledgerOutside));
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
        Holder<MobEffect> first = aura.effects().get(0).effect();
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
        Holder<MobEffect> speed = GameTestSupport.effect("minecraft:speed");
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
        Holder<MobEffect> speed = GameTestSupport.effect("minecraft:speed");
        pig.addEffect(new MobEffectInstance(speed, 2400, 2));
        UUID a = UUID.randomUUID();
        EffectLedger.apply(a, pig, speed, 0, 200, true, false);
        EffectLedger.release(helper.getLevel().getServer(), a, null);
        MobEffectInstance now = pig.getEffect(speed);
        helper.assertTrue(now != null && now.getAmplifier() == 2, "outside effect was touched");
        helper.succeed();
    }

    private CoreGameTests() {}
}
