package com.crims.effectiveinstruments.gametest;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.InstrumentSession;
import com.crims.effectiveinstruments.durability.EIDataComponents;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.cstav.genshinstrument.event.HeldNoteSoundPlayedEvent;
import com.cstav.genshinstrument.event.HeldNoteSoundPlayedEvent.HeldNoteSoundPlayedEventArgs;
import com.cstav.genshinstrument.event.InstrumentOpenStateChangedEvent;
import com.cstav.genshinstrument.event.InstrumentOpenStateChangedEvent.InstrumentOpenStateChangedEventArgs;
import com.cstav.genshinstrument.event.InstrumentPlayedEvent;
import com.cstav.genshinstrument.event.NoteSoundPlayedEvent;
import com.cstav.genshinstrument.event.NoteSoundPlayedEvent.NoteSoundPlayedEventArgs;
import com.cstav.genshinstrument.networking.packet.instrument.NoteSoundMetadata;
import com.cstav.genshinstrument.networking.packet.instrument.util.HeldSoundPhase;
import com.cstav.genshinstrument.sound.NoteSound;
import com.cstav.genshinstrument.sound.held.HeldNoteSound;
import com.cstav.genshinstrument.sound.held.InitiatorID;
import com.cstav.genshinstrument.util.InstrumentEntityData;
import dev.architectury.event.EventResult;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.fml.ModList;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static com.crims.effectiveinstruments.gametest.GameTestSupport.player;

/**
 * GI 5.2 Architectury-event GameTests. Only loaded when GI 5.2+ is active on the classpath.
 * Fires real GI 5.2 events ({@link NoteSoundPlayedEvent#fire}, {@link HeldNoteSoundPlayedEvent#fire},
 * {@link InstrumentOpenStateChangedEvent#EVENT}) and observes downstream {@link InstrumentPlayedEvent#EVENT}
 * to verify exact single-counting, held-note release immunity, cancellation, hand tracking, and EMI integration.
 */
final class Genshin52GameTests {

    private static final ResourceLocation LYRE = ResourceLocation.fromNamespaceAndPath("genshinstrument", "windsong_lyre");
    private static final ResourceLocation ZITHER = ResourceLocation.fromNamespaceAndPath("genshinstrument", "floral_zither");
    private static final ResourceLocation HORN = ResourceLocation.fromNamespaceAndPath("genshinstrument", "nightwind_horn");
    private static boolean afterListenerRegistered = false;
    private static AtomicInteger activeAfterCounter = null;

    static List<TestFunction> tests() {
        if (!afterListenerRegistered) {
            InstrumentPlayedEvent.EVENT.register(args -> {
                if (activeAfterCounter != null) activeAfterCounter.incrementAndGet();
                return EventResult.pass();
            });
            afterListenerRegistered = true;
        }
        List<TestFunction> list = new ArrayList<>(List.of(
                GameTestSupport.test("gi52", "tap_counts_once_without_double_counting_after_event", 40,
                        Genshin52GameTests::tapCountsOnce),
                GameTestSupport.test("gi52", "held_release_never_wears_or_cancels_even_when_just_broken", 40,
                        Genshin52GameTests::heldReleaseAndBreak),
                GameTestSupport.test("gi52", "offhand_distinct_instrument_tracks_and_wears_offhand_only", 40,
                        Genshin52GameTests::offhandTracksAndWears),
                GameTestSupport.test("gi52", "close_state_event_stops_session", 40,
                        Genshin52GameTests::closeStateStopsSession)
        ));
        if (ModList.get().isLoaded("evenmoreinstruments")) {
            list.add(GameTestSupport.test("gi52", "emi_accessories_unworn_violin_noteblock_looper_and_placed_blocks", 80,
                    Genshin52GameTests::emiIntegration));
        }
        return list;
    }

