package com.crims.effectiveinstruments.client;

import com.crims.effectiveinstruments.network.packet.PerformanceStatusS2CPacket;
import com.crims.effectiveinstruments.network.packet.PerformanceStatusS2CPacket.Phase;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import javax.annotation.Nullable;

/**
 * 1.7.0 (handoff §8A): the player's own performance state from the server, rendered
 * as a compact status line (HUD and under the selector) when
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

    private static Component auraName(PerformanceStatusS2CPacket s) {
        if (s.auraId == null) return Component.literal("—");
        return ClientAuraCatalog.entry(s.auraId).map(e -> (Component) e.preset().displayName())
                .orElse(Component.literal(s.auraId));
    }

    private ClientPerformanceStatus() {}
}
