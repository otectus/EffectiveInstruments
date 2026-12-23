package com.crims.effectiveinstruments.client.widget;

import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.client.ClientAuraCatalog;
import com.crims.effectiveinstruments.network.packet.SyncAuraCatalogS2CPacket;
import com.crims.effectiveinstruments.spell.CatalogResolver;
import com.crims.effectiveinstruments.spell.SpellAvailability;
import com.crims.effectiveinstruments.spell.SpellProviderMode;
import com.crims.effectiveinstruments.spell.SpellResourceMode;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression checks for {@link SelectorController} pagination: clicking ‹/› or
 * pressing Alt+PgUp/PgDn must re-run layout so visible tile hitboxes match the
 * active page instead of staying pinned to page 0.
 */
class SelectorControllerPaginationTest {

    private static final ResourceLocation LYRE = ResourceLocation.fromNamespaceAndPath("genshinstrument", "windsong_lyre");

    @AfterEach
    void cleanupCatalog() {
        ClientAuraCatalog.clear();
    }

    private static void installPagedCatalog(int entryCount) {
        List<SyncAuraCatalogS2CPacket.EntryView> entries = new ArrayList<>();
        List<String> allowed = new ArrayList<>();
        for (int i = 0; i < entryCount; i++) {
            String id = "aura_" + i;
            allowed.add(id);
            entries.add(new SyncAuraCatalogS2CPacket.EntryView(
                    id,
                    Component.literal("Aura " + i),
                    Component.literal("Desc " + i),
                    0x55AAFF,
                    false,
                    1,
                    true,
                    true,
                    i,
                    null,
                    null,
                    CatalogResolver.Kind.LEGACY.ordinal(),
                    SpellAvailability.AVAILABLE.ordinal(),
                    null,
                    1,
                    null,
                    List.of()));
        }
        SyncAuraCatalogS2CPacket pkt = new SyncAuraCatalogS2CPacket(
                1L,
                SpellProviderMode.LEGACY,
                SpellResourceMode.INSTRUMENT,
                false,
                false,
                "",
                "",
                entries,
                List.of(new SyncAuraCatalogS2CPacket.MappingView(LYRE, "aura_0", allowed)),
                List.of());
        ClientAuraCatalog.accept(pkt);
    }

    @Test
    void clickingNextAndPrevArrowsRecalculatesVisibleChoices() {
        installPagedCatalog(18);
        SelectorController controller = new SelectorController(BuffTier.STATIONARY, LYRE);
        controller.layout(200);

        assertTrue(controller.pages() > 1, "expected multi-page layout on narrow width");
        assertEquals(0, controller.page());
        List<Integer> page0 = controller.visibleChoiceIndices();
        int[] next = controller.nextRect();
        assertNotNull(next);

        assertTrue(controller.click(next[0] + 1, next[1] + 1, 0));
        assertEquals(1, controller.page());
        List<Integer> page1 = controller.visibleChoiceIndices();
        assertNotEquals(page0, page1, "visible choice indices must update after clicking next arrow");
        assertEquals(page0.get(page0.size() - 1) + 1, page1.get(0));

        int[] prev = controller.prevRect();
        assertNotNull(prev);
        assertTrue(controller.click(prev[0] + 1, prev[1] + 1, 0));
        assertEquals(0, controller.page());
        assertEquals(page0, controller.visibleChoiceIndices());
    }

    @Test
    void pageKeysWithAltRecalculateVisibleChoices() {
        installPagedCatalog(18);
        SelectorController controller = new SelectorController(BuffTier.STATIONARY, LYRE);
        controller.layout(200);

        assertTrue(controller.pages() > 1);
        List<Integer> page0 = controller.visibleChoiceIndices();

        assertTrue(controller.key(GLFW.GLFW_KEY_PAGE_DOWN, GLFW.GLFW_MOD_ALT));
        assertEquals(1, controller.page());
        assertNotEquals(page0, controller.visibleChoiceIndices());

        assertTrue(controller.key(GLFW.GLFW_KEY_PAGE_UP, GLFW.GLFW_MOD_ALT));
        assertEquals(0, controller.page());
        assertEquals(page0, controller.visibleChoiceIndices());
    }
}