    private static void tapCountsOnce(GameTestHelper h) {
        ServerPlayer p = player(h, "gi52-tap", 0, 0);
        ItemStack lyre = stack(h, LYRE);
        p.setItemInHand(InteractionHand.MAIN_HAND, lyre);
        openHand(p, InteractionHand.MAIN_HAND);

        int maxDurability = InstrumentDurability.getMax(lyre);
        h.assertTrue(maxDurability > 1, "expected positive max durability for lyre");
        long now = h.getLevel().getGameTime();

        AtomicInteger afterCount = new AtomicInteger();
        activeAfterCounter = afterCount;
        try {
            NoteSoundPlayedEvent.fire(new NoteSoundPlayedEventArgs(p, note(LYRE), meta(p.blockPosition(), LYRE)));
        } finally {
            activeAfterCounter = null;
        }

        h.assertTrue(afterCount.get() == 1, "expected GI InstrumentPlayedEvent to fire once, got " + afterCount.get());
        AuraManager.PlayerAuraState state = AuraManager.getState(p.getUUID());
        h.assertTrue(state != null && state.notesInWindow(now) == 1,
                "one GI tap must record exactly 1 note, got " + (state == null ? "null" : state.notesInWindow(now)));
        h.assertTrue(InstrumentDurability.getCurrent(lyre) == maxDurability - 1,
                "expected 1 durability charge, got " + (maxDurability - InstrumentDurability.getCurrent(lyre)));

        closeHand(p, InteractionHand.MAIN_HAND);
        InstrumentEntityData.setClosed(p);
        GameTestSupport.logout(p);
        h.succeed();
    }

    private static void heldReleaseAndBreak(GameTestHelper h) {
        ServerPlayer p = player(h, "gi52-held", 0, 0);
        ItemStack horn = stack(h, HORN);
        InstrumentDurability.set(horn, 2);
        p.setItemInHand(InteractionHand.MAIN_HAND, horn);
        openHand(p, InteractionHand.MAIN_HAND);

        HeldNoteSound held = heldNote(HORN);
        InitiatorID iid = new InitiatorID(InitiatorID.Type.ENTITY, String.valueOf(p.getId()));
        NoteSoundMetadata md = meta(p.blockPosition(), HORN);
        long now = h.getLevel().getGameTime();

        AtomicInteger afterCount = new AtomicInteger();
        activeAfterCounter = afterCount;
        try {
            // Non-breaking ATTACK (2 -> 1): counts 1 note, charges 1 wear, passes
            HeldNoteSoundPlayedEvent.fire(new HeldNoteSoundPlayedEventArgs(p, held, md, HeldSoundPhase.ATTACK, iid));
            h.assertTrue(afterCount.get() == 1, "first attack should pass");
            h.assertTrue(InstrumentDurability.getCurrent(horn) == 1, "first attack should reduce durability 2 -> 1");
            AuraManager.PlayerAuraState state = AuraManager.getState(p.getUUID());
            h.assertTrue(state != null && state.notesInWindow(now) == 1,
                    "first attack should record exactly 1 note");

            // Non-breaking RELEASE: never increments note count or wear, never cancels
            afterCount.set(0);
            HeldNoteSoundPlayedEvent.fire(new HeldNoteSoundPlayedEventArgs(p, held, md, HeldSoundPhase.RELEASE, iid));
            h.assertTrue(afterCount.get() == 1, "first RELEASE must never be cancelled");
            h.assertTrue(InstrumentDurability.getCurrent(horn) == 1, "RELEASE must not charge wear");
            h.assertTrue(state.notesInWindow(now) == 1, "RELEASE must not add note progress");

            // Breaking ATTACK (1 -> 0): itself passes, horn breaks, onInstrumentBroken clears session window
            afterCount.set(0);
            HeldNoteSoundPlayedEvent.fire(new HeldNoteSoundPlayedEventArgs(p, held, md, HeldSoundPhase.ATTACK, iid));
            h.assertTrue(afterCount.get() == 1, "attack breaking horn must not be cancelled");
            h.assertTrue(InstrumentDurability.isBroken(horn), "attack should have reduced durability to 0");
            h.assertFalse(AuraManager.isActive(p.getUUID(), now), "breaking attack should close active aura");

            // RELEASE right after breaking attack MUST NEVER be cancelled, wear, or re-activate aura
            afterCount.set(0);
            HeldNoteSoundPlayedEvent.fire(new HeldNoteSoundPlayedEventArgs(p, held, md, HeldSoundPhase.RELEASE, iid));
            h.assertTrue(afterCount.get() == 1, "held RELEASE must never be cancelled even when just broken");
            h.assertFalse(AuraManager.isActive(p.getUUID(), now), "held RELEASE must not re-activate aura");

            // Next ATTACK or TAP on broken instrument MUST interrupt (cancel) and add no progress
            afterCount.set(0);
            HeldNoteSoundPlayedEvent.fire(new HeldNoteSoundPlayedEventArgs(p, held, md, HeldSoundPhase.ATTACK, iid));
            h.assertTrue(afterCount.get() == 0, "subsequent ATTACK on broken instrument must cancel");
            h.assertTrue(state.notesInWindow(now) == 0, "broken attack must not add note progress");

            afterCount.set(0);
            NoteSoundPlayedEvent.fire(new NoteSoundPlayedEventArgs(p, note(HORN), md));
            h.assertTrue(afterCount.get() == 0, "subsequent TAP on broken instrument must cancel");
        } finally {
            activeAfterCounter = null;
        }

        InstrumentEntityData.setClosed(p);
        GameTestSupport.logout(p);
        h.succeed();
    }

