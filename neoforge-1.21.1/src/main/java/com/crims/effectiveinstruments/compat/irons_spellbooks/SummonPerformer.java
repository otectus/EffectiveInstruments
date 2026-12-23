package com.crims.effectiveinstruments.compat.irons_spellbooks;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.MobileInstrumentAuraMapping;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.PerformerTier;
import net.minecraft.resources.ResourceLocation;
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
 * {@link IAuraPerformer} for Iron's Spells summons. Owner is the
 * {@link LivingEntity}'s UUID returned by {@code getSummoner()}.
 *
 * <p>Spec §6.6 mandates a "stop ~60 ticks before despawn" guard. Iron's
 * Spells uses a {@code SummonTimer} MobEffect to track lifetime — we read
 * that effect's remaining duration; if &lt; 60 ticks we stop performing so
 * the entity doesn't despawn mid-note. The effect resolution is best-effort
 * via the global effect registry (no compile dep on Iron's Spells).
 */
public final class SummonPerformer implements IAuraPerformer {

    private final LivingEntity summon;
    private final PerformerTier tier;

    public SummonPerformer(LivingEntity summon, PerformerTier tier) {
        this.summon = Objects.requireNonNull(summon);
        this.tier = Objects.requireNonNull(tier);
    }

    @Override public LivingEntity entity() { return summon; }

    @Override public Optional<UUID> ownerUuid() { return IronsSpellbooksReflection.ownerUuid(summon); }

    @Override public Optional<ServerPlayer> ownerIfOnline(MinecraftServer srv) {
        return ownerUuid().map(u -> srv.getPlayerList().getPlayer(u));
    }

    @Override public ItemStack instrumentStack() {
        ItemStack main = summon.getItemInHand(InteractionHand.MAIN_HAND);
        if (isPlayableInstrument(main)) return main;
        ItemStack off = summon.getItemInHand(InteractionHand.OFF_HAND);
        if (isPlayableInstrument(off)) return off;
        return ItemStack.EMPTY;
    }

    @Override public InteractionHand instrumentHand() {
        ItemStack main = summon.getItemInHand(InteractionHand.MAIN_HAND);
        return !isPlayableInstrument(main) && isPlayableInstrument(summon.getItemInHand(InteractionHand.OFF_HAND))
                ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    @Override public Optional<ResourceLocation> selectedAuraId() {
        AuraManager.PlayerAuraState state = AuraManager.getState(summon.getUUID());
        if (state == null) return Optional.empty();
        AuraPreset preset = state.getSelectedAura();
        if (preset == null) return Optional.empty();
        return Optional.of(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, preset.id()));
    }

    @Override public PerformerTier tier() { return tier; }

    @Override public boolean canPerformNow(ServerLevel level) {
        if (!EIServerConfig.NPCS_ENABLED.get()) return false;
        if (!EIServerConfig.NPCS_ALLOW_PERFORMERS.get()) return false;
        if (IronsSpellbooksReflection.isInCombatState(summon)) return false;
        // Timer-bound: don't start a performance that won't finish.
        if (timerBelowSafetyMargin()) return false;
        if (EIServerConfig.NPCS_REQUIRE_OWNER_ONLINE.get()) {
            MinecraftServer srv = level.getServer();
            if (srv == null) return false;
            if (ownerIfOnline(srv).isEmpty()) return false;
        }
        return true;
    }

    /**
     * Legacy (1.20.1-3.4.x) Iron's tracked summon lifetime with a
     * {@code irons_spellbooks:summon_timer} MobEffect; when that effect exists we keep
     * the "don't start a performance that won't finish" guard using
     * {@code npcs.irons_spellbooks.minSummonTimerRemaining}.
     *
     * <p>1.7.0: modern Iron's (3.16.x) tracks expiry privately inside
     * {@code SummonManager} and registers no such effect, and there is no supported
     * accessor — so the remaining lifetime is reported as unknown
     * ({@link #lifetimeKnown()}) rather than guessed, and the guard relies on
     * liveness instead: the moment the summon is removed its spell session ends and
     * its EI-owned fields are discarded (scheduler + field registry).
     */
    private boolean timerBelowSafetyMargin() {
        net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect = summonTimerEffect();
        if (effect == null) return false;
        net.minecraft.world.effect.MobEffectInstance inst = summon.getEffect(effect);
        if (inst == null) return false;
        int margin;
        try {
            margin = EIServerConfig.NPCS_IRONS_SPELLBOOKS_MIN_TIMER_REMAINING.get();
        } catch (IllegalStateException e) {
            margin = 60;
        }
        return inst.getDuration() < margin;
    }

    /** True only on Iron's releases that expose summon lifetime through the legacy timer effect. */
    public static boolean lifetimeKnown() {
        return summonTimerEffect() != null;
    }

    @javax.annotation.Nullable
    private static net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> summonTimerEffect() {
        return BuiltInRegistries.MOB_EFFECT.getHolder(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "summon_timer")).orElse(null);
    }

    private boolean isPlayableInstrument(ItemStack stack) {
        if (stack.isEmpty() || InstrumentDurability.isBroken(stack)) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) return false;
        if (tier == PerformerTier.MOBILE) return MobileInstrumentAuraMapping.hasMapping(id);
        return com.crims.effectiveinstruments.performer.InstrumentEligibility.isStationaryInstrument(stack, id);
    }
}
