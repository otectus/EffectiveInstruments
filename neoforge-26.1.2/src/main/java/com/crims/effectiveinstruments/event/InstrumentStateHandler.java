package com.crims.effectiveinstruments.event;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import com.crims.effectiveinstruments.network.packet.SyncAuraCatalogS2CPacket;
import com.crims.effectiveinstruments.spell.PerformanceSpellScheduler;
import com.crims.effectiveinstruments.spell.PresentationPrefs;
import com.crims.effectiveinstruments.spell.StopReason;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

@EventBusSubscriber(modid = EffectiveInstrumentsMod.MODID)
public class InstrumentStateHandler {

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) return;

        AuraManager.onServerTick(serverLevel);
        // Mobile tier runs after the stationary tick so its suppression check reads fresh state.
        ImmersiveMelodiesAuraHandler.onServerTick(serverLevel);
        // 1.7.0: per-player performance indicator and cosmetic duets.
        com.crims.effectiveinstruments.aura.PerformanceStatusTracker.tick(serverLevel);
        com.crims.effectiveinstruments.aura.DuetDirector.tick(serverLevel);
        com.crims.effectiveinstruments.performer.ai.GoalInstaller.sweep(serverLevel);
        // 1.7.0: musical spell scheduler runs every tick (commits land exactly at
        // warmup end / cooldown expiry) after both tiers recorded their activity.
        PerformanceSpellScheduler.tickLevel(serverLevel);
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        // 1.7.0: releases the player's effects (ledger), spell session and every
        // per-player runtime entry. Stored aura choices persist (AuraSelections).
        AuraManager.onPlayerLogout(event.getEntity().getUUID());
        ImmersiveMelodiesAuraHandler.onPlayerLogout(event.getEntity().getUUID());
        StationaryInstrumentNoteService.onPlayerLogout(event.getEntity().getUUID());
        PerformanceSpellScheduler.stop(event.getEntity().getUUID(), StopReason.LOGOUT);
        PresentationPrefs.onLogout(event.getEntity().getUUID());
        com.crims.effectiveinstruments.aura.PerformanceStatusTracker.forget(event.getEntity().getUUID());
        InteractClickDedup.forget(event.getEntity().getUUID());
    }

    /** 1.7.0: send the server-resolved aura catalog to every joining player. */
    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            EIPacketHandler.sendToPlayer(SyncAuraCatalogS2CPacket.fromServer(), sp);
            EIPacketHandler.sendToPlayer(com.crims.effectiveinstruments.network.packet.SyncInstrumentDataS2CPacket.fromServer(), sp);
        }
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        // Reset instrument-open state on dimension change since the screen closes.
        // Mobile tier intentionally does NOT force-clear here — it matches the stationary
        // tier's "effects expire naturally across dimensions" comment in AuraManager.
        // 1.7.0: a spell performance (either tier) ends and its fields are removed.
        PerformanceSpellScheduler.stop(event.getEntity().getUUID(), StopReason.DIMENSION_CHANGE);
        AuraManager.onInstrumentClose(event.getEntity());
        // 1.7.0: the mobile aura's effects are released in the level they were applied in.
        if (event.getEntity() instanceof ServerPlayer sp) ImmersiveMelodiesAuraHandler.onExplicitClear(sp);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (event.isCanceled() || event.getEntity().level().isClientSide()) return;
        // 1.7.0: any performer (player or NPC) dying ends its spell performance.
        PerformanceSpellScheduler.stop(event.getEntity().getUUID(), StopReason.DEATH);
        if (!(event.getEntity() instanceof net.minecraft.world.entity.player.Player)) {
            // NPC performers: release their effects, admission slot and mobile registration.
            AuraManager.stopPerformer(event.getEntity().getUUID(), StopReason.DEATH);
            ImmersiveMelodiesAuraHandler.unregisterActiveMobileNpc(event.getEntity().getUUID());
            com.crims.effectiveinstruments.performer.ai.PerformanceAdmission.release(event.getEntity().getUUID());
        }
        if (event.getEntity() instanceof net.minecraft.world.entity.player.Player player) {
            AuraManager.onInstrumentClose(player);
            if (player instanceof ServerPlayer sp) {
                ImmersiveMelodiesAuraHandler.onExplicitClear(sp);
            }
        }
    }

    /**
     * 1.7.0 (§5): an NPC performer leaving its level — despawn, discard, chunk
     * unload or dimension transfer — ends its performance and releases its
     * effects, mobile registration and admission slot. Players are handled by the
     * logout / dimension-change hooks above.
     */
    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (!(event.getEntity() instanceof net.minecraft.world.entity.LivingEntity living)) return;
        if (living instanceof net.minecraft.world.entity.player.Player) return;
        java.util.UUID id = living.getUUID();
        if (living.getRemovalReason() != null && living.getRemovalReason().shouldDestroy()) {
            com.crims.effectiveinstruments.performer.ai.GoalInstaller.forget(id);
            com.crims.effectiveinstruments.performer.ai.PlayInstrumentGoal.forget(id);
        }
        boolean tracked = AuraManager.getState(id) != null
                || ImmersiveMelodiesAuraHandler.isMobileNpcActive(id)
                || com.crims.effectiveinstruments.performer.ai.PerformanceAdmission.isAdmitted(id);
        if (!tracked) return;
        AuraManager.stopPerformer(id, StopReason.REMOVED);
        ImmersiveMelodiesAuraHandler.unregisterActiveMobileNpc(id);
        com.crims.effectiveinstruments.performer.ai.PerformanceAdmission.release(id);
    }

    /** 1.7.0: instrument eligibility honours the instruments item tag; re-evaluate after tag reloads. */
    @SubscribeEvent
    public static void onTagsUpdated(net.neoforged.neoforge.event.TagsUpdatedEvent event) {
        com.crims.effectiveinstruments.durability.InstrumentDurability.invalidateEntryCache();
    }

    /**
     * 1.7.0: tag-driven performers (force_performer, player_proxy_owner, enemy_bard)
     * get the generic goal when they join a level. Idempotent (see GoalInstaller).
     */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (!(event.getEntity() instanceof net.minecraft.world.entity.Mob mob)) return;
        if (com.crims.effectiveinstruments.performer.GenericPerformer.kindOf(mob).isEmpty()) return;
        com.crims.effectiveinstruments.performer.ai.GoalInstaller.ensure(mob, 3,
                () -> new com.crims.effectiveinstruments.performer.ai.GenericInstrumentGoal(mob));
    }

    /**
     * 1.7.0 (handoff §8B): in-world bard control. Sneak + use with an empty main hand
     * on an NPC that holds a playable instrument cycles Automatic → Quiet → play one
     * phrase (then Automatic). Only the owner (or an operator; ownerless performers:
     * operators only) can do it; everyone else gets the host mod's normal interaction.
     *
     * <p>Hooks {@code EntityInteractSpecific} ahead of MCA 7.8.x {@code VillagerEntityMCA#interactAt}
     * (XM-002), deduplicated across 1 tick with {@link #onEntityInteract(PlayerInteractEvent.EntityInteract)}.
     */
    @SubscribeEvent
    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.isCanceled()) return;
        if (event.getLevel().isClientSide()) return;
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        boolean consumed = tryHandleBardInteract(player, event.getTarget());
        InteractClickDedup.record(player.getUUID(), event.getTarget().getId(),
                event.getHand(), event.getLevel().getGameTime(), consumed);
        if (consumed) {
            event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.isCanceled()) return;
        if (event.getLevel().isClientSide()) return;
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Boolean prior = InteractClickDedup.consumeIfRecent(player.getUUID(), event.getTarget().getId(),
                event.getHand(), event.getLevel().getGameTime());
        if (prior != null) {
            if (prior) {
                event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
                event.setCanceled(true);
            }
            return;
        }
        if (tryHandleBardInteract(player, event.getTarget())) {
            event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    private static boolean tryHandleBardInteract(ServerPlayer player, net.minecraft.world.entity.Entity target) {
        if (!player.isShiftKeyDown()) return false;
        if (!player.getMainHandItem().isEmpty()) return false;
        if (!(target instanceof net.minecraft.world.entity.Mob npc)) return false;
        if (!npc.isAlive() || npc.isRemoved() || npc.isSleeping()) return false;
        if (com.crims.effectiveinstruments.compat.NpcInteractionGuard.isBusyOrRestrained(player, npc)) return false;
        if (!EIServerConfig.safe(EIServerConfig.NPCS_COMPANION_CONTROLS, Boolean.TRUE)) return false;
        boolean playable = false;
        for (com.crims.effectiveinstruments.performer.PerformerTier t : com.crims.effectiveinstruments.performer.PerformerTier.values()) {
            var w = com.crims.effectiveinstruments.performer.PerformerRegistry.wrap(npc, t);
            if (w.isPresent() && com.crims.effectiveinstruments.performer.InstrumentEligibility.isPlayable(w.get().instrumentStack(), t)) {
                playable = true;
                break;
            }
        }
        if (!playable) return false;
        java.util.Optional<java.util.UUID> owner = com.crims.effectiveinstruments.performer.OwnerResolver.ownerOf(npc);
        boolean mayControl = player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)
                || (owner.isPresent() && owner.get().equals(player.getUUID()));
        if (!mayControl) return false;
        var settings = com.crims.effectiveinstruments.performer.ai.CompanionSettings.get(player.level().getServer());
        var mode = settings.mode(npc.getUUID());
        String key;
        if (mode == com.crims.effectiveinstruments.performer.ai.CompanionSettings.Mode.AUTOMATIC
                && !com.crims.effectiveinstruments.performer.ai.CompanionSettings.hasPhraseRequest(npc.getUUID())) {
            settings.setMode(npc.getUUID(), com.crims.effectiveinstruments.performer.ai.CompanionSettings.Mode.QUIET);
            key = "message.effectiveinstruments.bard.quiet";
        } else if (mode == com.crims.effectiveinstruments.performer.ai.CompanionSettings.Mode.QUIET) {
            settings.setMode(npc.getUUID(), com.crims.effectiveinstruments.performer.ai.CompanionSettings.Mode.AUTOMATIC);
            com.crims.effectiveinstruments.performer.ai.CompanionSettings.requestPhrase(npc.getUUID(), npc.level().getGameTime());
            key = "message.effectiveinstruments.bard.phrase";
        } else {
            com.crims.effectiveinstruments.performer.ai.CompanionSettings.clearPhraseRequest(npc.getUUID());
            key = "message.effectiveinstruments.bard.automatic";
        }
        player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(key, npc.getDisplayName()));
        return true;
    }
}