    private static void offhandTracksAndWears(GameTestHelper h) {
        ServerPlayer p = player(h, "gi52-offhand", 0, 0);
        ItemStack mainZither = stack(h, ZITHER);
        ItemStack offLyre = stack(h, LYRE);
        p.setItemInHand(InteractionHand.MAIN_HAND, mainZither);
        p.setItemInHand(InteractionHand.OFF_HAND, offLyre);
        openHand(p, InteractionHand.OFF_HAND);

        int mainMax = InstrumentDurability.getMax(mainZither);
        int offMax = InstrumentDurability.getMax(offLyre);
        NoteSoundPlayedEvent.fire(new NoteSoundPlayedEventArgs(p, note(LYRE), meta(p.blockPosition(), LYRE)));

        h.assertTrue(InstrumentDurability.getCurrent(mainZither) == mainMax,
                "mainhand instrument must remain untouched when offhand played");
        h.assertTrue(InstrumentDurability.getCurrent(offLyre) == offMax - 1,
                "offhand instrument must wear by 1");

        var perf = new com.crims.effectiveinstruments.performer.PlayerPerformer(
                p, com.crims.effectiveinstruments.performer.PerformerTier.STATIONARY);
        h.assertTrue(perf.instrumentHand() == InteractionHand.OFF_HAND,
                "PlayerPerformer hand should resolve to OFF_HAND");
        h.assertTrue(perf.instrumentStack() == p.getOffhandItem(),
                "PlayerPerformer stack should resolve to offhand ItemStack");

        InstrumentEntityData.setClosed(p);
        GameTestSupport.logout(p);
        h.succeed();
    }

    private static void closeStateStopsSession(GameTestHelper h) {
        ServerPlayer p = player(h, "gi52-close", 0, 0);
        ItemStack lyre = stack(h, LYRE);
        p.setItemInHand(InteractionHand.MAIN_HAND, lyre);
        openHand(p, InteractionHand.MAIN_HAND);
        NoteSoundPlayedEvent.fire(new NoteSoundPlayedEventArgs(p, note(LYRE), meta(p.blockPosition(), LYRE)));
        long now = h.getLevel().getGameTime();
        h.assertTrue(AuraManager.isActive(p.getUUID(), now), "expected aura active after tap");
        closeHand(p, InteractionHand.MAIN_HAND);
        h.assertFalse(AuraManager.isActive(p.getUUID(), now), "expected close event to stop aura");
        GameTestSupport.logout(p);
        h.succeed();
    }

