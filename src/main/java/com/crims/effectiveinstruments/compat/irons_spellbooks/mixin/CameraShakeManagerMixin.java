package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsHookBridge;
import io.redspace.ironsspellbooks.api.util.CameraShakeData;
import io.redspace.ironsspellbooks.api.util.CameraShakeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Presentation: camera shake started inside an EI scope is synced only to players
 * without EI reducedMotion. Outside EI scopes nothing changes.
 */
@Mixin(value = CameraShakeManager.class, remap = false)
public abstract class CameraShakeManagerMixin {

    @Inject(method = "addCameraShake", at = @At("HEAD"), cancellable = true)
    private static void effectiveinstruments$scopedShake(CameraShakeData data, CallbackInfo ci) {
        if (IronsHookBridge.onAddCameraShake(data)) ci.cancel();
    }
}
