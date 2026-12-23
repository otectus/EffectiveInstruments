package com.crims.effectiveinstruments.compat.genshin;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.event.StationaryInstrumentNoteService;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Legacy NeoForge-EventBus adapter for Genshin Instruments 5.1 (before GI migrated to
 * Architectury events in 5.2). Loaded strictly via reflection only when
 * {@link GenshinInstrumentsCompat} observes NeoForge {@link Event} subclasses.
 */
final class Genshin51LegacyEventAdapter {

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

    private static Method noteLevel;
    private static Method noteIsByPlayer;
    private static Method noteEntityInfo;
    private static Method noteSoundMeta;

    private static Field infoEntity;
    private static Field infoHand;
    private static Method infoIsBlockInstrument;
    private static Method infoIsNotInstrument;

    private static Method metaInstrumentId;
    private static Method metaPos;

    private static Field heldPhaseField;
    private static Object phaseReleaseValue;

    private static Method getOpenBlockPos;

    private static Field openIsOpen;
    private static Field openPlayer;
    private static Field openPos;
    private static Field openHand;

    @SuppressWarnings("unchecked")
    static void register() throws ReflectiveOperationException {
        if (!REGISTERED.compareAndSet(false, true)) return;
        ClassLoader cl = Genshin51LegacyEventAdapter.class.getClassLoader();

        Class<?> basePlayed = Class.forName("com.cstav.genshinstrument.event.InstrumentPlayedEvent", true, cl);
        Class<? extends Event> noteCls = (Class<? extends Event>) Class.forName(
                "com.cstav.genshinstrument.event.NoteSoundPlayedEvent", true, cl);
        Class<? extends Event> heldCls = (Class<? extends Event>) Class.forName(
                "com.cstav.genshinstrument.event.HeldNoteSoundPlayedEvent", true, cl);
        Class<? extends Event> openCls = (Class<? extends Event>) Class.forName(
                "com.cstav.genshinstrument.event.InstrumentOpenStateChangedEvent", true, cl);

        noteLevel = basePlayed.getMethod("level");
        noteIsByPlayer = basePlayed.getMethod("isByPlayer");
        noteEntityInfo = basePlayed.getMethod("entityInfo");
        noteSoundMeta = basePlayed.getMethod("soundMeta");

        Class<?> infoCls = Class.forName("com.cstav.genshinstrument.event.InstrumentPlayedEvent$EntityInfo", true, cl);
        infoEntity = infoCls.getField("entity");
        infoHand = infoCls.getField("hand");
        infoIsBlockInstrument = infoCls.getMethod("isBlockInstrument");
        infoIsNotInstrument = infoCls.getMethod("isNotInstrument");

        Class<?> metaCls = Class.forName("com.cstav.genshinstrument.networking.packet.instrument.NoteSoundMetadata", true, cl);
        metaInstrumentId = metaCls.getMethod("instrumentId");
        metaPos = metaCls.getMethod("pos");

        heldPhaseField = heldCls.getField("phase");
        Class<?> phaseEnum = Class.forName("com.cstav.genshinstrument.networking.packet.instrument.util.HeldSoundPhase", true, cl);
        phaseReleaseValue = Enum.valueOf(phaseEnum.asSubclass(Enum.class), "RELEASE");

        Class<?> openProvider = resolveOpenProvider(cl);
        getOpenBlockPos = openProvider.getMethod("getBlockPos", Player.class);

        openIsOpen = openCls.getField("isOpen");
        openPlayer = openCls.getField("player");
        openPos = openCls.getField("pos");
        openHand = openCls.getField("hand");

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, noteCls,
                e -> onPlayed(e, StationaryInstrumentNoteService.NotePhase.TAP));
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, heldCls,
                e -> {
                    StationaryInstrumentNoteService.NotePhase phase = StationaryInstrumentNoteService.NotePhase.ATTACK;
                    try {
                        if (phaseReleaseValue.equals(heldPhaseField.get(e))) {
                            phase = StationaryInstrumentNoteService.NotePhase.RELEASE;
                        }
                    } catch (Throwable ignored) {}
                    onPlayed(e, phase);
                });
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, openCls,
                Genshin51LegacyEventAdapter::onOpenChanged);
    }

    private static Class<?> resolveOpenProvider(ClassLoader cl) throws ClassNotFoundException {
        try {
            return Class.forName("com.cstav.genshinstrument.attachment.instrumentopen.InstrumentOpenProvider", true, cl);
        } catch (ClassNotFoundException primary) {
            return Class.forName("com.cstav.genshinstrument.capability.instrumentOpen.InstrumentOpenProvider", true, cl);
        }
    }

    @SuppressWarnings("unchecked")
    private static void onPlayed(Event event, StationaryInstrumentNoteService.NotePhase phase) {
        try {
            Level level = (Level) noteLevel.invoke(event);
            boolean byPlayer = (Boolean) noteIsByPlayer.invoke(event);
            if (level == null || level.isClientSide() || !byPlayer) return;
            Optional<?> infoOpt = (Optional<?>) noteEntityInfo.invoke(event);
            if (infoOpt == null || infoOpt.isEmpty()) return;
            Object info = infoOpt.get();
            Entity entity = (Entity) infoEntity.get(info);
            Optional<InteractionHand> hand = (Optional<InteractionHand>) infoHand.get(info);
            boolean isBlock = (Boolean) infoIsBlockInstrument.invoke(info);
            boolean isNotInstr = (Boolean) infoIsNotInstrument.invoke(info);

            Object meta = noteSoundMeta.invoke(event);
            ResourceLocation instrId = meta != null ? (ResourceLocation) metaInstrumentId.invoke(meta) : null;
            BlockPos posFromMeta = meta != null ? (BlockPos) metaPos.invoke(meta) : null;
            BlockPos openPos = (isBlock && entity instanceof Player p) ? (BlockPos) getOpenBlockPos.invoke(null, p) : null;

            boolean cancel = GenshinNoteBridge.onNotePlayed(
                    level, byPlayer, entity, instrId, hand, isBlock, isNotInstr, openPos, posFromMeta, phase);
            if (cancel && phase != StationaryInstrumentNoteService.NotePhase.RELEASE
                    && event instanceof ICancellableEvent cancellable) {
                cancellable.setCanceled(true);
            }
        } catch (Throwable t) {
            EffectiveInstrumentsMod.LOGGER.debug("EI GI 5.1 legacy note handler error: {}", t.toString());
        }
    }

    @SuppressWarnings("unchecked")
    private static void onOpenChanged(Event event) {
        try {
            boolean isOpen = openIsOpen.getBoolean(event);
            Player player = (Player) openPlayer.get(event);
            Optional<BlockPos> pos = (Optional<BlockPos>) openPos.get(event);
            Optional<InteractionHand> hand = (Optional<InteractionHand>) openHand.get(event);
            GenshinNoteBridge.onOpenStateChanged(isOpen, player, pos, hand);
        } catch (Throwable t) {
            EffectiveInstrumentsMod.LOGGER.debug("EI GI 5.1 legacy open handler error: {}", t.toString());
        }
    }

    private Genshin51LegacyEventAdapter() {}
}
