package com.crims.effectiveinstruments.compat.irons_spellbooks;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.api.event.PerformanceSpellCastEvent;
import com.crims.effectiveinstruments.aura.AuraTargetResolver;
import com.crims.effectiveinstruments.spell.CastOutcome;
import com.crims.effectiveinstruments.spell.CastResult;
import com.crims.effectiveinstruments.spell.PerformanceCastContext;
import com.crims.effectiveinstruments.spell.SpellAvailability;
import com.crims.effectiveinstruments.spell.SpellResourceMode;
import io.redspace.ironsspellbooks.api.entity.IMagicEntity;
import io.redspace.ironsspellbooks.api.events.SpellOnCastEvent;
import io.redspace.ironsspellbooks.api.events.SpellPreCastEvent;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.magic.MagicHelper;
import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import io.redspace.ironsspellbooks.api.spells.CastSource;
import io.redspace.ironsspellbooks.capabilities.magic.CooldownInstance;
import io.redspace.ironsspellbooks.config.ServerConfigs;
import io.redspace.ironsspellbooks.network.SyncManaPacket;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * EI-managed musical cast lifecycle for the curated spells. Invokes the registered
 * native spell implementation <b>once per committed cast</b>, with per-cast scratch
 * {@link MagicData} and explicit lifecycle handling, leaving the performer's
 * ordinary casting session untouched.
 *
 * <p>Order (implementation handoff §6.2):
 * <ol>
 *   <li>server thread, performer, dimension and adapter checks (the scheduler already
 *       checked playing state, instrument binding, tier precedence, selection,
 *       switches, revision and EI cooldown eligibility);</li>
 *   <li>native registry resolution — never the "none" spell, identity verified —
 *       enable state, legal level, native casting restrictions;</li>
 *   <li>defer while the performer is casting an ordinary spell (never cancel it);</li>
 *   <li>immutable context + scratch MagicData, never a fake player and never the
 *       player's live MagicData;</li>
 *   <li>placement with performer target data (no raycast) and loaded-chunk checks;</li>
 *   <li>players: exactly one native {@code SpellPreCastEvent}; NPCs: one EI
 *       {@link PerformanceSpellCastEvent} — owners are never impersonated;</li>
 *   <li>players: exactly one {@code SpellOnCastEvent}; modified level/cost revalidated,
 *       geometry recomputed;</li>
 *   <li>commit reservation before side effects; resources charged once;</li>
 *   <li>native {@code onCast} inside the EI scope ({@code castSpell} is not also called);</li>
 *   <li>native cooldown helper for players; NPCs use EI's ledger;</li>
 *   <li>scratch data cleaned in {@code finally}; {@code onServerCastComplete} is not
 *       invoked (it resets the live casting state);</li>
 *   <li>structured outcome.</li>
 * </ol>
 *
 * <p>Cast sources: {@code CastSource.NONE} for players (instrument-funded, and the
 * explicit mana mode — NONE consumes no mana and checks no cooldown on its own, so
 * EI enforces both explicitly), {@code CastSource.MOB} for NPCs. Never SCROLL or
 * COMMAND.
 */
final class IronsCastExecutor {

    private IronsCastExecutor() {}

