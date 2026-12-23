package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsHookBridge;
import io.redspace.ironsspellbooks.spells.holy.FortifySpell;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Fortify: the recipient check in the per-target lambda uses EI's admitted set
 * during an EI cast, so the Fortify effect and its particles reach admitted allies
 * only. Native behavior elsewhere.
 */
@Mixin(value = FortifySpell.class, remap = false)
public abstract class FortifySpellMixin {

    @Redirect(method = "lambda$onCast$0", at = @At(value = "INVOKE",
            target = "Lio/redspace/ironsspellbooks/api/util/Utils;shouldHealEntity(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private boolean effectiveinstruments$recipient(LivingEntity healer, LivingEntity target) {
        return IronsHookBridge.shouldHeal(healer, target);
    }
}
