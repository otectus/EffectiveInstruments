package com.crims.effectiveinstruments.performer.ai;

import com.crims.effectiveinstruments.performer.EITags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * 1.7.0: goal for tag-driven performers ({@link com.crims.effectiveinstruments.performer.GenericPerformer}).
 *
 * <p>Enemy bards are allowed to perform while they have an attack target, as long as
 * the target is more than {@value #ENEMY_BARD_MIN_DISTANCE} blocks away: the bard
 * plays from the back line and its combat AI takes over again once the target
 * closes in (rechecked every scan interval) or it gets hurt.
 */
public final class GenericInstrumentGoal extends PlayInstrumentGoal {

    static final double ENEMY_BARD_MIN_DISTANCE = 8.0;

    public GenericInstrumentGoal(Mob mob) {
        super(mob, EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    protected boolean combatAllowsPerforming() {
        LivingEntity target = host.getTarget();
        if (target == null) return true;
        if (!EITags.is(host.getType(), EITags.ENEMY_BARD)) return false;
        return host.distanceToSqr(target) > ENEMY_BARD_MIN_DISTANCE * ENEMY_BARD_MIN_DISTANCE;
    }
}