    static CastResult execute(PerformanceCastContext ctx, NativeSpellAdapter adapter) {
        LivingEntity caster = ctx.performer().entity();
        if (!(caster.level() instanceof ServerLevel level)) return unavailable("not server-side");
        if (!level.getServer().isSameThread()) return unavailable("off server thread");
        if (!level.dimension().equals(ctx.dimension())) return unavailable("dimension changed");
        if (!caster.isAlive()) return unavailable("performer not alive");

        // 2. Native registry resolution.
        AbstractSpell spell = SpellRegistry.getSpell(ctx.action().spellId());
        if (spell == null || spell == SpellRegistry.none()
                || !ctx.action().spellId().equals(spell.getSpellResource())) {
            return CastResult.of(CastOutcome.UNAVAILABLE, SpellAvailability.UNKNOWN_SPELL.translationKey(),
                    "spell " + ctx.action().spellId() + " not registered");
        }
        if (!adapter.permittedCastTypes().contains(spell.getCastType())) {
            return CastResult.of(CastOutcome.UNAVAILABLE, SpellAvailability.NO_ADAPTER.translationKey(),
                    "cast type " + spell.getCastType() + " not audited");
        }
        if (!spell.isEnabled()) {
            return CastResult.of(CastOutcome.UNAVAILABLE, SpellAvailability.SPELL_DISABLED.translationKey(),
                    "disabled in Iron's spell config");
        }
        int level0 = clamp(ctx.action().spellLevel(), spell.getMinLevel(), spell.getMaxLevel());

        ServerPlayer player = caster instanceof ServerPlayer sp ? sp : null;
        MagicData live = MagicData.getPlayerMagicData(caster);

        // 3. Never interrupt an ordinary cast.
        if (isCastingNatively(caster)) return CastResult.of(CastOutcome.DEFERRED);

        boolean manaMode = player != null && ctx.resourceMode() == SpellResourceMode.MANA_AND_INSTRUMENT;
        boolean creative = player != null && player.isCreative();
        boolean freeMana = creative && !ServerConfigs.CREATIVE_MANA_COST.get();
        boolean nativeCooldownApplies = player != null && ctx.respectSharedCooldowns()
                && !(creative && !ServerConfigs.CREATIVE_COOLDOWN.get());
        if (player != null) {
            io.redspace.ironsspellbooks.api.spells.CastResult nativeCheck =
                    spell.canBeCastedBy(level0, CastSource.NONE, live, player);
            if (!nativeCheck.isSuccess()) {
                return CastResult.of(CastOutcome.DENIED, CastOutcome.DENIED.translationKey(),
                        nativeCheck.message == null ? "native casting restriction" : nativeCheck.message.getString());
            }
            // CastSource.NONE does not check cooldowns or mana itself — check before posting cast events.
            if (nativeCooldownApplies && live.getPlayerCooldowns().isOnCooldown(spell)) {
                return CastResult.cooldown(nativeCooldownRemaining(live, spell));
            }
            if (manaMode && !freeMana && live.getMana() < spell.getManaCost(level0)) {
                return CastResult.of(CastOutcome.INSUFFICIENT_MANA);
            }
        }

        // 5. Placement: performer (or ground under it), loaded chunk, no raycast.
        Vec3 center = adapter.castCenter(level, caster);
        if (center == null) {
            return CastResult.of(CastOutcome.NO_TARGET, "spell.effectiveinstruments.outcome.no_ground", "no ground below performer");
        }
        if (!level.isLoaded(BlockPos.containing(center))) return unavailable("cast location not loaded");

        float radius = Math.min(adapter.nativeRadius(spell, level0, caster), ctx.radiusCap());
        List<AuraTargetResolver.Admitted> admitted =
                adapter.selectTargets(ctx.performer(), level, center, radius, ctx.profile());
        if (!adapter.useful(admitted)) return CastResult.of(CastOutcome.NO_TARGET);

        // 6-7. Native / EI pre-cast events, exactly once each.
        int finalLevel = level0;
        int manaCost = 0;
        if (player != null) {
            if (NeoForge.EVENT_BUS.post(new SpellPreCastEvent(player, spell.getSpellId(), level0,
                    spell.getSchoolType(), CastSource.NONE)).isCanceled()) {
                return CastResult.of(CastOutcome.CANCELLED);
            }
            SpellOnCastEvent onCast = new SpellOnCastEvent(player, spell.getSpellId(), level0,
                    spell.getManaCost(level0), spell.getSchoolType(), CastSource.NONE);
            NeoForge.EVENT_BUS.post(onCast);
            finalLevel = clamp(onCast.getSpellLevel(), spell.getMinLevel(), spell.getMaxLevel());
            manaCost = onCast.getManaCost();
            if (manaCost < 0) {
                IronsSpellProvider.debug("negative mana cost {} from SpellOnCastEvent rejected; using 0", manaCost);
                manaCost = 0;
            }
            if (finalLevel != level0) {
                // Level-dependent geometry is recomputed and the targets revalidated.
                radius = Math.min(adapter.nativeRadius(spell, finalLevel, caster), ctx.radiusCap());
                admitted = adapter.selectTargets(ctx.performer(), level, center, radius, ctx.profile());
                if (!adapter.useful(admitted)) return CastResult.of(CastOutcome.NO_TARGET);
            }
            if (manaMode && !freeMana && live.getMana() < manaCost) {
                return CastResult.of(CastOutcome.INSUFFICIENT_MANA);
            }
            if (!manaMode || freeMana) manaCost = 0;
            if (nativeCooldownApplies && live.getPlayerCooldowns().isOnCooldown(spell)) {
                return CastResult.cooldown(nativeCooldownRemaining(live, spell));
            }
            if (isCastingNatively(caster)) return CastResult.of(CastOutcome.DEFERRED);
        } else {
            if (NeoForge.EVENT_BUS.post(new PerformanceSpellCastEvent(caster, ctx.ownerUuid(), ctx.auraId(),
                    ctx.action().spellId(), level0, ctx.tier(), ctx.polarity())).isCanceled()) {
                return CastResult.of(CastOutcome.CANCELLED);
            }
        }

        // 8. Commit: reservation before any side effect, resources charged once.
        long now = ctx.gameTime();
        ctx.commitReservation().run();
        // Ends the performer's oldest field family first when at the family limit.
        IronsFieldRegistry.Family family = adapter.persistentField()
                ? IronsFieldRegistry.begin(ctx, adapter, adapter.fieldLifetimeTicks(spell, finalLevel, caster),
                        radius, center, now)
                : null;
        if (manaCost > 0) {
            live.setMana(Math.max(0, live.getMana() - manaCost));
            PacketDistributor.sendToPlayer(player, new SyncManaPacket(live));
        }

        Set<UUID> admittedIds = new HashSet<>();
        for (AuraTargetResolver.Admitted a : admitted) admittedIds.add(a.entity().getUUID());
        MagicData scratch = new MagicData(true);
        adapter.prepareScratch(scratch, caster);
        IronsCastScope.Scope scope = IronsCastScope.push(new IronsCastScope.Scope(IronsCastScope.Kind.CAST, family,
                caster, ctx.support(), admittedIds, null, adapter, !ctx.allowMobTransformations()));
        CastSource source = player != null ? CastSource.NONE : CastSource.MOB;
        try {
            // 9. The registered native implementation, once.
            spell.onCast(level, finalLevel, caster, source, scratch);
        } catch (Throwable t) {
            EffectiveInstrumentsMod.LOGGER.error("EI cast of {} by {} faulted inside native onCast; reservation kept",
                    spell.getSpellId(), caster.getName().getString(), t);
            if (family != null) IronsFieldRegistry.end(family, com.crims.effectiveinstruments.spell.StopReason.FAULT);
            return CastResult.of(CastOutcome.FAULT, CastOutcome.FAULT.translationKey(), t.getClass().getSimpleName());
        } finally {
            // 11. Scratch targeting data and scope are always cleaned.
            IronsCastScope.pop(scope);
            scratch.resetAdditionalCastData();
        }
        if (family != null && family.entities().isEmpty()) {
            // Nothing joined (e.g. blocked by the entity cap): the family is empty.
            IronsFieldRegistry.end(family, com.crims.effectiveinstruments.spell.StopReason.REMOVED);
        }

        // 10. Native shared cooldown for players (posts SpellCooldownAddedEvent, syncs).
        if (nativeCooldownApplies) {
            MagicHelper.MAGIC_MANAGER.addCooldown(player, spell, CastSource.NONE);
        }
        if (player != null) playFinishSoundToCaster(player, spell);
        IronsSpellProvider.debug("cast {} lvl {} by {} admitted={} radius={}", spell.getSpellId(), finalLevel,
                caster.getName().getString(), admitted.size(), radius);
        return CastResult.cast(admitted.size());
    }

