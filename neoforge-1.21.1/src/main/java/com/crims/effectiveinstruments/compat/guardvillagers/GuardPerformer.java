package com.crims.effectiveinstruments.compat.guardvillagers;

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
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * {@link IAuraPerformer} adapter for a Guard Villagers guard. Owner resolution
 * is two-stage per spec §6.2:
 * <ol>
 *   <li>{@code getOwnerId()} — if non-null, use it.</li>
 *   <li>Otherwise, search the nearby region for a player carrying
 *       {@link MobEffects#HERO_OF_THE_VILLAGE} — that player is the implicit
 *       owner. The search radius is {@code npcs.ownerNearbyRadius}.</li>
 * </ol>
 *
 * <p>No public inventory accessor on Guard, so instrument detection is
 * mainhand-only — matches a player's stationary path.
 */
public final class GuardPerformer implements IAuraPerformer {

    private final LivingEntity guard;
    private final PerformerTier tier;

    public GuardPerformer(LivingEntity guard, PerformerTier tier) {
        this.guard = Objects.requireNonNull(guard);
        this.tier = Objects.requireNonNull(tier);
    }

    @Override public LivingEntity entity() { return guard; }

    @Override public Optional<UUID> ownerUuid() {
        return effectiveOwner(guard);
    }

    /**
     * 1.7.0: one owner rule for the guard as performer and as target — the explicit
     * owner, else the nearest Hero of the Village player within
     * {@code npcs.guardvillagers.heroPlayerRadius}.
     */
    static Optional<UUID> effectiveOwner(LivingEntity guard) {
        Optional<UUID> direct = GuardVillagersReflection.ownerUuid(guard);
        if (direct.isPresent()) return direct;
        if (guard.level() instanceof ServerLevel sl) {
            ServerPlayer hero = findNearbyHero(guard, sl);
            if (hero != null) return Optional.of(hero.getUUID());
        }
        return Optional.empty();
    }

    @Override public Optional<ServerPlayer> ownerIfOnline(MinecraftServer srv) {
        return ownerUuid().map(u -> srv.getPlayerList().getPlayer(u));
    }

    @Override public ItemStack instrumentStack() {
        ItemStack main = guard.getItemInHand(InteractionHand.MAIN_HAND);
        if (isPlayableInstrument(main)) return main;
        ItemStack off = guard.getItemInHand(InteractionHand.OFF_HAND);
        if (isPlayableInstrument(off)) return off;
        return ItemStack.EMPTY;
    }

    @Override public InteractionHand instrumentHand() {
        ItemStack main = guard.getItemInHand(InteractionHand.MAIN_HAND);
        return !isPlayableInstrument(main) && isPlayableInstrument(guard.getItemInHand(InteractionHand.OFF_HAND))
                ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    @Override public Optional<ResourceLocation> selectedAuraId() {
        AuraManager.PlayerAuraState state = AuraManager.getState(guard.getUUID());
        if (state == null) return Optional.empty();
        AuraPreset preset = state.getSelectedAura();
        if (preset == null) return Optional.empty();
        return Optional.of(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, preset.id()));
    }

    @Override public PerformerTier tier() { return tier; }

    @Override public boolean canPerformNow(ServerLevel level) {
        if (!EIServerConfig.NPCS_ENABLED.get()) return false;
        if (!EIServerConfig.NPCS_ALLOW_PERFORMERS.get()) return false;
        if (GuardVillagersReflection.isInCombatState(guard)) return false;
        if (EIServerConfig.NPCS_REQUIRE_OWNER_ONLINE.get()) {
            MinecraftServer srv = level.getServer();
            if (srv == null) return false;
            if (ownerIfOnline(srv).isEmpty()) return false;
        }
        return true;
    }

    private boolean isPlayableInstrument(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (InstrumentDurability.isBroken(stack)) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) return false;
        if (tier == PerformerTier.MOBILE) {
            return MobileInstrumentAuraMapping.hasMapping(id);
        }
        return com.crims.effectiveinstruments.performer.InstrumentEligibility.isStationaryInstrument(stack, id);
    }

    @javax.annotation.Nullable
    private static ServerPlayer findNearbyHero(LivingEntity guard, ServerLevel sl) {
        // 1.7.0: the guard-specific hero radius (npcs.guardvillagers.heroPlayerRadius),
        // not the general owner radius.
        double radius = EIServerConfig.safe(EIServerConfig.NPCS_GUARDVILLAGERS_HERO_RADIUS, 24);
        double bestSq = radius * radius;
        ServerPlayer best = null;
        for (Player p : sl.players()) {
            if (!(p instanceof ServerPlayer sp)) continue;
            if (!sp.hasEffect(MobEffects.HERO_OF_THE_VILLAGE)) continue;
            double d = sp.distanceToSqr(guard);
            if (d <= bestSq) {
                bestSq = d;
                best = sp;
            }
        }
        return best;
    }
}
