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
    private static Method noteSound;

    private static Field noteSoundIndexField;
    private static Method heldSoundIndexMethod;

    private static Field infoEntity;
    private static Field infoHand;
    private static Method infoIsBlockInstrument;
    private static Method infoIsNotInstrument;

    private static Method metaInstrumentId;
    private static Method metaPos;
    private static Method metaPitch;
    private static Method metaNoteIdentifier;

    private static Class<?> gridIdClass;
    private static Field gridIdRow;
    private static Field gridIdColumn;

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
        noteSound = basePlayed.getMethod("sound");

        Class<?> noteSoundCls = Class.forName("com.cstav.genshinstrument.sound.NoteSound", true, cl);
        noteSoundIndexField = noteSoundCls.getField("index");
        Class<?> heldSoundCls = Class.forName("com.cstav.genshinstrument.sound.held.HeldNoteSound", true, cl);
        heldSoundIndexMethod = heldSoundCls.getMethod("index");

        Class<?> infoCls = Class.forName("com.cstav.genshinstrument.event.InstrumentPlayedEvent$EntityInfo", true, cl);
        infoEntity = infoCls.getField("entity");
        infoHand = infoCls.getField("hand");
        infoIsBlockInstrument = infoCls.getMethod("isBlockInstrument");
        infoIsNotInstrument = infoCls.getMethod("isNotInstrument");

        Class<?> metaCls = Class.forName("com.cstav.genshinstrument.networking.packet.instrument.NoteSoundMetadata", true, cl);
        metaInstrumentId = metaCls.getMethod("instrumentId");
        metaPos = metaCls.getMethod("pos");
        metaPitch = metaCls.getMethod("pitch");
        metaNoteIdentifier = metaCls.getMethod("noteIdentifier");

        gridIdClass = Class.forName("com.cstav.genshinstrument.networking.buttonidentifier.NoteGridButtonIdentifier", true, cl);
        gridIdRow = gridIdClass.getField("row");
        gridIdColumn = gridIdClass.getField("column");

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
                e -> onPlayed(e, false, StationaryInstrumentNoteService.NotePhase.TAP));
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, heldCls,
                e -> {
                    StationaryInstrumentNoteService.NotePhase phase = StationaryInstrumentNoteService.NotePhase.ATTACK;
                    try {
                        if (phaseReleaseValue.equals(heldPhaseField.get(e))) {
                            phase = StationaryInstrumentNoteService.NotePhase.RELEASE;
                        }
                    } catch (Throwable ignored) {}
                    onPlayed(e, true, phase);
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
    private static void onPlayed(Event event, boolean heldEvent, StationaryInstrumentNoteService.NotePhase phase) {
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

            Object soundObj = noteSound.invoke(event);
            int soundIndex = -1;
            if (soundObj != null) {
                soundIndex = heldEvent
                        ? (Integer) heldSoundIndexMethod.invoke(soundObj)
                        : noteSoundIndexField.getInt(soundObj);
            }

            Object meta = noteSoundMeta.invoke(event);
            ResourceLocation instrId = meta != null ? (ResourceLocation) metaInstrumentId.invoke(meta) : null;
            BlockPos posFromMeta = meta != null ? (BlockPos) metaPos.invoke(meta) : null;
            int pitch = meta != null ? (Integer) metaPitch.invoke(meta) : 0;
            int gridRow = -1;
            int gridCol = -1;
            if (meta != null) {
                Optional<?> idOpt = (Optional<?>) metaNoteIdentifier.invoke(meta);
                if (idOpt != null && idOpt.isPresent() && gridIdClass.isInstance(idOpt.get())) {
                    Object gid = idOpt.get();
                    gridRow = gridIdRow.getInt(gid);
                    gridCol = gridIdColumn.getInt(gid);
                }
            }
            BlockPos openPos = (isBlock && entity instanceof Player p) ? (BlockPos) getOpenBlockPos.invoke(null, p) : null;

            boolean cancel = GenshinNoteBridge.onNotePlayed(
                    level, byPlayer, entity, instrId, hand, isBlock, isNotInstr, openPos, posFromMeta,
                    phase, soundIndex, pitch, gridRow, gridCol);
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