    /** True while the entity casts an ordinary native spell. */
    static boolean isCastingNatively(LivingEntity entity) {
        try {
            if (entity instanceof IMagicEntity magic) return magic.isCasting();
            return MagicData.getPlayerMagicData(entity).isCasting();
        } catch (Throwable t) {
            return false;
        }
    }

    static int nativeCooldownRemaining(MagicData data, AbstractSpell spell) {
        CooldownInstance c = data.getPlayerCooldowns().getSpellCooldowns().get(spell.getSpellId());
        return c == null ? 0 : Math.max(0, c.getCooldownRemaining());
    }

    /**
     * {@code Player.playSound} skips the playing player; native casts send the caster a
     * client callback instead. EI plays the native finish sound to the caster once,
     * at a bounded volume, so a musical cast is audible without a second broadcast.
     */
    private static void playFinishSoundToCaster(ServerPlayer player, AbstractSpell spell) {
        Optional<SoundEvent> sound = spell.getCastFinishSound();
        if (sound.isEmpty()) return;
        player.connection.send(new ClientboundSoundPacket(Holder.direct(sound.get()), SoundSource.PLAYERS,
                player.getX(), player.getY(), player.getZ(), 0.8f, 1.0f, player.getRandom().nextLong()));
    }

    private static CastResult unavailable(String detail) {
        return CastResult.of(CastOutcome.UNAVAILABLE, SpellAvailability.PROVIDER_UNAVAILABLE.translationKey(), detail);
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
