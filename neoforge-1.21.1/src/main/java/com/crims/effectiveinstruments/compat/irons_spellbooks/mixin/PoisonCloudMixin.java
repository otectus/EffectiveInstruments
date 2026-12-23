package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsHookBridge;
import io.redspace.ironsspellbooks.entity.spells.AoeEntity;
import io.redspace.ironsspellbooks.entity.spells.poison_cloud.PoisonCloud;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Poison Cloud (child of an EI Poison Splash): every pulse re-evaluates targets,
 * so entrants on later ticks are filtered too. hurt + poison are both behind the
 * HEAD veto.
 */
@Mixin(value = PoisonCloud.class, remap = false)
public abstract class PoisonCloudMixin {

    @Inject(method = "applyEffect", at = @At("HEAD"), cancellable = true)
    private void effectiveinstruments$filter(LivingEntity target, CallbackInfo ci) {
        if (IronsHookBridge.onApplyEffectHead((AoeEntity) (Object) this, target)) ci.cancel();
    }
}
