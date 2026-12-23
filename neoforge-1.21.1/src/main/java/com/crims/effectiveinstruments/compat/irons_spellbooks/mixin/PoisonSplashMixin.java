package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsHookBridge;
import io.redspace.ironsspellbooks.entity.spells.AoeEntity;
import io.redspace.ironsspellbooks.entity.spells.poison_cloud.PoisonSplash;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Poison Splash: the splash pulse is restricted like any owned field, and its
 * delayed child (PoisonCloud) is created inside a child-spawn scope so it joins
 * the same EI family instead of appearing as an untracked native cloud.
 */
@Mixin(value = PoisonSplash.class, remap = false)
public abstract class PoisonSplashMixin {

    @Inject(method = "applyEffect", at = @At("HEAD"), cancellable = true)
    private void effectiveinstruments$filter(LivingEntity target, CallbackInfo ci) {
        if (IronsHookBridge.onApplyEffectHead((AoeEntity) (Object) this, target)) ci.cancel();
    }

    @Inject(method = "createPoisonCloud", at = @At("HEAD"))
    private void effectiveinstruments$childHead(CallbackInfo ci) {
        IronsHookBridge.onCreateChildHead((AoeEntity) (Object) this);
    }

    @Inject(method = "createPoisonCloud", at = @At("RETURN"))
    private void effectiveinstruments$childReturn(CallbackInfo ci) {
        IronsHookBridge.onCreateChildReturn((AoeEntity) (Object) this);
    }
}
