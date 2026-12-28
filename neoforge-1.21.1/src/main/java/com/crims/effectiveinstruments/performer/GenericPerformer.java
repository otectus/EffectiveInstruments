package com.crims.effectiveinstruments.performer;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.config.EIServerConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;
import java.util.UUID;

/**
 * 1.7.0: performer for entity types enabled by data tags rather than a mod adapter
 * (handoff §4, §8B):
 * <ul>
 *   <li>{@code effective_instruments:force_performer} — any mob with a playable
 *       instrument in hand. Owner via {@link OwnerResolver}; ownerless otherwise.</li>
 *   <li>{@code effective_instruments:player_proxy_owner} — a stand-in for a player:
 *       its owner is the resolved player, it counts against that player's performer
 *       cap, and it only performs while that owner resolves.</li>
 *   <li>{@code effective_instruments:enemy_bard} (with {@code npcs.enemyBards = true})
 *       — a hostile musician: its support auras reach its own side (other hostile
 *       mobs), its offensive auras reach players, villagers and iron golems. Tamed
 *       and owned animals are left alone. PvP, teams, caps and every other targeting
 *       rule still apply.</li>
 * </ul>
 * Every case still requires a living host, a playable instrument and enabled NPC
 * policy; {@code never_performer} always wins.
 */
public final class GenericPerformer implements IAuraPerformer {

    public enum Kind { FORCED, PROXY, ENEMY_BARD }

    private final Mob mob;
    private final PerformerTier tier;
    private final Kind kind;

    GenericPerformer(Mob mob, PerformerTier tier, Kind kind) {
        this.mob = mob;
        this.tier = tier;
        this.kind = kind;
    }

    /** Which tag-driven kind applies to {@code e}, if any (never for players or vetoed types). */
    public static Optional<Kind> kindOf(LivingEntity e) {
        if (!(e instanceof Mob) || e instanceof Player) return Optional.empty();
        if (EITags.is(e.getType(), EITags.NEVER_PERFORMER)) return Optional.empty();
        if (EITags.is(e.getType(), EITags.ENEMY_BARD)) {
            return EIServerConfig.safe(EIServerConfig.NPCS_ENEMY_BARDS, Boolean.FALSE)
                    ? Optional.of(Kind.ENEMY_BARD) : Optional.empty();
        }
        if (EITags.is(e.getType(), EITags.PLAYER_PROXY_OWNER)) return Optional.of(Kind.PROXY);
        if (EITags.is(e.getType(), EITags.FORCE_PERFORMER)) return Optional.of(Kind.FORCED);
        return Optional.empty();
    }

    public Kind kind() {
        return kind;
    }

    @Override public LivingEntity entity() { return mob; }

    @Override public Optional<UUID> ownerUuid() {
        if (kind == Kind.ENEMY_BARD) return Optional.empty();
        return OwnerResolver.ownerOf(mob);
    }

    @Override public Optional<ServerPlayer> ownerIfOnline(MinecraftServer srv) {
        return ownerUuid().map(u -> srv.getPlayerList().getPlayer(u));
    }

    @Override public ItemStack instrumentStack() {
        for (InteractionHand h : InteractionHand.values()) {
            ItemStack s = mob.getItemInHand(h);
            if (InstrumentEligibility.isPlayable(s, tier)) return s;
        }
        return ItemStack.EMPTY;
    }

    @Override public InteractionHand instrumentHand() {
        return InstrumentEligibility.isPlayable(mob.getMainHandItem(), tier) ? InteractionHand.MAIN_HAND
                : InstrumentEligibility.isPlayable(mob.getOffhandItem(), tier) ? InteractionHand.OFF_HAND
                : InteractionHand.MAIN_HAND;
    }

    @Override public Optional<ResourceLocation> selectedAuraId() {
        if (tier == PerformerTier.MOBILE) {
            var mobView = com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler.getView(mob.getUUID());
            return mobView == null ? Optional.empty()
                    : Optional.of(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, mobView.auraId()));
        }
        AuraManager.PlayerAuraState state = AuraManager.getState(mob.getUUID());
        AuraPreset preset = state == null ? null : state.getSelectedAura();
        return preset == null ? Optional.empty()
                : Optional.of(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, preset.id()));
    }

    @Override public PerformerTier tier() { return tier; }

    @Override public boolean canPerformNow(ServerLevel level) {
        if (!NpcPolicy.performersAllowed()) return false;
        if (kind == Kind.PROXY) {
            // A proxy plays on its player's behalf: the player must resolve (and be online when required).
            Optional<UUID> owner = ownerUuid();
            if (owner.isEmpty()) return false;
            if (EIServerConfig.safe(EIServerConfig.NPCS_REQUIRE_OWNER_ONLINE, Boolean.TRUE)
                    && level.getServer().getPlayerList().getPlayer(owner.get()) == null) return false;
        } else if (kind == Kind.FORCED && ownerUuid().isPresent()
                && EIServerConfig.safe(EIServerConfig.NPCS_REQUIRE_OWNER_ONLINE, Boolean.TRUE)
                && ownerIfOnline(level.getServer()).isEmpty()) {
            return false;
        }
        return true;
    }

    /** Enemy bards: their side is hostile mobs; their foes are players, villagers and golems. */
    @Override public TargetingHint classifyTarget(LivingEntity candidate) {
        if (kind != Kind.ENEMY_BARD) return TargetingHint.DEFER;
        if (candidate instanceof OwnableEntity o && o.getOwnerUUID() != null) return TargetingHint.IGNORE;
        if (candidate instanceof AbstractHorse h && h.isTamed()) return TargetingHint.IGNORE;
        if (candidate instanceof Player || candidate instanceof AbstractVillager || candidate instanceof IronGolem) {
            return TargetingHint.FORCE_ENEMY;
        }
        if (candidate instanceof Enemy) return TargetingHint.FORCE_ALLY;
        return TargetingHint.IGNORE; // bystanders (animals, ambient) are neither side
    }
}
