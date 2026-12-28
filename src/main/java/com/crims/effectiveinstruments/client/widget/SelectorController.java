package com.crims.effectiveinstruments.client.widget;

import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.SelectionMode;
import com.crims.effectiveinstruments.aura.SelectionRules;
import com.crims.effectiveinstruments.client.ClientAuraCatalog;
import com.crims.effectiveinstruments.config.EIClientConfig;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import com.crims.effectiveinstruments.network.packet.SelectAuraC2SPacket;
import com.crims.effectiveinstruments.network.packet.SyncAuraSelectionS2CPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.7.0 (handoff §6 "Selector consistency", "UI and diagnostics"): one selector model
 * shared by the stationary widget and the Immersive Melodies render overlay.
 *
 * <ul>
 *   <li>Three distinct meanings: <b>Default</b> (follow the instrument's mapped
 *       default), <b>Off</b> (practice — play without an aura) and an explicit aura.
 *       Clicking the selected aura again does nothing; it never silently falls back.</li>
 *   <li>Only choices the server accepts are offered ({@link ClientAuraCatalog#allowed}).
 *       What is shown as selected always comes from the server's reply; a rejected
 *       click reverts.</li>
 *   <li>Keyboard: Alt+← / Alt+→ move the focus (narrated), Alt+Enter or Alt+Space
 *       chooses, Alt+PgUp / Alt+PgDn change page. The Alt modifier keeps note keys
 *       free for playing. The focused choice has a visible ring and its tooltip.</li>
 *   <li>Long lists are paged ({@code overlay.maxRows}); scale, compact mode and the
 *       tooltip toggle apply to both paths. Polarity is shown by shape (▲ support,
 *       ▼ offensive) as well as colour.</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class SelectorController {

    /** One selectable tile. */
    public record Choice(SelectionMode mode, @Nullable AuraPreset preset) {
        boolean matches(SelectionMode m, @Nullable String auraId) {
            if (mode != m) return false;
            return mode != SelectionMode.EXPLICIT || (preset != null && preset.id().equals(auraId));
        }
    }

    private final BuffTier tier;
    @Nullable private final ResourceLocation instrumentId;
    private final List<Choice> choices = new ArrayList<>();
    private SelectionMode mode = SelectionMode.DEFAULT;
    @Nullable private String explicitId;
    @Nullable private String runningAuraId;
    private SelectionRules.Reason reason = SelectionRules.Reason.DEFAULT;
    private int focus = -1;
    private int page = 0;
    private boolean mapped;

    // layout
    private int x, y, width, height, tile, gap, perRow, perPage, pages, lastScreenWidth;
    private final List<int[]> rects = new ArrayList<>(); // visible tiles: x,y,w,h,choiceIndex
    @Nullable private int[] prevRect, nextRect;

    public SelectorController(BuffTier tier, @Nullable ResourceLocation instrumentId) {
        this.tier = tier;
        this.instrumentId = instrumentId;
        rebuild();
    }

    public BuffTier tier() {
        return tier;
    }

    @Nullable
    public ResourceLocation instrumentId() {
        return instrumentId;
    }

    /** Recompute the offered choices from the server catalog. */
    public void rebuild() {
        choices.clear();
        mapped = ClientAuraCatalog.isMapped(tier, instrumentId);
        if (mapped) choices.add(new Choice(SelectionMode.DEFAULT, ClientAuraCatalog.mappedDefault(tier, instrumentId)));
        choices.add(new Choice(SelectionMode.OFF, null));
        for (AuraPreset p : ClientAuraCatalog.allowed(tier, instrumentId)) choices.add(new Choice(SelectionMode.EXPLICIT, p));
        if (focus >= choices.size()) focus = choices.size() - 1;
    }

    /** Whether there is anything worth showing (at least one aura besides Off). */
    public boolean hasChoices() {
        return choices.size() > 1;
    }

    /** Authoritative state from the server. */
    public void accept(SyncAuraSelectionS2CPacket msg) {
        if (msg.tier != tier) return;
        if (instrumentId != null && msg.instrumentId != null && !instrumentId.equals(msg.instrumentId)) return;
        mode = msg.mode;
        runningAuraId = msg.auraId;
        explicitId = msg.mode == SelectionMode.EXPLICIT ? msg.auraId : null;
        reason = msg.reason;
    }

    public void layout(int screenWidth) {
        this.lastScreenWidth = screenWidth;
        double scale = overlayScaleSafe();
        boolean compact = compactModeSafe();
        int base = compact ? 14 : 18;
        tile = Math.max(10, (int) Math.round(base * scale));
        gap = Math.max(1, (int) Math.round((compact ? 2 : 3) * scale));
        int maxRowWidth = (int) (screenWidth * 0.6);
        perRow = Math.max(1, Math.min(choices.size(), (maxRowWidth + gap) / (tile + gap)));
        int maxRows = maxRowsSafe();
        int capacity = perRow * maxRows;
        if (choices.size() > capacity) {
            perPage = Math.max(1, capacity - 2); // reserve two tiles for ‹ ›
        } else {
            perPage = capacity;
        }
        pages = Math.max(1, (choices.size() + perPage - 1) / perPage);
        if (page >= pages) page = pages - 1;
        int shown = Math.min(perPage, choices.size() - page * perPage) + (pages > 1 ? 2 : 0);
        int rows = Math.max(1, (shown + perRow - 1) / perRow);
        int cols = Math.min(perRow, shown);
        width = cols * tile + (cols - 1) * gap;
        height = rows * tile + (rows - 1) * gap;
        x = screenWidth - width - 6;
        y = 6;
        rects.clear();
        prevRect = nextRect = null;
        int slot = 0;
        if (pages > 1) {
            prevRect = rect(slot++);
        }
        for (int i = page * perPage; i < Math.min(choices.size(), (page + 1) * perPage); i++) {
            int[] r = rect(slot++);
            rects.add(new int[]{r[0], r[1], r[2], r[3], i});
        }
        if (pages > 1) nextRect = rect(slot);
    }

    private int[] rect(int slot) {
        int col = slot % perRow, row = slot / perRow;
        return new int[]{x + col * (tile + gap), y + row * (tile + gap), tile, tile};
    }

    public int x() { return x; }
    public int y() { return y; }
    public int width() { return width; }
    public int height() { return height; }

    // --- Rendering ---------------------------------------------------------------

    public void render(GuiGraphics g, int mouseX, int mouseY) {
        Font font = Minecraft.getInstance().font;
        Choice hovered = null;
        for (int[] r : rects) {
            Choice c = choices.get(r[4]);
            boolean selected = c.matches(mode, explicitId);
            boolean focused = r[4] == focus;
            boolean over = inside(r, mouseX, mouseY);
            drawChoice(g, font, c, r[0], r[1], r[2], selected, focused, over);
            if (over) hovered = c;
        }
        if (prevRect != null) drawArrow(g, font, prevRect, "‹", page > 0);
        if (nextRect != null) drawArrow(g, font, nextRect, "›", page < pages - 1);
        if (!EIClientConfig.SHOW_TOOLTIPS.get()) return;
        Choice tip = hovered != null ? hovered : (focus >= 0 && focus < choices.size() ? choices.get(focus) : null);
        if (tip != null && (hovered != null || focus >= 0)) {
            int tx = hovered != null ? mouseX : x;
            int ty = hovered != null ? mouseY : y + height + 14;
            g.renderComponentTooltip(font, tooltip(tip), tx, ty);
        }
    }

    private void drawChoice(GuiGraphics g, Font font, Choice c, int x, int y, int s, boolean selected,
                            boolean focused, boolean hovered) {
        if (c.mode() == SelectionMode.EXPLICIT && c.preset() != null) {
            AuraPreset p = c.preset();
            int bg = selected ? 0xAA000000 | (p.color() & 0xFFFFFF) : hovered ? 0x66000000 | (p.color() & 0xFFFFFF) : 0x44000000;
            g.fill(x, y, x + s, y + s, bg);
            AuraIcons.drawIcon(g, p, x, y, s, s, selected);
            int border = p.isOffensive() ? (selected ? 0xFFFF5555 : 0xFF882222) : (selected ? 0xFFFFFFFF : 0xFF666666);
            AuraIcons.frame(g, x, y, s, s, border);
            // Polarity by shape, not only colour.
            g.drawString(font, p.isOffensive() ? "▼" : "▲", x + s - 6, y + s - 8, p.isOffensive() ? 0xFFFF6666 : 0xFF88FF88, true);
        } else {
            boolean off = c.mode() == SelectionMode.OFF;
            g.fill(x, y, x + s, y + s, selected ? 0xCC303030 : hovered ? 0x88303030 : 0x55202020);
            AuraIcons.frame(g, x, y, s, s, selected ? 0xFFFFFFFF : 0xFF777777);
            String label = off ? "∅" : "D";
            g.drawString(font, label, x + (s - font.width(label)) / 2, y + (s - 8) / 2, off ? 0xFFBBBBBB : 0xFFFFE08A, true);
        }
        if (selected) ring(g, x - 1, y - 1, s + 2, 0xFFAAFF88);
        if (focused) ring(g, x - 2, y - 2, s + 4, 0xFFFFFF55);
    }

    private static void drawArrow(GuiGraphics g, Font font, int[] r, String label, boolean enabled) {
        g.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], 0x55202020);
        AuraIcons.frame(g, r[0], r[1], r[2], r[3], enabled ? 0xFFAAAAAA : 0xFF444444);
        g.drawString(font, label, r[0] + (r[2] - font.width(label)) / 2, r[1] + (r[3] - 8) / 2,
                enabled ? 0xFFFFFFFF : 0xFF555555, true);
    }

    private static void ring(GuiGraphics g, int x, int y, int s, int color) {
        g.fill(x, y, x + s, y + 1, color);
        g.fill(x, y + s - 1, x + s, y + s, color);
        g.fill(x, y, x + 1, y + s, color);
        g.fill(x + s - 1, y, x + s, y + s, color);
    }

    private List<Component> tooltip(Choice c) {
        List<Component> lines = new ArrayList<>();
        com.crims.effectiveinstruments.melody.ActivationPolicy pol = ClientAuraCatalog.activationPolicy(tier, instrumentId);
        switch (c.mode()) {
            case DEFAULT -> {
                lines.add(Component.translatable("selector.effectiveinstruments.default").withStyle(ChatFormatting.YELLOW));
                if (c.preset() != null) {
                    lines.add(Component.translatable("selector.effectiveinstruments.default.detail", c.preset().displayName())
                            .withStyle(ChatFormatting.GRAY));
                    if (instrumentId != null && pol.requiresPattern()) {
                        AuraTooltip.appendPatternTooltip(lines, tier, instrumentId, c.preset().id());
                    }
                }
            }
            case OFF -> {
                lines.add(Component.translatable("selector.effectiveinstruments.off").withStyle(ChatFormatting.WHITE));
                lines.add(Component.translatable("selector.effectiveinstruments.off.detail").withStyle(ChatFormatting.GRAY));
            }
            case EXPLICIT -> {
                if (c.preset() != null) lines.addAll(AuraTooltip.lines(c.preset(), tier, instrumentId));
            }
        }
        if (!mapped && c.mode() != SelectionMode.OFF) {
            lines.add(Component.translatable("selector.effectiveinstruments.unmapped").withStyle(ChatFormatting.DARK_GRAY));
        }
        return lines;
    }

    /** The status-line explanation of the server's current outcome, or {@code null}. */
    @Nullable
    public Component reasonLine() {
        return switch (reason) {
            case SAVED_CHOICE_UNAVAILABLE -> Component.translatable("selector.effectiveinstruments.reason.saved_unavailable")
                    .withStyle(ChatFormatting.GOLD);
            case DEFAULT_UNAVAILABLE -> Component.translatable("selector.effectiveinstruments.reason.default_unavailable")
                    .withStyle(ChatFormatting.GOLD);
            case NO_MAPPING -> Component.translatable("selector.effectiveinstruments.reason.no_mapping")
                    .withStyle(ChatFormatting.GRAY);
            default -> null;
        };
    }

    // --- Input -------------------------------------------------------------------------

    /** Mouse click; true when consumed. */
    public boolean click(double mx, double my, int button) {
        if (button != 0) return false;
        if (prevRect != null && inside(prevRect, mx, my)) {
            if (page > 0) {
                page--;
                if (lastScreenWidth > 0) layout(lastScreenWidth);
            }
            return true;
        }
        if (nextRect != null && inside(nextRect, mx, my)) {
            if (page < pages - 1) {
                page++;
                if (lastScreenWidth > 0) layout(lastScreenWidth);
            }
            return true;
        }
        for (int[] r : rects) {
            if (inside(r, mx, my)) {
                focus = r[4];
                choose(choices.get(r[4]));
                return true;
            }
        }
        return false;
    }

    /** Keyboard (Alt held); true when consumed. */
    public boolean key(int key, int modifiers) {
        if ((modifiers & GLFW.GLFW_MOD_ALT) == 0 || choices.isEmpty()) return false;
        switch (key) {
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_UP -> moveFocus(-1);
            case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_DOWN -> moveFocus(1);
            case GLFW.GLFW_KEY_PAGE_UP -> {
                if (page > 0) {
                    page--;
                    if (lastScreenWidth > 0) layout(lastScreenWidth);
                }
            }
            case GLFW.GLFW_KEY_PAGE_DOWN -> {
                if (page < pages - 1) {
                    page++;
                    if (lastScreenWidth > 0) layout(lastScreenWidth);
                }
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE -> {
                if (focus >= 0) choose(choices.get(focus));
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private void moveFocus(int delta) {
        focus = focus < 0 ? (delta > 0 ? 0 : choices.size() - 1) : Math.floorMod(focus + delta, choices.size());
        if (perPage > 0) {
            int nextPage = focus / perPage;
            if (nextPage != page) {
                page = nextPage;
                if (lastScreenWidth > 0) layout(lastScreenWidth);
            }
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getNarrator() != null) {
            mc.getNarrator().sayNow(narration(focus));
        }
    }

    private static double overlayScaleSafe() {
        return EIClientConfig.SPEC.isLoaded() ? EIClientConfig.OVERLAY_SCALE.get() : EIClientConfig.OVERLAY_SCALE.getDefault();
    }

    private static boolean compactModeSafe() {
        return EIClientConfig.SPEC.isLoaded() ? EIClientConfig.COMPACT_MODE.get() : EIClientConfig.COMPACT_MODE.getDefault();
    }

    private static int maxRowsSafe() {
        return EIClientConfig.SPEC.isLoaded() ? EIClientConfig.MAX_ROWS.get() : EIClientConfig.MAX_ROWS.getDefault();
    }

    public int page() { return page; }

    public int pages() { return pages; }

    public List<Integer> visibleChoiceIndices() {
        List<Integer> out = new ArrayList<>(rects.size());
        for (int[] r : rects) out.add(r[4]);
        return List.copyOf(out);
    }

    @Nullable
    public int[] prevRect() {
        return prevRect == null ? null : prevRect.clone();
    }

    @Nullable
    public int[] nextRect() {
        return nextRect == null ? null : nextRect.clone();
    }

    /** Narration for one choice: name, selected state, position, and visible pattern notes when active. */
    public Component narration(int index) {
        Choice c = choices.get(index);
        Component name = switch (c.mode()) {
            case DEFAULT -> Component.translatable("selector.effectiveinstruments.default");
            case OFF -> Component.translatable("selector.effectiveinstruments.off");
            case EXPLICIT -> c.preset() == null ? Component.empty() : Component.translatable(
                    c.preset().isOffensive() ? "narration.effectiveinstruments.offensive" : "narration.effectiveinstruments.support",
                    c.preset().displayName());
        };
        boolean selected = c.matches(mode, explicitId);
        net.minecraft.network.chat.MutableComponent base = Component.translatable(
                selected ? "narration.effectiveinstruments.choice.selected" : "narration.effectiveinstruments.choice",
                name, index + 1, choices.size());
        if (c.preset() != null && instrumentId != null
                && ClientAuraCatalog.activationPolicy(tier, instrumentId).requiresPattern()
                && ClientAuraCatalog.hintVisibility(tier, instrumentId).transmitsNoteTokens()) {
            var pv = ClientAuraCatalog.pattern(tier, instrumentId, c.preset().id());
            if (pv != null && !pv.notes().isEmpty()) {
                base.append(". ").append(Component.translatable("tooltip.effectiveinstruments.pattern.notes",
                        pv.notes().size(), String.join(" ", pv.notes())));
            }
        }
        return base;
    }

    public int focusIndex() {
        return focus;
    }

    private void choose(Choice c) {
        if (c.matches(mode, explicitId)) return; // already selected: no accidental fallback
        Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0f));
        EIPacketHandler.sendToServer(new SelectAuraC2SPacket(tier, instrumentId, c.mode(),
                c.preset() == null || c.mode() != SelectionMode.EXPLICIT ? null : c.preset().id(),
                ClientAuraCatalog.revision()));
    }

    private static boolean inside(int[] r, double mx, double my) {
        return mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    @Nullable
    public String runningAuraId() {
        return runningAuraId;
    }

    public SelectionMode mode() {
        return mode;
    }
}
