package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsHookBridge;
import io.redspace.ironsspellbooks.entity.spells.AoeEntity;
import io.redspace.ironsspellbooks.entity.spells.EarthquakeAoe;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Earthquake field: EarthquakeAoe.applyEffect calls hurt, then slowness and the
 * knock-up directly — the veto must run before all three, so it sits at HEAD.
 */
@Mixin(value = EarthquakeAoe.class, remap = false)
public abstract class EarthquakeAoeMixin {

    @Inject(method = "applyEffect", at = @At("HEAD"), cancellable = true)
    private void effectiveinstruments$filter(LivingEntity target, CallbackInfo ci) {
        if (IronsHookBridge.onApplyEffectHead((AoeEntity) (Object) this, target)) ci.cancel();
    }
}
