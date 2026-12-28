package com.crims.effectiveinstruments.gametest;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.InstrumentSession;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesCompat;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesFreePlay;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.crims.effectiveinstruments.event.StationaryInstrumentNoteService;
import com.crims.effectiveinstruments.performer.PerformerTier;
import com.crims.effectiveinstruments.performer.PlayerPerformer;
import com.crims.effectiveinstruments.util.GameClock;
import immersive_melodies.network.c2s.NoteBroadcastRequest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;

import static com.crims.effectiveinstruments.gametest.GameTestSupport.player;

/**
 * Immersive Melodies 0.8.6 integration GameTests: real {@link NoteBroadcastRequest} free-play hook,
 * quiet screen browsing, autoplay play/pause/resume/deselect NBT state, offhand hand resolution,
 * and stationary precedence.
 */
final class ImmersiveMelodiesGameTests {

    private static final ResourceLocation FLUTE = new ResourceLocation("immersive_melodies", "flute");
    private static final ResourceLocation LYRE = new ResourceLocation("genshinstrument", "windsong_lyre");

    static List<TestFunction> tests() {
        return List.of(
                GameTestSupport.test("im", "free_play_hook_and_broadcast_activates_and_wears", 80,
                        ImmersiveMelodiesGameTests::freePlayAndBrowse),
                GameTestSupport.test("im", "autoplay_pause_resume_and_deselect_lifecycle", 200,
                        ImmersiveMelodiesGameTests::autoplayLifecycle),
                GameTestSupport.test("im", "stationary_precedence_and_offhand_support", 100,
                        ImmersiveMelodiesGameTests::precedenceAndOffhand),
                GameTestSupport.test("im", "melodic_freeplay_tones_autoplay_gate_and_brain_npc", 240,
                        ImmersiveMelodiesGameTests::melodicFreePlayAutoplayGateAndBrainNpc)
        );
    }

    private static void freePlayAndBrowse(GameTestHelper h) {
        h.assertTrue(ImmersiveMelodiesFreePlay.hookApplied(),
                "NoteBroadcastRequestMixin did not apply to Immersive Melodies: " + ImmersiveMelodiesFreePlay.hookDetail());

        ServerPlayer p = player(h, "im-freeplay", 0, 0);
        Item fluteItem = ForgeRegistries.ITEMS.getValue(FLUTE);
        h.assertTrue(fluteItem != null && fluteItem != Items.AIR, "immersive_melodies:flute missing");
        ItemStack flute = new ItemStack(fluteItem);
        int maxDurability = InstrumentDurability.getMax(flute);
        p.setItemInHand(InteractionHand.MAIN_HAND, flute);

        // Quiet browse without playing notes: 0 wear and no active aura on pulse
        ImmersiveMelodiesAuraHandler.onScreenOpened(p, FLUTE);
        h.assertTrue(ImmersiveMelodiesAuraHandler.lastVerifiedFreePlayTick(p.getUUID()) == GameClock.NEVER,
                "quiet open should have no verified free-play tick");

        h.startSequence()
                .thenExecuteAfter(22, () -> {
                    h.assertTrue(InstrumentDurability.getCurrent(flute) == maxDurability,
                            "quiet browsing must not wear flute");
                    h.assertTrue(ImmersiveMelodiesAuraHandler.getView(p.getUUID()) == null,
                            "quiet browsing must not activate mobile aura");

                    // Velocity=0 key release must NEVER count as free-play activity!
                    new NoteBroadcastRequest(60, 0).handle(p);
                    h.assertTrue(ImmersiveMelodiesAuraHandler.lastVerifiedFreePlayTick(p.getUUID()) == GameClock.NEVER,
                            "velocity=0 NoteBroadcastRequest release must not trigger free-play tracking");

                    // Now send real IM NoteBroadcastRequest key press (velocity > 0)
                    new NoteBroadcastRequest(60, 100).handle(p);
                    h.assertTrue(ImmersiveMelodiesAuraHandler.lastVerifiedFreePlayTick(p.getUUID()) != GameClock.NEVER,
                            "NoteBroadcastRequest.handle must trigger free-play tracking");
                })
                .thenWaitUntil(() -> {
                    var view = ImmersiveMelodiesAuraHandler.getView(p.getUUID());
                    h.assertTrue(view != null, "verified free-play did not activate mobile aura");
                    h.assertTrue(InstrumentDurability.getCurrent(flute) < maxDurability,
                            "verified free-play must charge instrument wear on pulse");
                })
                .thenExecute(() -> {
                    ImmersiveMelodiesAuraHandler.onScreenClosed(p, FLUTE);
                    GameTestSupport.logout(p);
                })
                .thenSucceed();
    }

