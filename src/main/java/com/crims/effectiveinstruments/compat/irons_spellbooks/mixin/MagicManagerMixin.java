package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsHookBridge;
import io.redspace.ironsspellbooks.capabilities.magic.MagicManager;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Presentation: native particles emitted inside an EI scope are sent per player
 * honoring that player's EI particlesMode. Outside EI scopes nothing changes.
 */
@Mixin(value = MagicManager.class, remap = false)
public abstract class MagicManagerMixin {

    @Inject(method = "spawnParticles", at = @At("HEAD"), cancellable = true)
    private static void effectiveinstruments$scopedParticles(Level level, ParticleOptions particle, double x, double y,
                                                             double z, int count, double dx, double dy, double dz,
                                                             double speed, boolean force, CallbackInfo ci) {
        if (IronsHookBridge.onSpawnParticles(level, particle, x, y, z, count, dx, dy, dz, speed, force)) ci.cancel();
    }
}
