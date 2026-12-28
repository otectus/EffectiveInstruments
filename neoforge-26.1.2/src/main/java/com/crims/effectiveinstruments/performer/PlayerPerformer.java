package com.crims.effectiveinstruments.performer;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.InstrumentSession;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Default adapter for {@link ServerPlayer}. The 1.5.0 player path is preserved
 * byte-for-byte by routing every previously-player-only call site through
 * this wrapper: any change must be observable in both
 * {@code AuraBehaviorParityTest} and integration tests.
 *
 * <p>Two key behaviors:
 * <ul>
 *   <li>{@link #instrumentStack()} branches on tier — main hand for stationary,
 *       {@link MobileInstrumentLookup} for mobile.</li>
 *   <li>{@link #canPerformNow(ServerLevel)} mirrors {@code AuraManager.isActive}
 *       for stationary and delegates to the IM handler's state for mobile.</li>
 * </ul>
 */
public final class PlayerPerformer implements IAuraPerformer {

    private final ServerPlayer player;
    private final PerformerTier tier;

    public PlayerPerformer(ServerPlayer player, PerformerTier tier) {
        this.player = Objects.requireNonNull(player, "player");
        this.tier = Objects.requireNonNull(tier, "tier");
    }

    @Override public LivingEntity entity() { return player; }
    @Override public boolean isPlayer() { return true; }
    @Override public Optional<UUID> ownerUuid() { return Optional.of(player.getUUID()); }

    @Override public Optional<ServerPlayer> ownerIfOnline(MinecraftServer srv) {
        return Optional.of(player);
    }

    @Override public ItemStack instrumentStack() {
        if (tier == PerformerTier.MOBILE) {
            return MobileInstrumentLookup.find(player);
        }
        AuraManager.PlayerAuraState state = AuraManager.getState(player.getUUID());
        InstrumentSession session = state == null ? null : state.getSession();
        if (session != null) {
            if (session.isPlaced()) return ItemStack.EMPTY;
            if (session.hand() != null) return player.getItemInHand(session.hand());
            for (ItemStack held : java.util.List.of(player.getMainHandItem(), player.getOffhandItem())) {
                if (held.isEmpty()) continue;
                if (session.instrumentId().equals(BuiltInRegistries.ITEM.getKey(held.getItem()))) return held;
            }
        }
        return player.getMainHandItem();
    }

    @Override public InteractionHand instrumentHand() {
        if (tier == PerformerTier.MOBILE) {
            ItemStack mobile = MobileInstrumentLookup.find(player);
            if (!mobile.isEmpty() && mobile == player.getOffhandItem() && mobile != player.getMainHandItem()) {
                return InteractionHand.OFF_HAND;
            }
            return IAuraPerformer.super.instrumentHand();
        }
        AuraManager.PlayerAuraState state = AuraManager.getState(player.getUUID());
        InstrumentSession session = state == null ? null : state.getSession();
        if (session != null) {
            if (session.hand() != null) return session.hand();
            if (!session.isPlaced()) {
                ItemStack off = player.getOffhandItem();
                if (!off.isEmpty() && session.instrumentId().equals(BuiltInRegistries.ITEM.getKey(off.getItem()))
                        && !session.instrumentId().equals(BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()))) {
                    return InteractionHand.OFF_HAND;
                }
            }
        }
        return IAuraPerformer.super.instrumentHand();
    }

    @Override public Optional<Identifier> selectedAuraId() {
        if (tier == PerformerTier.MOBILE) {
            var mob = com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler.getView(player.getUUID());
            return mob == null ? Optional.empty() : Optional.of(Identifier.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, mob.auraId()));
        }
        AuraManager.PlayerAuraState state = AuraManager.getState(player.getUUID());
        if (state == null) return Optional.empty();
        AuraPreset preset = state.getSelectedAura();
        if (preset == null) return Optional.empty();
        // Preset ids are plain (no namespace separator) — namespace under EI explicitly.
        return Optional.of(Identifier.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, preset.id()));
    }

    @Override public PerformerTier tier() { return tier; }

    @Override public boolean canPerformNow(ServerLevel level) {
        return AuraManager.isActive(player.getUUID(), level.getGameTime());
    }

    /** Player swings are driven by vanilla input — adapter no-ops here. */
    @Override public void emitCue(ServerLevel lvl) { /* vanilla input handles swing */ }
}
