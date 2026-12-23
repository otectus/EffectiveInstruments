package com.crims.effectiveinstruments.client.widget;

import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.client.ClientAuraCatalog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared icon rendering for aura buttons. Spell auras show the native spell icon
 * by resource reference (never a copied texture) inside EI's polarity frame;
 * auras the server reports as unavailable are dimmed and red-framed.
 *
 * <p>Resource presence is resolved once per texture and cached — the 1.4.3 check
 * ran a resource-manager lookup every frame.
 */
public final class AuraIcons {

    private static final Map<Identifier, Boolean> PRESENT = new ConcurrentHashMap<>();

    public static void clearCache() {
        PRESENT.clear();
    }

    public static boolean present(@Nullable Identifier tex) {
        if (tex == null) return false;
        return PRESENT.computeIfAbsent(tex, t -> {
            try {
                return Minecraft.getInstance().getResourceManager().getResource(t).isPresent();
            } catch (Throwable ignored) {
                return false;
            }
        });
    }

    /** True when the server reports the aura cannot run. */
    public static boolean unavailable(AuraPreset preset) {
        return ClientAuraCatalog.entry(preset.id())
                .map(e -> !e.availability().available())
                .orElse(false);
    }

    /**
     * Draw the icon (or letter fallback) inside {@code x,y,w,h}. Returns true when a
     * texture was drawn.
     */
    public static boolean drawIcon(GuiGraphicsExtractor g, AuraPreset preset, int x, int y, int w, int h, boolean selected) {
        Identifier tex = selected && preset.selectedIconTexture() != null
                ? preset.selectedIconTexture() : preset.iconTexture();
        boolean spellIcon = tex != null && !"effectiveinstruments".equals(tex.getNamespace());
        boolean drew = false;
        if (present(tex)) {
            int size = Math.min(16, Math.min(w, h) - (spellIcon ? 2 : 0));
            int ix = x + (w - size) / 2;
            int iy = y + (h - size) / 2;
            try {
                g.blit(RenderPipelines.GUI_TEXTURED, tex, ix, iy, 0.0f, 0.0f, size, size, 16, 16, 16, 16);
                drew = true;
            } catch (Throwable ignored) {
                drew = false;
            }
        }
        if (!drew) {
            Font font = Minecraft.getInstance().font;
            String name = preset.displayName().getString();
            String letter = name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase();
            int letterColor = selected ? (0xFF000000 | (preset.color() & 0x00FFFFFF)) : 0xFFAAAAAA;
            g.text(font, letter, x + (w - font.width(letter)) / 2, y + (h - font.lineHeight) / 2,
                    letterColor, true);
        }
        if (spellIcon && drew) {
            // Native spell icons carry no EI polarity styling — frame them.
            frame(g, x, y, w, h, preset.isOffensive()
                    ? (selected ? 0xFFFF5555 : 0xFF992A2A)
                    : (selected ? 0xFF8CF08C : 0xFF2E8B2E));
        }
        if (unavailable(preset)) {
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xAA101010);
            frame(g, x, y, w, h, 0xFFCC2222);
            // Diagonal strike so the state reads without colour vision.
            for (int i = 1; i < Math.min(w, h) - 1; i++) {
                g.fill(x + i, y + i, x + i + 1, y + i + 1, 0xFFCC2222);
            }
        }
        return drew;
    }

    public static void frame(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    private AuraIcons() {}
}
