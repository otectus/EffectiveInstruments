package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsHookBridge;
import io.redspace.ironsspellbooks.spells.lightning.ShockwaveSpell;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.function.Predicate;

/**
 * Shockwave: the native target list is restricted to EI's admitted set, and the
 * creeper-charging {@code thunderHit} in the per-target lambda is skipped for EI
 * casts unless {@code ironsSpellbooks.allowMobTransformations} is on. Ordinary
 * Iron's Shockwave casts (no EI scope) still charge creepers.
 */
@Mixin(value = ShockwaveSpell.class, remap = false)
public abstract class ShockwaveSpellMixin {

    @Redirect(method = "onCast", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private List<Entity> effectiveinstruments$admittedTargets(Level level, Entity source, AABB box,
                                                              Predicate<? super Entity> predicate) {
        return IronsHookBridge.filterWaveTargets(level.getEntities(source, box, predicate), source);
    }

    @Redirect(method = "lambda$onCast$1", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/entity/monster/Creeper;thunderHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LightningBolt;)V"))
    private void effectiveinstruments$thunderHit(Creeper creeper, ServerLevel level, LightningBolt bolt) {
        if (IronsHookBridge.suppressThunderHit()) return;
        creeper.thunderHit(level, bolt);
    }
}
