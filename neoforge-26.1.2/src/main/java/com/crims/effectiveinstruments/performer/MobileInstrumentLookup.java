package com.crims.effectiveinstruments.performer;

import com.crims.effectiveinstruments.aura.MobileInstrumentAuraMapping;
import com.crims.effectiveinstruments.compat.TemporaryPropFilter;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesCompat;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * Generic mobile-instrument stack lookup for any {@link LivingEntity} —
 * player or NPC. Resolves a player's exact session-bound stack first (handling
 * dual identical hand stacks), then active IM playback stacks, then held mobile-
 * mapped items while excluding temporary display props.
 */
public final class MobileInstrumentLookup {

    public static ItemStack find(LivingEntity entity) {
        if (entity instanceof ServerPlayer sp) {
            ItemStack bound = ImmersiveMelodiesAuraHandler.boundPlayerStack(sp);
            if (bound != null && !bound.isEmpty()) return bound;
        }
        ImmersiveMelodiesCompat.HeldInstrument held = ImmersiveMelodiesCompat.findActivePlayingStack(entity);
        if (held != null) return held.stack();

        for (ItemStack stack : java.util.List.of(entity.getMainHandItem(), entity.getOffhandItem())) {
            if (stack.isEmpty() || TemporaryPropFilter.isTemporaryProp(stack)) continue;
            Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (itemId == null) continue;
            if (MobileInstrumentAuraMapping.hasMapping(itemId)) return stack;
        }
        return ItemStack.EMPTY;
    }

    private MobileInstrumentLookup() {}
}
