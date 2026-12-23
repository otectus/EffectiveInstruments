package com.crims.effectiveinstruments.client.event;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;

/**
 * Appends an {@code "Instrument Durability: <cur>/<max>"} line to the tooltip
 * of tracked instruments. Client-side only, Forge event bus.
 *
 * <p>No bar widget — Forge's {@code IClientItemExtensions.getDurabilityForDisplay}
 * can't be registered for foreign items, so a text line is the portable option.
 */
@net.neoforged.fml.common.EventBusSubscriber(modid = EffectiveInstrumentsMod.MODID, value = Dist.CLIENT)
public final class DurabilityTooltipHandler {

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        // Fail closed if SERVER config not loaded yet (world-menu tooltip,
        // REI/JEI item preview before world join, etc.).
        if (!InstrumentDurability.durabilityEnabled()) return;

        if (!InstrumentDurability.isTracked(event.getItemStack())) return;

        int current = InstrumentDurability.getCurrent(event.getItemStack());
        int max = InstrumentDurability.getMax(event.getItemStack());

        ChatFormatting valueColour = current <= 0
                ? ChatFormatting.RED
                : current <= max / 4
                        ? ChatFormatting.GOLD
                        : ChatFormatting.WHITE;

        MutableComponent line = Component.translatable("tooltip.effectiveinstruments.durability",
                        Component.literal(current + "/" + max).withStyle(valueColour))
                .withStyle(ChatFormatting.GRAY);

        event.getToolTip().add(line);

        if (current <= 0) {
            event.getToolTip().add(Component.translatable("tooltip.effectiveinstruments.durability.broken")
                    .withStyle(ChatFormatting.DARK_RED));
        }
        // 1.7.0 (handoff §6, §8A): the server's repair material and wear policy.
        net.minecraft.resources.Identifier id =
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem());
        com.crims.effectiveinstruments.config.InstrumentDurabilityConfig.Entry entry =
                id == null ? null : com.crims.effectiveinstruments.config.InstrumentDurabilityConfig.get(id);
        if (entry != null && entry.repairMaterial() != null) {
            net.minecraft.world.item.Item mat = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(entry.repairMaterial()).orElse(null);
            if (mat != null) {
                event.getToolTip().add(Component.translatable("tooltip.effectiveinstruments.durability.repair",
                        mat.getName(mat.getDefaultInstance()), entry.repairPerUnit()).withStyle(ChatFormatting.DARK_GRAY));
            }
        }
        var policy = com.crims.effectiveinstruments.client.ClientInstrumentData.policy();
        if (policy != null && event.getFlags().isAdvanced()) {
            event.getToolTip().add(Component.translatable("tooltip.effectiveinstruments.durability.policy",
                    policy.costPerNote(), policy.costPerMobilePulse(), policy.offensiveMultiplier(),
                    Component.translatable(policy.practiceWears() ? "tooltip.effectiveinstruments.yes"
                            : "tooltip.effectiveinstruments.no")).withStyle(ChatFormatting.DARK_GRAY));
        }

        // Aura-system hint. A lot of new players hold an instrument and never
        // discover the top-right aura selector; this one line closes the gap.
        event.getToolTip().add(Component.translatable("tooltip.effectiveinstruments.aura_hint")
                .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
    }

    private DurabilityTooltipHandler() {}
}
