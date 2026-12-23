package com.crims.effectiveinstruments.api.event;

import com.crims.effectiveinstruments.aura.Polarity;
import com.crims.effectiveinstruments.performer.PerformerTier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.event.entity.living.LivingEvent;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Posted on the Forge event bus immediately before Effective Instruments commits a
 * musical spell cast performed by a <b>non-player</b> performer (an NPC holding an
 * instrument). Cancel it to veto the cast: no mana, cooldown or native side effect
 * is applied, and the scheduler retries later on its bounded interval.
 *
 * <p>Player performers are not covered by this event — their casts post the
 * spell mod's own player pre-cast event instead (for Iron's Spells,
 * {@code SpellPreCastEvent} with {@code CastSource.NONE}), so existing protection
 * mods see a normal cast attempt. NPC casts never impersonate their owner.
 *
 * <p>Server thread only.
 */
public class PerformanceSpellCastEvent extends LivingEvent implements ICancellableEvent {
    @Nullable
    private final UUID ownerUuid;
    private final String auraId;
    private final ResourceLocation spellId;
    private final int spellLevel;
    private final PerformerTier tier;
    private final Polarity polarity;

    public PerformanceSpellCastEvent(LivingEntity performer, @Nullable UUID ownerUuid, String auraId,
                                     ResourceLocation spellId, int spellLevel, PerformerTier tier, Polarity polarity) {
        super(performer);
        this.ownerUuid = ownerUuid;
        this.auraId = auraId;
        this.spellId = spellId;
        this.spellLevel = spellLevel;
        this.tier = tier;
        this.polarity = polarity;
    }

    /** Controlling player of the performer, if any. */
    @Nullable
    public UUID getOwnerUuid() { return ownerUuid; }

    /** EI aura id being performed. */
    public String getAuraId() { return auraId; }

    /** Registry id of the native spell. */
    public ResourceLocation getSpellId() { return spellId; }

    /** Native level that will be cast. */
    public int getSpellLevel() { return spellLevel; }

    public PerformerTier getTier() { return tier; }

    public Polarity getPolarity() { return polarity; }
}
