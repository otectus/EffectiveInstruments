package com.crims.effectiveinstruments.gametest;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.aura.InstrumentAuraMapping;
import com.crims.effectiveinstruments.event.StationaryInstrumentNoteService;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * A player performing on a stationary instrument through EI's production path:
 * the instrument-open transition, the selector's aura switch, and the same
 * {@link StationaryInstrumentNoteService#processPlayedNote} call Genshin
 * Instruments' note event makes. Only GI's own event object is skipped.
 */
final class Performance {

    /** Ticks between notes: about five notes a second, like real playing. */
    static final int NOTE_EVERY_TICKS = 4;

    private final GameTestHelper helper;
    private final ServerPlayer musician;
    private final ResourceLocation instrument;
    private boolean playing;

    private Performance(GameTestHelper helper, ServerPlayer musician, ResourceLocation instrument) {
        this.helper = helper;
        this.musician = musician;
        this.instrument = instrument;
    }

    static Performance begin(GameTestHelper helper, ServerPlayer musician, String instrumentId, String auraId) {
        ResourceLocation id = ResourceLocation.parse(instrumentId);
        Item item = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        helper.assertTrue(item != null && item != Items.AIR, "instrument " + instrumentId + " is not registered");
        musician.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        Performance performance = new Performance(helper, musician, id);
        performance.open(auraId);
        long start = helper.getTick();
        helper.onEachTick(() -> {
            if (performance.playing && (helper.getTick() - start) % NOTE_EVERY_TICKS == 0) {
                StationaryInstrumentNoteService.processPlayedNote(musician, id);
            }
            GameTestSupport.drainPackets();
        });
        return performance;
    }

    /** Open the instrument and choose {@code auraId}, as GI's open event and the selector packet do. */
    void open(String auraId) {
        // 1.7.0: GI's open event binds the session to the played hand; the selector
        // packet stores an explicit choice for this instrument.
        AuraManager.onInstrumentOpen(musician, new com.crims.effectiveinstruments.aura.InstrumentSession(
                instrument, InteractionHand.MAIN_HAND, null, musician.level().dimension()));
        AuraPreset preset = AuraRegistry.getById(auraId).orElse(null);
        helper.assertTrue(preset != null, "aura " + auraId + " is not loaded");
        helper.assertTrue(preset.isSpell(), "aura " + auraId + " did not resolve to its Iron's spell");
        helper.assertTrue(InstrumentAuraMapping.getAllowedAuras(instrument).stream().anyMatch(p -> p.id().equals(auraId)),
                "aura " + auraId + " is not offered by " + instrument);
        AuraManager.SelectResult result = AuraManager.selectStationary(musician, instrument,
                com.crims.effectiveinstruments.aura.AuraSelections.Choice.explicit(auraId));
        helper.assertTrue(result == AuraManager.SelectResult.ACCEPTED, "selection of " + auraId + " was " + result);
        playing = true;
    }

    /** Close the instrument (GI's close event). */
    void close() {
        playing = false;
        AuraManager.onInstrumentClose(musician);
    }

    ServerPlayer musician() {
        return musician;
    }
}