    private static void emiIntegration(GameTestHelper h) {
        for (String acc : List.of("violin_bow", "bachi", "record_writable", "looper", "looper_adapter", "keyboard_stand")) {
            ItemStack st = stack(h, ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", acc));
            h.assertFalse(InstrumentDurability.isInstrumentItem(st),
                    "EMI accessory/block-item " + acc + " must not be wearable instrument");
        }

        ServerPlayer p1 = player(h, "gi52-emi1", 0, 0);
        ServerPlayer p2 = player(h, "gi52-emi2", 1, 0);

        // 1. Violin + bow: only violin wears
        ResourceLocation violinId = ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "violin");
        ItemStack violin = stack(h, violinId);
        ItemStack bow = stack(h, ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "violin_bow"));
        p1.setItemInHand(InteractionHand.MAIN_HAND, violin);
        p1.setItemInHand(InteractionHand.OFF_HAND, bow);
        openHand(p1, InteractionHand.MAIN_HAND);
        int vMax = InstrumentDurability.getMax(violin);
        NoteSoundPlayedEvent.fire(new NoteSoundPlayedEventArgs(p1, note(violinId), meta(p1.blockPosition(), violinId)));
        h.assertTrue(InstrumentDurability.getCurrent(violin) == vMax - 1, "violin should wear by 1");
        h.assertFalse(bow.has(EIDataComponents.DURABILITY.get()), "bow must remain unworn");
        closeHand(p1, InteractionHand.MAIN_HAND);

