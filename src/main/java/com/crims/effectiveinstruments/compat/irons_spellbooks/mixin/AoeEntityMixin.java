package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsHookBridge;
import io.redspace.ironsspellbooks.entity.spells.AoeEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Pulse scope for EI-owned fields: every {@code checkHits} pulse of a tagged
 * AoeEntity recomputes EI's admitted set (fail closed when the family is no longer
 * valid). Untagged AoEs pass straight through.
 */
@Mixin(value = AoeEntity.class, remap = false)
public abstract class AoeEntityMixin {

    @Inject(method = "checkHits", at = @At("HEAD"), cancellable = true)
    private void effectiveinstruments$pulseHead(CallbackInfo ci) {
        if (IronsHookBridge.onCheckHitsHead((AoeEntity) (Object) this)) ci.cancel();
    }

    @Inject(method = "checkHits", at = @At("RETURN"))
    private void effectiveinstruments$pulseReturn(CallbackInfo ci) {
        IronsHookBridge.onCheckHitsReturn((AoeEntity) (Object) this);
    }
}
