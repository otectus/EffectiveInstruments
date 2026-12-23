package com.crims.effectiveinstruments.event;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.config.InstrumentDurabilityConfig;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.AnvilUpdateEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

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
@Mod.EventBusSubscriber(bus = Mod.EventBusSubscriber.Bus.FORGE, modid = EffectiveInstrumentsMod.MODID)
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

        ResourceLocation leftId = ForgeRegistries.ITEMS.getKey(left.getItem());
        if (leftId == null) return;

        AnvilRepairMath.Repair repair = null;
        if (right.getItem() == left.getItem()) {
            int bonusPercent = EIServerConfig.safe(EIServerConfig.DURABILITY_ANVIL_REPAIR_BONUS_PERCENT, 12);
            repair = AnvilRepairMath.combine(max, current, InstrumentDurability.getCurrent(right), bonusPercent,
                    left.getBaseRepairCost(), right.getBaseRepairCost());
        } else {
            InstrumentDurabilityConfig.Entry entry = InstrumentDurabilityConfig.get(leftId);
            ResourceLocation rightId = ForgeRegistries.ITEMS.getKey(right.getItem());
            if (entry != null && entry.repairMaterial() != null && entry.repairMaterial().equals(rightId)) {
                repair = AnvilRepairMath.material(max, current, entry.repairPerUnit(), right.getCount(),
                        left.getBaseRepairCost());
            }
        }
        if (repair == null) return; // nothing gained: no recipe (vanilla decides the rest)

        // Keep every bit of the left stack (enchantments, third-party NBT, backend song
        // selection); the right stack's enchantments are not merged.
        ItemStack output = left.copy();
        applyRename(output, left, event.getName());
        setDurability(output, repair.newDurability());
        output.setRepairCost(repair.nextRepairCost());
        event.setOutput(output);
        event.setMaterialCost(repair.materialsUsed());
        event.setCost(repair.levelCost());
    }

    /** Vanilla rename semantics: a blank name clears a custom name, a new name sets it. */
    static void applyRename(ItemStack output, ItemStack left, @javax.annotation.Nullable String name) {
        if (name == null || name.isBlank()) {
            if (left.hasCustomHoverName()) output.resetHoverName();
        } else if (!name.equals(left.getHoverName().getString())) {
            output.setHoverName(net.minecraft.network.chat.Component.literal(name));
        }
    }

    private static void setDurability(ItemStack stack, int value) {
        CompoundTag tag = stack.getOrCreateTag();
        tag.putInt(InstrumentDurability.TAG_KEY, value);
    }

    private InstrumentAnvilHandler() {}
}
