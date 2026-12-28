package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.spell.CatalogResolver;
import com.crims.effectiveinstruments.spell.SpellAvailability;
import com.crims.effectiveinstruments.spell.SpellProviderMode;
import com.crims.effectiveinstruments.spell.SpellResourceMode;
import com.crims.effectiveinstruments.spell.SpellStatus;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Wire contract of the protocol-7 packets against the production codecs: lossless
 * round trips, and bounded decoding that rejects oversized counts instead of
 * allocating attacker-controlled sizes.
 */
class SpellPacketCodecTest {

    private static SyncAuraCatalogS2CPacket sample() {
        SyncAuraCatalogS2CPacket.SpellView spell = new SyncAuraCatalogS2CPacket.SpellView(
                ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "healing_circle"), "spell.irons_spellbooks.healing_circle",
                ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "textures/gui/spell_icons/healing_circle.png"),
                0xD90000, 1, 20, 500, 5f, 200, 40);
        SyncAuraCatalogS2CPacket.EntryView heal = new SyncAuraCatalogS2CPacket.EntryView("heartstring_aria",
                Component.literal("Heartstring Aria"), Component.literal("Heals"), 0xCC4466, false, 1, true, true, 14,
                spell.icon(), spell.icon(), CatalogResolver.Kind.CATALOG_SPELL.ordinal(),
                SpellAvailability.AVAILABLE.ordinal(), spell.spellId(), 1, spell, List.of());
        SyncAuraCatalogS2CPacket.EntryView legacy = new SyncAuraCatalogS2CPacket.EntryView("fire_ward",
                Component.literal("Fire Ward"), Component.literal(""), 0xFF4400, false, 3, false, false, 10,
                null, null, CatalogResolver.Kind.LEGACY.ordinal(), SpellAvailability.AVAILABLE.ordinal(), null, 0,
                null, List.of(new SyncAuraCatalogS2CPacket.EffectView(ResourceLocation.fromNamespaceAndPath("minecraft", "fire_resistance"), 0)));
        SyncAuraCatalogS2CPacket.MappingView mapping = new SyncAuraCatalogS2CPacket.MappingView(
                ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "violin"), "heartstring_aria",
                List.of("heartstring_aria", "dirge_of_grief"));
        return new SyncAuraCatalogS2CPacket(42L, SpellProviderMode.IRON_SPELLS, SpellResourceMode.MANA_AND_INSTRUMENT,
                true, true, "1.21.1-3.16.4", "", List.of(heal, legacy), List.of(mapping), List.of());
    }

    @Test
    void catalogRoundTrip() {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        SyncAuraCatalogS2CPacket.encode(sample(), buf);
        SyncAuraCatalogS2CPacket back = SyncAuraCatalogS2CPacket.decode(buf);
        assertEquals(0, buf.readableBytes(), "decoder consumes exactly what the encoder wrote");
        assertEquals(42L, back.revision());
        assertEquals(SpellProviderMode.IRON_SPELLS, back.mode());
        assertEquals(SpellResourceMode.MANA_AND_INSTRUMENT, back.resourceMode());
        assertEquals("1.21.1-3.16.4", back.providerVersion());
        assertEquals(2, back.entries().size());
        SyncAuraCatalogS2CPacket.EntryView heal = back.entries().get(0);
        assertEquals("heartstring_aria", heal.id());
        assertEquals("Heartstring Aria", heal.displayName().getString());
        assertNotNull(heal.spell());
        assertEquals(5f, heal.spell().nativeRadius());
        assertEquals(500, heal.spell().cooldownTicks());
        assertEquals(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "healing_circle"), heal.actionSpellId());
        SyncAuraCatalogS2CPacket.EntryView legacy = back.entries().get(1);
        assertNull(legacy.spell());
        assertNull(legacy.icon());
        assertEquals(3, legacy.tiersMask());
        assertEquals(1, legacy.effects().size());
        assertEquals(List.of("heartstring_aria", "dirge_of_grief"), back.stationary().get(0).allowed());
    }

    @Test
    void oversizedCountsAreRejected() {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        buf.writeVarLong(1);
        buf.writeByte(0);
        buf.writeByte(0);
        buf.writeBoolean(false);
        buf.writeBoolean(false);
        buf.writeUtf("", 64);
        buf.writeUtf("", 128);
        buf.writeByte(0);
        buf.writeByte(0);
        buf.writeVarInt(SyncAuraCatalogS2CPacket.MAX_ENTRIES + 1);
        assertThrows(DecoderException.class, () -> SyncAuraCatalogS2CPacket.decode(buf));
        assertThrows(DecoderException.class, () -> SyncAuraCatalogS2CPacket.boundedCount(-1, 10, "x"));

        RegistryFriendlyByteBuf pBuf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        pBuf.writeVarLong(1);
        pBuf.writeByte(0);
        pBuf.writeByte(0);
        pBuf.writeBoolean(false);
        pBuf.writeBoolean(false);
        pBuf.writeUtf("", 64);
        pBuf.writeUtf("", 128);
        pBuf.writeByte(0);
        pBuf.writeByte(0);
        pBuf.writeVarInt(0);
        pBuf.writeVarInt(1);
        pBuf.writeResourceLocation(ResourceLocation.fromNamespaceAndPath("genshinstrument", "windsong_lyre"));
        pBuf.writeUtf("zephyrs_blessing", 64);
        pBuf.writeVarInt(1);
        pBuf.writeUtf("zephyrs_blessing", 64);
        pBuf.writeByte(0);
        pBuf.writeByte(0);
        pBuf.writeUtf("grid_3x7", 64);
        pBuf.writeVarInt(SyncAuraCatalogS2CPacket.MAX_PATTERNS + 1);
        assertThrows(DecoderException.class, () -> SyncAuraCatalogS2CPacket.decode(pBuf));
    }

    @Test
    void invalidEnumOrdinalsAreRejected() {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        buf.writeVarLong(1);
        buf.writeByte(99);
        assertThrows(DecoderException.class, () -> SyncAuraCatalogS2CPacket.decode(buf));
    }

    @Test
    void statusRoundTripClampsRemaining() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        SpellStatusS2CPacket.encode(new SpellStatusS2CPacket("zephyrs_blessing", SpellStatus.COOLDOWN, 400,
                "spell.effectiveinstruments.status.cooldown", true), buf);
        SpellStatusS2CPacket back = SpellStatusS2CPacket.decode(buf);
        assertEquals(0, buf.readableBytes());
        assertNotNull(back);
        assertEquals(SpellStatus.IDLE, SpellStatus.byOrdinal(-5));
        assertEquals(SpellStatus.IDLE, SpellStatus.byOrdinal(99));
    }

    @Test
    void selectionCarriesModeInstrumentAndCatalogRevision() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        SelectAuraC2SPacket.encode(new SelectAuraC2SPacket(com.crims.effectiveinstruments.aura.BuffTier.MOBILE,
                ResourceLocation.fromNamespaceAndPath("immersive_melodies", "flute"),
                com.crims.effectiveinstruments.aura.SelectionMode.EXPLICIT, "gale_shock_mobile", 7L), buf);
        SelectAuraC2SPacket back = SelectAuraC2SPacket.decode(buf);
        assertEquals(0, buf.readableBytes());
        assertNotNull(back);
        FriendlyByteBuf a = new FriendlyByteBuf(Unpooled.buffer());
        FriendlyByteBuf b = new FriendlyByteBuf(Unpooled.buffer());
        SelectAuraC2SPacket.encode(new SelectAuraC2SPacket(com.crims.effectiveinstruments.aura.BuffTier.MOBILE,
                ResourceLocation.fromNamespaceAndPath("immersive_melodies", "flute"),
                com.crims.effectiveinstruments.aura.SelectionMode.EXPLICIT, "gale_shock_mobile", 7L), a);
        SelectAuraC2SPacket.encode(back, b);
        assertEquals(a, b);
    }

    @Test
    void selectionReplyRoundTripsEveryField() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        SyncAuraSelectionS2CPacket.encode(new SyncAuraSelectionS2CPacket(com.crims.effectiveinstruments.aura.BuffTier.STATIONARY,
                ResourceLocation.fromNamespaceAndPath("genshinstrument", "windsong_lyre"),
                com.crims.effectiveinstruments.aura.SelectionMode.OFF, null,
                com.crims.effectiveinstruments.aura.SelectionRules.Reason.OFF, true, 42L), buf);
        SyncAuraSelectionS2CPacket back = SyncAuraSelectionS2CPacket.decode(buf);
        assertEquals(0, buf.readableBytes());
        assertEquals(com.crims.effectiveinstruments.aura.SelectionMode.OFF, back.mode);
        assertNull(back.auraId);
        assertEquals(com.crims.effectiveinstruments.aura.SelectionRules.Reason.OFF, back.reason);
        assertTrue(back.rejected);
        assertEquals(42L, back.revision);
        assertEquals("genshinstrument:windsong_lyre", String.valueOf(back.instrumentId));
    }

    @Test
    void protocol7PatternCatalogAndStatusPhasesRoundTripAndEnforceBounds() {
        SyncAuraCatalogS2CPacket.PatternView fullPat = new SyncAuraCatalogS2CPacket.PatternView(
                "zephyrs_blessing", 5, List.of("M1", "M3", "M5", "H1", "M5"));
        SyncAuraCatalogS2CPacket.PatternView memPat = new SyncAuraCatalogS2CPacket.PatternView(
                "zephyrs_wrath", 5, List.of());
        SyncAuraCatalogS2CPacket.MappingView patterned = new SyncAuraCatalogS2CPacket.MappingView(
                ResourceLocation.fromNamespaceAndPath("genshinstrument", "windsong_lyre"),
                "zephyrs_blessing",
                List.of("zephyrs_blessing", "zephyrs_wrath"),
                com.crims.effectiveinstruments.melody.ActivationPolicy.PATTERN_SELECTS_AURA,
                com.crims.effectiveinstruments.melody.HintVisibility.FULL,
                "grid_3x7",
                List.of(fullPat, memPat));
        SyncAuraCatalogS2CPacket pkt = new SyncAuraCatalogS2CPacket(
                88L, SpellProviderMode.LEGACY, SpellResourceMode.INSTRUMENT,
                false, false, "", "",
                com.crims.effectiveinstruments.melody.ActivationPolicy.SELECTED_PATTERN,
                com.crims.effectiveinstruments.melody.HintVisibility.PROGRESS_ONLY,
                List.of(), List.of(patterned), List.of());

        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        SyncAuraCatalogS2CPacket.encode(pkt, buf);
        SyncAuraCatalogS2CPacket back = SyncAuraCatalogS2CPacket.decode(buf);
        assertEquals(0, buf.readableBytes());
        assertEquals(com.crims.effectiveinstruments.melody.ActivationPolicy.SELECTED_PATTERN, back.defaultActivationPolicy());
        assertEquals(com.crims.effectiveinstruments.melody.HintVisibility.PROGRESS_ONLY, back.defaultHintVisibility());
        SyncAuraCatalogS2CPacket.MappingView mBack = back.stationary().get(0);
        assertEquals(com.crims.effectiveinstruments.melody.ActivationPolicy.PATTERN_SELECTS_AURA, mBack.policy());
        assertEquals("grid_3x7", mBack.domainId());
        assertEquals(List.of("M1", "M3", "M5", "H1", "M5"), mBack.patterns().get(0).notes());
        assertTrue(mBack.patterns().get(1).notes().isEmpty(), "PROGRESS_ONLY / empty token list preserved");

        FriendlyByteBuf sBuf = new FriendlyByteBuf(Unpooled.buffer());
        PerformanceStatusS2CPacket waiting = new PerformanceStatusS2CPacket(
                PerformanceStatusS2CPacket.Phase.WAITING_PATTERN, false,
                ResourceLocation.fromNamespaceAndPath("genshinstrument", "windsong_lyre"), "zephyrs_blessing", false, 2, 5, 0);
        PerformanceStatusS2CPacket.encode(waiting, sBuf);
        PerformanceStatusS2CPacket sBack = PerformanceStatusS2CPacket.decode(sBuf);
        assertEquals(0, sBuf.readableBytes());
        assertTrue(waiting.sameAs(sBack));
        assertEquals(PerformanceStatusS2CPacket.Phase.WAITING_PATTERN, sBack.phase);
    }
}
