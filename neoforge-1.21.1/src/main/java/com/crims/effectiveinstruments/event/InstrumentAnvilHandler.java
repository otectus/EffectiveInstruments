package com.crims.effectiveinstruments.event;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.config.InstrumentDurabilityConfig;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AnvilUpdateEvent;

/**
 * Handles anvil repair for tracked instruments. Two paths:
 * <ul>
 *   <li><b>Combine two damaged copies</b> (left + right are the same instrument):
 *       output durability = min(max, leftCur + rightCur + bonus), where bonus is
 *       {@link EIServerConfig#DURABILITY_ANVIL_REPAIR_BONUS_PERCENT}% of max —
 *       mirrors vanilla tool behavior at 12%.</li>
 *   <li><b>Material repair</b> (right slot matches the instrument's configured
 *       {@code repairMaterial}): restore {@code repairPerUnit} durability per
 *       item consumed, up to what's needed to reach max.</li>
 * </ul>
 *
 * <p>1.7.0: arithmetic in {@link AnvilRepairMath} (widened, clamped once); prior
 * work on a combine is the larger of both inputs; clearing the name field removes a
 * custom name; a repair that gains nothing produces no recipe.
 *
 * <p>1.4.9 (RECS §2.4): both paths now follow vanilla's anvil-cost growth.
 * Each repair reads the stack's {@code RepairCost} NBT, computes the next
 * value via {@link AnvilMenu#calculateIncreasedRepairCost} ({@code prev*2+1}),
 * and writes it back on the output. Repeated repairs eventually become
 * "Too Expensive!" — same as vanilla tools — so instruments aren't
 * indefinitely cheap to maintain.
 *
 * <p>Registered manually from {@link com.crims.effectiveinstruments.EffectiveInstrumentsMod}
 * rather than via {@code @EventBusSubscriber} so the listener is bound to the
 * Forge event bus with a clear lifecycle. Same concurrency contract as other
 * Forge events — main thread only.
 */
@EventBusSubscriber(modid = EffectiveInstrumentsMod.MODID)
public final class InstrumentAnvilHandler {

    @SubscribeEvent
    public static void onAnvilUpdate(AnvilUpdateEvent event) {
        if (!InstrumentDurability.durabilityEnabled()) return;

        ItemStack left = event.getLeft();
        ItemStack right = event.getRight();
        if (left.isEmpty() || right.isEmpty()) return;
        if (!InstrumentDurability.isTracked(left)) return;

        int current = InstrumentDurability.getCurrent(left);
        int max = InstrumentDurability.getMax(left);
        if (current >= max) return; // full: leave the operation to vanilla (rename etc.)

        ResourceLocation leftId = BuiltInRegistries.ITEM.getKey(left.getItem());
        if (leftId == null) return;

        AnvilRepairMath.Repair repair = null;
        if (right.getItem() == left.getItem()) {
            int bonusPercent = EIServerConfig.safe(EIServerConfig.DURABILITY_ANVIL_REPAIR_BONUS_PERCENT, 12);
            repair = AnvilRepairMath.combine(max, current, InstrumentDurability.getCurrent(right), bonusPercent,
                    left.getOrDefault(DataComponents.REPAIR_COST, 0),
                    right.getOrDefault(DataComponents.REPAIR_COST, 0));
        } else {
            InstrumentDurabilityConfig.Entry entry = InstrumentDurabilityConfig.get(leftId);
            ResourceLocation rightId = BuiltInRegistries.ITEM.getKey(right.getItem());
            if (entry != null && entry.repairMaterial() != null && entry.repairMaterial().equals(rightId)) {
                repair = AnvilRepairMath.material(max, current, entry.repairPerUnit(), right.getCount(),
                        left.getOrDefault(DataComponents.REPAIR_COST, 0));
            }
        }
        if (repair == null) return; // nothing gained: no recipe (vanilla decides the rest)

        ItemStack output = left.copy();
        applyRename(output, left, event.getName());
        InstrumentDurability.set(output, repair.newDurability());
        output.set(DataComponents.REPAIR_COST, repair.nextRepairCost());
        event.setOutput(output);
        event.setMaterialCost(repair.materialsUsed());
        event.setCost(repair.levelCost());
    }

    /** Vanilla rename semantics: a blank name clears a custom name, a new name sets it. */
    static void applyRename(ItemStack output, ItemStack left, @javax.annotation.Nullable String name) {
        if (name == null || name.isBlank()) {
            if (left.has(DataComponents.CUSTOM_NAME)) output.remove(DataComponents.CUSTOM_NAME);
        } else if (!name.equals(left.getHoverName().getString())) {
            output.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        }
    }

    private InstrumentAnvilHandler() {}
}
