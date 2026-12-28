package com.crims.effectiveinstruments.client;

import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.melody.HintVisibility;
import com.crims.effectiveinstruments.network.packet.PerformanceStatusS2CPacket;
import com.crims.effectiveinstruments.network.packet.PerformanceStatusS2CPacket.Phase;
import com.crims.effectiveinstruments.network.packet.SyncAuraCatalogS2CPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import javax.annotation.Nullable;

/**
 * 1.7.0 / 1.8.0: the player's own performance state from the server, rendered
 * as a compact accessible status line (HUD and under the selector) when
 * {@code overlay.showPerformanceStatus} is on.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientPerformanceStatus {

    @Nullable
    private static volatile PerformanceStatusS2CPacket last;

    public static void accept(PerformanceStatusS2CPacket msg) {
        last = msg.phase == Phase.IDLE ? null : msg;
    }

    public static void clear() {
        last = null;
    }

    /** Text for the indicator, or {@code null} when idle. */
    @Nullable
    public static Component line() {
        PerformanceStatusS2CPacket s = last;
        if (s == null) return null;
        Component aura = auraName(s);
        String polarity = s.offensive ? "▼" : "▲";
        MutableComponent text = switch (s.phase) {
            case PRACTICE -> Component.translatable("status.effectiveinstruments.practice").withStyle(ChatFormatting.GRAY);
            case WAITING -> Component.translatable("status.effectiveinstruments.waiting", aura,
                    s.threshold > 1 ? s.notes + "/" + s.threshold : "…").withStyle(ChatFormatting.YELLOW);
            case WAITING_PATTERN -> formatWaitingPattern(s, aura);
            case PATTERN_UNSUPPORTED -> Component.translatable("status.effectiveinstruments.pattern_unsupported")
                    .withStyle(ChatFormatting.GOLD);
            case ACTIVE -> Component.translatable("status.effectiveinstruments.active", polarity, aura, s.targets)
                    .withStyle(s.offensive ? ChatFormatting.RED : ChatFormatting.GREEN);
            case SUPPRESSED -> Component.translatable("status.effectiveinstruments.suppressed").withStyle(ChatFormatting.GOLD);
            case BROKEN -> Component.translatable("status.effectiveinstruments.broken").withStyle(ChatFormatting.DARK_RED);
            case DISABLED -> Component.translatable("status.effectiveinstruments.disabled").withStyle(ChatFormatting.DARK_GRAY);
            case NO_AURA -> Component.translatable("status.effectiveinstruments.no_aura").withStyle(ChatFormatting.GRAY);
            default -> null;
        };
        return text;
    }

    /**
     * Accessible per-note pattern progress using both shape ({@code ◆} matched,
     * {@code ◇} remaining) and numeric step text ({@code k/N}), plus next-note token
     * hint when server {@link HintVisibility} is {@link HintVisibility#FULL}.
     */
    private static MutableComponent formatWaitingPattern(PerformanceStatusS2CPacket s, Component aura) {
        BuffTier tier = s.mobile ? BuffTier.MOBILE : BuffTier.STATIONARY;
        HintVisibility vis = ClientAuraCatalog.hintVisibility(tier, s.instrumentId);
        if (s.threshold <= 0 || !vis.showsStepProgress()) {
            return (s.auraId != null
                    ? Component.translatable("status.effectiveinstruments.waiting_pattern_hidden", aura)
                    : Component.translatable("status.effectiveinstruments.waiting_pattern_any_hidden"))
                    .withStyle(ChatFormatting.AQUA);
        }
        int len = Math.min(12, Math.max(1, s.threshold));
        int matched = Math.max(0, Math.min(len, s.notes));
        StringBuilder shapes = new StringBuilder(len + 16);
        for (int i = 0; i < len; i++) {
            shapes.append(i < matched ? '◆' : '◇');
        }
        shapes.append(' ').append(matched).append('/').append(len);
        if (vis.transmitsNoteTokens() && s.auraId != null) {
            SyncAuraCatalogS2CPacket.PatternView pv = ClientAuraCatalog.pattern(tier, s.instrumentId, s.auraId);
            if (pv != null && matched < pv.notes().size()) {
                shapes.append(" · ").append(pv.notes().get(matched));
            }
        }
        if (s.auraId != null) {
            return Component.translatable("status.effectiveinstruments.waiting_pattern", aura, shapes.toString())
                    .withStyle(ChatFormatting.AQUA);
        }
        return Component.translatable("status.effectiveinstruments.waiting_pattern_any", shapes.toString())
                .withStyle(ChatFormatting.AQUA);
    }

    private static Component auraName(PerformanceStatusS2CPacket s) {
        if (s.auraId == null) return Component.literal("—");
        return ClientAuraCatalog.entry(s.auraId).map(e -> (Component) e.preset().displayName())
                .orElse(Component.literal(s.auraId));
    }

    private ClientPerformanceStatus() {}
}