        // 2. Note-block variant
        ResourceLocation harpId = ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "harp_note_block_instrument");
        ItemStack harp = stack(h, harpId);
        p1.setItemInHand(InteractionHand.MAIN_HAND, harp);
        p1.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        openHand(p1, InteractionHand.MAIN_HAND);
        int hMax = InstrumentDurability.getMax(harp);
        NoteSoundPlayedEvent.fire(new NoteSoundPlayedEventArgs(p1, note(harpId), meta(p1.blockPosition(), harpId)));
        h.assertTrue(InstrumentDurability.getCurrent(harp) == hMax - 1, "note-block instrument should wear by 1");
        closeHand(p1, InteractionHand.MAIN_HAND);
        p1.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

        // 3. Non-player (Looper) event does not grant player note progress
        long now = h.getLevel().getGameTime();
        int beforeNotes = AuraManager.getState(p1.getUUID()) == null ? 0
                : AuraManager.getState(p1.getUUID()).notesInWindow(now);
        NoteSoundPlayedEvent.fire(new NoteSoundPlayedEventArgs(h.getLevel(), note(LYRE), meta(p1.blockPosition(), LYRE)));
        int afterNotes = AuraManager.getState(p1.getUUID()) == null ? 0
                : AuraManager.getState(p1.getUUID()).notesInWindow(now);
        h.assertTrue(afterNotes == beforeNotes, "non-player note must not advance player state");

        // 4. Placed block: koto shared by two players, then broken
        ResourceLocation kotoId = ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "koto");
        Block kotoBlock = BuiltInRegistries.BLOCK.getOptional(kotoId).orElse(null);
        h.assertTrue(kotoBlock != null && kotoBlock != Blocks.AIR, "koto block missing");
        BlockPos kotoPos = p1.blockPosition().offset(1, 0, 0);
        h.getLevel().setBlock(kotoPos, kotoBlock.defaultBlockState(), 3);

        InstrumentEntityData.setOpen(p1, kotoPos);
        InstrumentOpenStateChangedEvent.EVENT.invoker().onOpenStateChanged(
                new InstrumentOpenStateChangedEventArgs(true, p1, Optional.of(kotoPos), Optional.empty()));
        NoteSoundPlayedEvent.fire(new NoteSoundPlayedEventArgs(p1, note(kotoId), meta(kotoPos, kotoId)));

        InstrumentEntityData.setOpen(p2, kotoPos);
        InstrumentOpenStateChangedEvent.EVENT.invoker().onOpenStateChanged(
                new InstrumentOpenStateChangedEventArgs(true, p2, Optional.of(kotoPos), Optional.empty()));
        NoteSoundPlayedEvent.fire(new NoteSoundPlayedEventArgs(p2, note(kotoId), meta(kotoPos, kotoId)));

        h.assertTrue(AuraManager.isActive(p1.getUUID(), now), "player 1 placed koto should be active");
        h.assertTrue(AuraManager.isActive(p2.getUUID(), now), "player 2 placed koto should be active");
        InstrumentSession p1Session = AuraManager.getState(p1.getUUID()).getSession();
        h.assertTrue(p1Session != null && p1Session.isPlaced() && AuraManager.isPlacedSessionValid(p1, p1Session),
                "placed koto session invalid");

        // Keyboard stand with has_keyboard=true vs false validation
        Block standBlock = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "keyboard_stand")).orElse(null);
        if (standBlock != null && standBlock != Blocks.AIR) {
            BlockState standState = standBlock.defaultBlockState();
            for (Property<?> prop : standState.getProperties()) {
                if (prop instanceof BooleanProperty bp && "has_keyboard".equals(bp.getName())) {
                    h.assertFalse(AuraManager.isValidPlacedBlockState(
                            ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "keyboard"),
                            ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "keyboard_stand"),
                            standState.setValue(bp, false)), "empty keyboard_stand must not validate");
                    h.assertTrue(AuraManager.isValidPlacedBlockState(
                            ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "keyboard"),
                            ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "keyboard_stand"),
                            standState.setValue(bp, true)), "occupied keyboard_stand must validate");
                }
            }
        }

        // Replace koto with chest -> session invalidates
        h.getLevel().setBlock(kotoPos, Blocks.CHEST.defaultBlockState(), 3);
        h.assertFalse(AuraManager.isPlacedSessionValid(p1, p1Session), "replaced chest must invalidate placed session");
        AuraManager.onServerTick(h.getLevel());
        h.assertFalse(AuraManager.isActive(p1.getUUID(), now + 1), "removing placed block must deactivate p1");

        InstrumentEntityData.setClosed(p1);
        InstrumentEntityData.setClosed(p2);
        GameTestSupport.logout(p1);
        GameTestSupport.logout(p2);
        h.succeed();
    }

    private static void openHand(ServerPlayer p, InteractionHand hand) {
        InstrumentEntityData.setOpen(p, hand);
        InstrumentOpenStateChangedEvent.EVENT.invoker().onOpenStateChanged(
                new InstrumentOpenStateChangedEventArgs(true, p, Optional.empty(), Optional.of(hand)));
    }

    private static void closeHand(ServerPlayer p, InteractionHand hand) {
        InstrumentEntityData.setClosed(p);
        InstrumentOpenStateChangedEvent.EVENT.invoker().onOpenStateChanged(
                new InstrumentOpenStateChangedEventArgs(false, p, Optional.empty(), Optional.of(hand)));
    }

    private static ItemStack stack(GameTestHelper h, ResourceLocation id) {
        Item item = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        h.assertTrue(item != null && item != Items.AIR, "missing item " + id);
        return new ItemStack(item);
    }

    private static NoteSound note(ResourceLocation id) {
        return new NoteSound(0, id);
    }

    private static HeldNoteSound heldNote(ResourceLocation id) {
        NoteSound s = note(id);
        return new HeldNoteSound(id, 0, s, s, s, 1.0f, 0.1f, 0.1f, 0.1f, 0.1f, 1.0f);
    }

    private static NoteSoundMetadata meta(BlockPos pos, ResourceLocation id) {
        return new NoteSoundMetadata(pos, 0, 100, id, Optional.empty());
    }

    private Genshin52GameTests() {}
}