    private static void autoplayLifecycle(GameTestHelper h) {
        ServerPlayer p = player(h, "im-autoplay", 0, 0);
        Item fluteItem = ForgeRegistries.ITEMS.getValue(FLUTE);
        h.assertTrue(fluteItem != null && fluteItem != Items.AIR, "immersive_melodies:flute missing");
        ItemStack flute = new ItemStack(fluteItem);
        CompoundTag tag = flute.getOrCreateTag();
        tag.putString("melody", "immersive_melodies:test_melody");
        tag.putBoolean("playing", true);
        p.setItemInHand(InteractionHand.MAIN_HAND, flute);

        h.assertTrue(ImmersiveMelodiesCompat.isMarkedPlaying(flute), "melody + playing=true must be active");
        ImmersiveMelodiesAuraHandler.onScreenOpened(p, FLUTE);

        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(ImmersiveMelodiesAuraHandler.getView(p.getUUID()) != null,
                        "autoplay should activate on pulse"))
                .thenExecute(() -> {
                    // Pause: playing=false
                    flute.getOrCreateTag().putBoolean("playing", false);
                    h.assertFalse(ImmersiveMelodiesCompat.isMarkedPlaying(flute), "paused melody must read inactive");
                })
                .thenWaitUntil(() -> {
                    var view = ImmersiveMelodiesAuraHandler.getView(p.getUUID());
                    h.assertTrue(view == null, "paused melody should retire after linger");
                })
                .thenExecute(() -> {
                    // Resume: playing=true
                    flute.getOrCreateTag().putBoolean("playing", true);
                    h.assertTrue(ImmersiveMelodiesCompat.isMarkedPlaying(flute), "resumed melody must read active");
                })
                .thenWaitUntil(() -> h.assertTrue(ImmersiveMelodiesAuraHandler.getView(p.getUUID()) != null,
                        "resumed autoplay should reactivate"))
                .thenExecute(() -> {
                    // Deselect bug check: IM deletes melody while leaving stale playing=true
                    flute.getOrCreateTag().remove("melody");
                    flute.getOrCreateTag().putBoolean("playing", true);
                    h.assertFalse(ImmersiveMelodiesCompat.isMarkedPlaying(flute),
                            "deselected stack with stale playing=true must read inactive");
                    ImmersiveMelodiesAuraHandler.onScreenClosed(p, FLUTE);
                    GameTestSupport.logout(p);
                })
                .thenSucceed();
    }

    private static void precedenceAndOffhand(GameTestHelper h) {
        ServerPlayer p = player(h, "im-offhand", 0, 0);
        Item fluteItem = ForgeRegistries.ITEMS.getValue(FLUTE);
        h.assertTrue(fluteItem != null && fluteItem != Items.AIR, "immersive_melodies:flute missing");
        ItemStack offFlute = new ItemStack(fluteItem);
        offFlute.getOrCreateTag().putString("melody", "immersive_melodies:test_melody");
        offFlute.getOrCreateTag().putBoolean("playing", true);
        p.setItemInHand(InteractionHand.OFF_HAND, offFlute);

        PlayerPerformer mobilePerf = new PlayerPerformer(p, PerformerTier.MOBILE);
        h.assertTrue(mobilePerf.instrumentHand() == InteractionHand.OFF_HAND,
                "PlayerPerformer(MOBILE) must resolve OFF_HAND when mobile stack is in offhand");

        ImmersiveMelodiesAuraHandler.onScreenOpened(p, FLUTE);
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(ImmersiveMelodiesAuraHandler.getView(p.getUUID()) != null,
                        "offhand IM instrument should activate"))
                .thenExecute(() -> {
                    // Open and play a stationary session -> mobile yields cleanly
                    AuraManager.onInstrumentOpen(p, new InstrumentSession(LYRE, InteractionHand.MAIN_HAND, null, p.level().dimension()));
                    StationaryInstrumentNoteService.processPlayedNote(p, LYRE);
                })
                .thenWaitUntil(() -> {
                    var st = ImmersiveMelodiesAuraHandler.status(p.getUUID());
                    h.assertTrue(st != null && st.suppressed(), "stationary playback must suppress mobile tier");
                })
                .thenExecute(() -> {
                    AuraManager.onInstrumentClose(p);
                    ImmersiveMelodiesAuraHandler.onScreenClosed(p, FLUTE);
                    GameTestSupport.logout(p);
                })
                .thenSucceed();
    }

    /**
     * 1.8.0 IM verification:
     * 1) Explicit non-default selection ("gale_shock_mobile") sticks across manual/autoplay & reload.
     * 2) Under PATTERN_SELECTS_AURA + REQUIRE_MANUAL_VERIFIED, autoplay boolean is blocked, while
     *    manual NoteBroadcastRequest MIDI tones (60=C4, 64=E4, 67=G4 and 67=G4, 63=Eb4, 60=C4)
     *    select and switch mobile auras cleanly (ignoring velocity=0 releases).
     * 3) Brain-driven NPC performer (Allay in force_performer tag) holding an autoplaying IM flute
     *    is discovered by discoverBrainMobileNpcs and buffs allies under default NPC policy.
     */
    private static void melodicFreePlayAutoplayGateAndBrainNpc(GameTestHelper h) {
        ServerPlayer p = player(h, "im-melodic", 0, 0);
        Item fluteItem = ForgeRegistries.ITEMS.getValue(FLUTE);
        h.assertTrue(fluteItem != null && fluteItem != Items.AIR, "immersive_melodies:flute missing");
        ItemStack flute = new ItemStack(fluteItem);
        p.setItemInHand(InteractionHand.MAIN_HAND, flute);

        net.minecraft.world.entity.animal.allay.Allay brainNpc =
                GameTestSupport.mob(h, net.minecraft.world.entity.EntityType.ALLAY, 2, 0);
        ItemStack npcFlute = new ItemStack(fluteItem);
        npcFlute.getOrCreateTag().putString("melody", "immersive_melodies:test_melody");
        npcFlute.getOrCreateTag().putBoolean("playing", true);
        brainNpc.setItemInHand(InteractionHand.MAIN_HAND, npcFlute);

        // First verify explicit non-default selection ("gale_shock_mobile") in LEGACY_ACTIVITY mode
        com.crims.effectiveinstruments.aura.AuraSelections.get(p.getServer()).set(
                p.getUUID(), com.crims.effectiveinstruments.aura.BuffTier.MOBILE, FLUTE,
                com.crims.effectiveinstruments.aura.AuraSelections.Choice.explicit("gale_shock_mobile"));
        ImmersiveMelodiesAuraHandler.onScreenOpened(p, FLUTE);
        new NoteBroadcastRequest(60, 100).handle(p);

        h.startSequence()
                .thenWaitUntil(() -> {
                    var view = ImmersiveMelodiesAuraHandler.getView(p.getUUID());
                    h.assertTrue(view != null && "gale_shock_mobile".equals(view.auraId()),
                            "explicit non-default IM selection did not activate gale_shock_mobile");
                })
                .thenWaitUntil(() -> h.assertTrue(ImmersiveMelodiesAuraHandler.isMobileNpcActive(brainNpc.getUUID()),
                        "Brain-driven NPC holding playing IM flute was not discovered by discoverBrainMobileNpcs"))
                .thenExecute(() -> {
                    // Enable PATTERN_SELECTS_AURA on flute: C4-E4-G4 -> windstep_mobile, G4-D#4-C4 -> gale_shock_mobile
                    try {
                        com.google.gson.JsonObject row = new com.google.gson.JsonObject();
                        row.addProperty("default", "windstep_mobile");
                        com.google.gson.JsonArray allowed = new com.google.gson.JsonArray();
                        allowed.add("windstep_mobile");
                        allowed.add("gale_shock_mobile");
                        row.add("allowed", allowed);
                        row.addProperty("activationPolicy", "PATTERN_SELECTS_AURA");
                        com.google.gson.JsonObject pats = new com.google.gson.JsonObject();
                        com.google.gson.JsonArray p1 = new com.google.gson.JsonArray();
                        p1.add("C4"); p1.add("E4"); p1.add("G4");
                        pats.add("windstep_mobile", p1);
                        com.google.gson.JsonArray p2 = new com.google.gson.JsonArray();
                        p2.add("G4"); p2.add("Eb4"); p2.add("C4");
                        pats.add("gale_shock_mobile", p2);
                        row.add("patterns", pats);
                        com.crims.effectiveinstruments.data.WorldMappingOverrides.put(
                                com.crims.effectiveinstruments.aura.BuffTier.MOBILE, FLUTE.toString(), row, "gametest");
                        com.crims.effectiveinstruments.aura.AuraRegistry.rebuild(
                                com.crims.effectiveinstruments.aura.AuraRegistry.ChangeReason.RELOAD);
                    } catch (java.io.IOException e) {
                        throw new AssertionError(e);
                    }
                    // Turn on autoplay ONLY (no manual notes): REQUIRE_MANUAL_VERIFIED must withhold activation!
                    ImmersiveMelodiesAuraHandler.onScreenClosed(p, FLUTE);
                    flute.getOrCreateTag().putString("melody", "immersive_melodies:test_melody");
                    flute.getOrCreateTag().putBoolean("playing", true);
                })
                .thenExecuteAfter(25, () -> {
                    var st = ImmersiveMelodiesAuraHandler.status(p.getUUID(), h.getLevel().getGameTime());
                    h.assertTrue(ImmersiveMelodiesAuraHandler.getView(p.getUUID()) == null
                                    && st != null && st.unverifiedBlocked(),
                            "autoplay boolean must be blocked when pattern invocation is required");
                    // Stop autoplay, open manual free-play screen, play C4 (60) -> release (64,0) -> E4 (64) -> G4 (67) across distinct ticks
                    flute.getOrCreateTag().remove("melody");
                    flute.getOrCreateTag().putBoolean("playing", false);
                    ImmersiveMelodiesAuraHandler.onScreenOpened(p, FLUTE);
                    new NoteBroadcastRequest(60, 100).handle(p);
                    new NoteBroadcastRequest(64, 0).handle(p); // release ignored
                })
                .thenExecuteAfter(1, () -> {
                    new NoteBroadcastRequest(64, 100).handle(p);
                    h.assertTrue(ImmersiveMelodiesAuraHandler.getView(p.getUUID()) == null,
                            "partial 2/3 manual IM sequence must not activate early");
                })
                .thenExecuteAfter(1, () -> new NoteBroadcastRequest(67, 100).handle(p))
                .thenWaitUntil(() -> {
                    var view = ImmersiveMelodiesAuraHandler.getView(p.getUUID());
                    h.assertTrue(view != null && "windstep_mobile".equals(view.auraId()),
                            "manual C4-E4-G4 sequence did not select windstep_mobile");
                })
                .thenExecuteAfter(1, () -> new NoteBroadcastRequest(67, 100).handle(p))
                .thenExecuteAfter(1, () -> new NoteBroadcastRequest(63, 100).handle(p))
                .thenExecuteAfter(1, () -> new NoteBroadcastRequest(60, 100).handle(p))
                .thenWaitUntil(() -> {
                    var view = ImmersiveMelodiesAuraHandler.getView(p.getUUID());
                    h.assertTrue(view != null && "gale_shock_mobile".equals(view.auraId()),
                            "manual G4-Eb4-C4 sequence did not switch to gale_shock_mobile");
                })
                .thenExecute(() -> {
                    ImmersiveMelodiesAuraHandler.onScreenClosed(p, FLUTE);
                    ImmersiveMelodiesAuraHandler.unregisterActiveMobileNpc(brainNpc.getUUID());
                    brainNpc.discard();
                    com.crims.effectiveinstruments.aura.AuraSelections.get(p.getServer()).set(
                            p.getUUID(), com.crims.effectiveinstruments.aura.BuffTier.MOBILE, FLUTE,
                            com.crims.effectiveinstruments.aura.AuraSelections.Choice.DEFAULT);
                    try {
                        com.crims.effectiveinstruments.data.WorldMappingOverrides.put(
                                com.crims.effectiveinstruments.aura.BuffTier.MOBILE, FLUTE.toString(), null, "cleanup");
                    } catch (java.io.IOException ignored) {}
                    com.crims.effectiveinstruments.aura.AuraRegistry.rebuild(
                            com.crims.effectiveinstruments.aura.AuraRegistry.ChangeReason.RELOAD);
                    GameTestSupport.logout(p);
                })
                .thenSucceed();
    }

    private ImmersiveMelodiesGameTests() {}
}
