package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsHookBridge;
import io.redspace.ironsspellbooks.spells.holy.CleanseSpell;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Cleanse: the recipient check in the (static) per-target lambda uses EI's
 * admitted set during an EI cast; the native harmful-only removal and the
 * cleanse_immune tag are untouched.
 */
@Mixin(value = CleanseSpell.class, remap = false)
public abstract class CleanseSpellMixin {

    @Redirect(method = "lambda$onCast$1", at = @At(value = "INVOKE",
            target = "Lio/redspace/ironsspellbooks/api/util/Utils;shouldHealEntity(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private static boolean effectiveinstruments$recipient(LivingEntity healer, LivingEntity target) {
        return IronsHookBridge.shouldHeal(healer, target);
    }
}
