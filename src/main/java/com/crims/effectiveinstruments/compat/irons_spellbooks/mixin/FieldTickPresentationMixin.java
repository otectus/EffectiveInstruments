package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsHookBridge;
import io.redspace.ironsspellbooks.entity.spells.EarthquakeAoe;
import io.redspace.ironsspellbooks.entity.spells.poison_cloud.PoisonSplash;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Presentation: an EI-owned Earthquake / Poison Splash ticks inside a presentation
 * scope, so its native tremor particles and camera shake honor each player's EI
 * particlesMode / reducedMotion. {@code tick} overrides {@code Entity.tick} and is
 * remapped via the refmap.
 */
@Mixin(value = {EarthquakeAoe.class, PoisonSplash.class}, remap = false)
public abstract class FieldTickPresentationMixin {

    @Inject(method = "tick", at = @At("HEAD"), remap = true)
    private void effectiveinstruments$tickHead(CallbackInfo ci) {
        IronsHookBridge.onFieldTickHead((Entity) (Object) this);
    }

    @Inject(method = "tick", at = @At("RETURN"), remap = true)
    private void effectiveinstruments$tickReturn(CallbackInfo ci) {
        IronsHookBridge.onFieldTickReturn((Entity) (Object) this);
    }
}
