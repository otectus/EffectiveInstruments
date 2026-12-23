package com.crims.effectiveinstruments.client;

import com.crims.effectiveinstruments.spell.SpellStatus;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Latest musical-spell status the server sent for the local player
 * ({@code SpellStatusS2CPacket}). The instrument overlays render
 * {@link #statusLine()}; when no instrument screen is open (e.g. Immersive
 * Melodies autoplay) state changes are shown once on the action bar instead —
 * never as repeated chat messages.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientSpellStatus {

    private static String auraId = "";
    private static SpellStatus status = SpellStatus.IDLE;
    private static int remainingTicks;
    private static String reasonKey = "";
    private static long receivedAtMillis;
    private static long lastActionBarMillis;
    @Nullable
    private static SpellStatus lastActionBarStatus;

    /** Minimum spacing of action-bar updates for an unchanged status. */
    static final long ACTION_BAR_SPACING_MILLIS = 3000;

    public static void accept(String aura, SpellStatus newStatus, int remaining, String reason, boolean mobile) {
        boolean changed = newStatus != status || !reason.equals(reasonKey) || !aura.equals(auraId);
        auraId = aura;
        status = newStatus;
        remainingTicks = remaining;
        reasonKey = reason == null ? "" : reason;
        receivedAtMillis = System.currentTimeMillis();
        if (!com.crims.effectiveinstruments.client.event.AuraOverlayInjector.anyOverlayOpen()) maybeActionBar(changed);
    }

    private static void maybeActionBar(boolean changed) {
        if (status == SpellStatus.IDLE || status == SpellStatus.READY) return;
        long now = System.currentTimeMillis();
        boolean spaced = now - lastActionBarMillis >= ACTION_BAR_SPACING_MILLIS;
        if (!(changed && status != lastActionBarStatus) && !spaced) return;
        // Cooldown refreshes would otherwise repaint every 2 s; show them only on change.
        if (!changed && status == SpellStatus.COOLDOWN) return;
        Component line = statusLine();
        if (line == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui == null) return;
        mc.gui.setOverlayMessage(line, false);
        lastActionBarMillis = now;
        lastActionBarStatus = status;
    }

    /** Text for the current status, or {@code null} when there is nothing to show. */
    @Nullable
    public static Component statusLine() {
        if (status == SpellStatus.IDLE) return null;
        int remaining = currentRemainingTicks();
        MutableComponent line = switch (status) {
            case PREPARING -> Component.translatable(status.translationKey(), seconds(remaining))
                    .withStyle(ChatFormatting.AQUA);
            case COOLDOWN -> Component.translatable(status.translationKey(), seconds(remaining))
                    .withStyle(ChatFormatting.GOLD);
            case READY -> Component.translatable(status.translationKey()).withStyle(ChatFormatting.GREEN);
            case NO_TARGETS -> Component.translatable(status.translationKey()).withStyle(ChatFormatting.YELLOW);
            case DENIED -> (reasonKey.isEmpty()
                    ? Component.translatable(status.translationKey())
                    : Component.translatable(reasonKey)).withStyle(ChatFormatting.RED);
            default -> Component.translatable(status.translationKey()).withStyle(ChatFormatting.GRAY);
        };
        return line;
    }

    public static SpellStatus status() {
        return status;
    }

    public static String auraId() {
        return auraId;
    }

    private static int currentRemainingTicks() {
        long elapsedTicks = (System.currentTimeMillis() - receivedAtMillis) / 50L;
        return (int) Math.max(0, remainingTicks - elapsedTicks);
    }

    private static String seconds(int ticks) {
        double s = ticks / 20.0;
        return s >= 10 ? String.format(Locale.ROOT, "%.0fs", s) : String.format(Locale.ROOT, "%.1fs", s);
    }

    public static void clear() {
        auraId = "";
        status = SpellStatus.IDLE;
        remainingTicks = 0;
        reasonKey = "";
        lastActionBarStatus = null;
    }

    private ClientSpellStatus() {}
}
