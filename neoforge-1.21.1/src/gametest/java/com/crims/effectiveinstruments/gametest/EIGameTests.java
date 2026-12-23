package com.crims.effectiveinstruments.gametest;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.compat.genshin.GenshinInstrumentsCompat;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesCompat;
import com.crims.effectiveinstruments.spell.DefaultSpellCatalog;
import com.crims.effectiveinstruments.spell.SpellProviders;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Entry point for EI's GameTests ({@code runGameTestServer}). The profile check
 * always runs; backend suites are added only when their mods are on the run
 * classpath so classes linking optional types are never loaded when absent.
 */
@GameTestHolder(EffectiveInstrumentsMod.MODID)
public final class EIGameTests {

    @GameTestGenerator
    public static Collection<TestFunction> generate() {
        List<TestFunction> tests = new ArrayList<>();
        tests.add(GameTestSupport.test("profile", "runtime_profile_matches_flags", 20, EIGameTests::profile));
        tests.addAll(CoreGameTests.tests());
        if (ModList.get().isLoaded("genshinstrument")) {
            tests.addAll(GenshinGameTests.tests());
        }
        if (ModList.get().isLoaded("immersive_melodies")) {
            tests.addAll(ImmersiveMelodiesGameTests.tests());
        }
        if (ModList.get().isLoaded("irons_spellbooks") && ModList.get().isLoaded("genshinstrument")) {
            tests.addAll(IronsSpellGameTests.tests());
        }
        return tests;
    }

    /**
     * The run must prove which profile it exercised: when the dev flags put an integration
     * on the classpath but the jar did not load, or an expected adapter did not activate,
     * fail instead of passing with the suite silently missing.
     */
    private static void profile(GameTestHelper helper) {
        boolean expectIrons = Boolean.getBoolean("effectiveinstruments.gametest.expectIrons");
        boolean expectGenshin = Boolean.getBoolean("effectiveinstruments.gametest.expectGenshin");
        boolean expectGenshinLegacy = Boolean.getBoolean("effectiveinstruments.gametest.expectGenshinLegacy");
        boolean expectEmi = Boolean.getBoolean("effectiveinstruments.gametest.expectEmi");
        boolean expectIm = Boolean.getBoolean("effectiveinstruments.gametest.expectIm");

        boolean irons = ModList.get().isLoaded("irons_spellbooks");
        boolean genshin = ModList.get().isLoaded("genshinstrument");
        boolean emi = ModList.get().isLoaded("evenmoreinstruments");
        boolean im = ModList.get().isLoaded("immersive_melodies");

        helper.assertTrue(irons == expectIrons, "Iron's loaded=" + irons + " but the run expected " + expectIrons);
        helper.assertTrue(genshin == expectGenshin, "Genshin loaded=" + genshin + " but the run expected " + expectGenshin);
        helper.assertTrue(emi == expectEmi, "Even More Instruments loaded=" + emi + " but the run expected " + expectEmi);
        helper.assertTrue(im == expectIm, "Immersive Melodies loaded=" + im + " but the run expected " + expectIm);

        String expectedAdapter = !expectGenshin ? "none"
                : (expectGenshinLegacy ? "gi-5.1-neoforge" : "gi-5.2-architectury");
        helper.assertTrue(expectedAdapter.equals(GenshinInstrumentsCompat.adapterLabel()),
                "GI adapter=" + GenshinInstrumentsCompat.adapterLabel() + " but expected " + expectedAdapter);
        helper.assertTrue(ImmersiveMelodiesCompat.isAvailable() == expectIm,
                "IM compat available=" + ImmersiveMelodiesCompat.isAvailable() + " but expected " + expectIm);
        if (irons) {
            helper.assertTrue(genshin, "the native Iron's suite needs an instrument backend: add -PdevRuntimeGenshin=true");
            helper.assertTrue(SpellProviders.available().isPresent(),
                    "Iron's is loaded but the spell provider is unavailable: " + SpellProviders.status().detail());
        }
        // Every shipped default resolves to its catalog spell when the provider is
        // available and to its legacy effects otherwise, never both at once.
        for (DefaultSpellCatalog.InstrumentPair pair : DefaultSpellCatalog.pairs()) {
            for (String id : List.of(pair.positiveAuraId(), pair.offensiveAuraId())) {
                AuraPreset preset = AuraRegistry.getById(id).orElse(null);
                helper.assertTrue(preset != null, "shipped aura " + id + " is not loaded");
                helper.assertTrue(preset.isSpell() == irons, id + " isSpell=" + preset.isSpell() + " with Iron's loaded=" + irons);
                helper.assertTrue(!preset.isSpell() || preset.effects().isEmpty(), id + " would run legacy effects alongside its spell");
                helper.assertTrue(preset.isSpell() || !preset.effects().isEmpty(), id + " lost its legacy effects");
            }
        }
        helper.succeed();
    }

    private EIGameTests() {}
}
