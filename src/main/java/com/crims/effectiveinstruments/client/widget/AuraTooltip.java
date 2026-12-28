package com.crims.effectiveinstruments.client.widget;

import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.client.ClientAuraCatalog;
import com.crims.effectiveinstruments.melody.ActivationPolicy;
import com.crims.effectiveinstruments.melody.HintVisibility;
import com.crims.effectiveinstruments.network.packet.SyncAuraCatalogS2CPacket;
import com.crims.effectiveinstruments.spell.SpellAvailability;
import com.crims.effectiveinstruments.spell.SpellResourceMode;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Tooltip text for one aura button, shared by the stationary selector and the
 * Immersive Melodies overlay. Includes 1.8.0 melodic pattern invocation hints
 * filtered by server {@link HintVisibility}.
 */
@OnlyIn(Dist.CLIENT)
public final class AuraTooltip {

    public static List<Component> lines(AuraPreset preset) {
        return lines(preset, null, null);
    }

    public static List<Component> lines(AuraPreset preset, @Nullable BuffTier tier, @Nullable ResourceLocation instrumentId) {
        List<Component> lines = new ArrayList<>();
        Optional<ClientAuraCatalog.Entry> entry = ClientAuraCatalog.entry(preset.id());
        SyncAuraCatalogS2CPacket.SpellView spell = entry.map(ClientAuraCatalog.Entry::spell).orElse(null);
        boolean isSpell = entry.map(ClientAuraCatalog.Entry::isSpell).orElse(preset.isSpell());

        lines.add(title(preset, spell));
        if (preset.isOffensive()) {
            lines.add(Component.translatable("tooltip.effectiveinstruments.offensive_aura").withStyle(ChatFormatting.RED));
        }
        String desc = preset.description().getString();
        if (!desc.isEmpty()) lines.add(preset.description().copy().withStyle(ChatFormatting.WHITE));

        if (tier != null && instrumentId != null) {
            appendPatternTooltip(lines, tier, instrumentId, preset.id());
        }

        if (isSpell) {
            SpellAvailability availability = entry.map(ClientAuraCatalog.Entry::availability)
                    .orElse(SpellAvailability.PROVIDER_UNAVAILABLE);
            if (spell != null) {
                lines.add(Component.translatable("tooltip.effectiveinstruments.spell.stats",
                        spell.level(), oneDecimal(spell.nativeRadius()), seconds(spell.cooldownTicks()),
                        seconds(spell.castTicks())).withStyle(ChatFormatting.GRAY));
                if (spell.fieldDurationTicks() > 0) {
                    lines.add(Component.translatable("tooltip.effectiveinstruments.spell.field",
                            seconds(spell.fieldDurationTicks())).withStyle(ChatFormatting.GRAY));
                }
                if (ClientAuraCatalog.resourceMode() == SpellResourceMode.MANA_AND_INSTRUMENT) {
                    lines.add(Component.translatable("tooltip.effectiveinstruments.spell.cost_mana", spell.manaCost())
                            .withStyle(ChatFormatting.BLUE));
                } else {
                    lines.add(Component.translatable("tooltip.effectiveinstruments.spell.cost_instrument")
                            .withStyle(ChatFormatting.BLUE));
                }
            }
            if (!availability.available()) {
                lines.add(Component.translatable(availability.translationKey()).withStyle(ChatFormatting.RED));
            }
            lines.add(Component.translatable("tooltip.effectiveinstruments.spell.persistence")
                    .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
            if (spell != null && spell.fieldDurationTicks() > 0) {
                lines.add(Component.translatable("tooltip.effectiveinstruments.spell.field_placement")
                        .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
            }
        } else {
            StringBuilder effectsLine = new StringBuilder();
            for (AuraPreset.EffectEntry e : preset.effects()) {
                if (effectsLine.length() > 0) effectsLine.append(", ");
                effectsLine.append(e.effect().getDisplayName().getString())
                        .append(' ').append(roman(e.amplifier() + 1));
            }
            if (effectsLine.length() > 0) {
                lines.add(Component.literal(effectsLine.toString()).withStyle(ChatFormatting.GRAY));
            }
        }
        return lines;
    }

    static void appendPatternTooltip(List<Component> lines, BuffTier tier,
                                     ResourceLocation instrumentId, String auraId) {
        ActivationPolicy pol = ClientAuraCatalog.activationPolicy(tier, instrumentId);
        if (!pol.requiresPattern()) return;
        String modeKey = pol == ActivationPolicy.PATTERN_SELECTS_AURA
                ? "tooltip.effectiveinstruments.pattern.policy_selects"
                : "tooltip.effectiveinstruments.pattern.policy_selected";
        lines.add(Component.translatable(modeKey).withStyle(ChatFormatting.DARK_AQUA));
        HintVisibility vis = ClientAuraCatalog.hintVisibility(tier, instrumentId);
        SyncAuraCatalogS2CPacket.PatternView pv = ClientAuraCatalog.pattern(tier, instrumentId, auraId);
        if (vis == HintVisibility.FULL && pv != null && !pv.notes().isEmpty()) {
            lines.add(Component.translatable("tooltip.effectiveinstruments.pattern.notes",
                    pv.notes().size(), String.join(" → ", pv.notes())).withStyle(ChatFormatting.AQUA));
        } else if (vis == HintVisibility.PROGRESS_ONLY && pv != null && pv.length() > 0) {
            lines.add(Component.translatable("tooltip.effectiveinstruments.pattern.progress_only",
                    pv.length()).withStyle(ChatFormatting.AQUA));
        } else if (vis == HintVisibility.HIDDEN) {
            lines.add(Component.translatable("tooltip.effectiveinstruments.pattern.hidden")
                    .withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.ITALIC));
        }
    }

    /** "Musical Name — Spell" for spell auras, the musical name otherwise. */
    public static Component title(AuraPreset preset, SyncAuraCatalogS2CPacket.SpellView spell) {
        if (spell == null) return preset.displayName();
        MutableComponent t = Component.translatable("aura.effectiveinstruments.spell_title",
                preset.displayName(), Component.translatable(spell.nameKey()));
        return t;
    }

    private static String seconds(int ticks) {
        double s = ticks / 20.0;
        return s == Math.rint(s) ? String.format(Locale.ROOT, "%.0f", s) : String.format(Locale.ROOT, "%.1f", s);
    }

    private static String oneDecimal(float f) {
        return f == Math.rint(f) ? String.format(Locale.ROOT, "%.0f", f) : String.format(Locale.ROOT, "%.1f", f);
    }

    static String roman(int num) {
        return switch (num) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> String.valueOf(num);
        };
    }

    private AuraTooltip() {}
}
