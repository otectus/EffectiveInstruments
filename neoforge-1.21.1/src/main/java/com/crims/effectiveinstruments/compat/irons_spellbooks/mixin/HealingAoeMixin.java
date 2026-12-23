package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsHookBridge;
import io.redspace.ironsspellbooks.entity.spells.AoeEntity;
import io.redspace.ironsspellbooks.entity.spells.HealingAoe;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Healing Circle field: EI-owned circles heal only admitted targets; their
 * relationship check uses the admitted set (native relation or a verified EI
 * ally). Outside an EI scope the redirect calls the native method unchanged.
 */
@Mixin(value = HealingAoe.class, remap = false)
public abstract class HealingAoeMixin {

    @Inject(method = "applyEffect", at = @At("HEAD"), cancellable = true)
    private void effectiveinstruments$filter(LivingEntity target, CallbackInfo ci) {
        if (IronsHookBridge.onApplyEffectHead((AoeEntity) (Object) this, target)) ci.cancel();
    }

    @Redirect(method = "applyEffect", at = @At(value = "INVOKE",
            target = "Lio/redspace/ironsspellbooks/api/util/Utils;shouldHealEntity(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private boolean effectiveinstruments$relationship(LivingEntity healer, LivingEntity target) {
        return IronsHookBridge.shouldHeal(healer, target);
    }
}
