package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsHookBridge;
import io.redspace.ironsspellbooks.spells.fire.HeatSurgeSpell;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.function.Predicate;

/**
 * HeatSurge: the native target list (already filtered by Iron's friendly-fire and
 * line-of-sight predicate) is restricted to EI's admitted set before the native
 * loop applies any effect. Outside an EI cast the list is returned unchanged.
 */
@Mixin(value = HeatSurgeSpell.class, remap = false)
public abstract class HeatSurgeSpellMixin {

    @Redirect(method = "onCast", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private List<Entity> effectiveinstruments$admittedTargets(Level level, Entity source, AABB box,
                                                              Predicate<? super Entity> predicate) {
        return IronsHookBridge.filterWaveTargets(level.getEntities(source, box, predicate), source);
    }
}
