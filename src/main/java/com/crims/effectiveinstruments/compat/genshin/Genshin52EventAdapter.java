package com.crims.effectiveinstruments.compat.genshin;

import com.crims.effectiveinstruments.event.StationaryInstrumentNoteService;
import com.cstav.genshinstrument.event.HeldNoteSoundPlayedEvent;
import com.cstav.genshinstrument.event.InstrumentOpenStateChangedEvent;
import com.cstav.genshinstrument.event.InstrumentPlayedEvent.InstrumentPlayedEventArgs;
import com.cstav.genshinstrument.event.NoteSoundPlayedEvent;
import com.cstav.genshinstrument.networking.buttonidentifier.NoteButtonIdentifier;
import com.cstav.genshinstrument.networking.buttonidentifier.NoteGridButtonIdentifier;
import com.cstav.genshinstrument.networking.packet.instrument.NoteSoundMetadata;
import com.cstav.genshinstrument.networking.packet.instrument.util.HeldSoundPhase;
import com.cstav.genshinstrument.sound.NoteSound;
import com.cstav.genshinstrument.sound.held.HeldNoteSound;
import com.cstav.genshinstrument.util.InstrumentEntityData;
import dev.architectury.event.EventResult;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * GI 5.2+ Architectury event adapter. Loaded only after
 * {@link GenshinInstrumentsCompat} confirms GI uses Architectury {@code Event}
 * interfaces.
 *
 * <p>Subscribes strictly to {@link NoteSoundPlayedEvent#EVENT},
 * {@link HeldNoteSoundPlayedEvent#EVENT}, and
 * {@link InstrumentOpenStateChangedEvent#EVENT} — never {@code InstrumentPlayedEvent}
 * — because GI fires {@code InstrumentPlayedEvent} immediately after each specific
 * event unless interrupted.
 */
final class Genshin52EventAdapter {

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

    static void register() {
        if (!REGISTERED.compareAndSet(false, true)) return;
        NoteSoundPlayedEvent.EVENT.register(Genshin52EventAdapter::onNoteSoundPlayed);
        HeldNoteSoundPlayedEvent.EVENT.register(Genshin52EventAdapter::onHeldNoteSoundPlayed);
        InstrumentOpenStateChangedEvent.EVENT.register(Genshin52EventAdapter::onInstrumentStateChanged);
    }

    private static EventResult onNoteSoundPlayed(NoteSoundPlayedEvent.NoteSoundPlayedEventArgs args) {
        NoteSound sound = args.sound();
        int soundIndex = sound != null ? sound.index : -1;
        return processNote(args, soundIndex, StationaryInstrumentNoteService.NotePhase.TAP);
    }

    private static EventResult onHeldNoteSoundPlayed(HeldNoteSoundPlayedEvent.HeldNoteSoundPlayedEventArgs args) {
        StationaryInstrumentNoteService.NotePhase phase = args.phase == HeldSoundPhase.RELEASE
                ? StationaryInstrumentNoteService.NotePhase.RELEASE
                : StationaryInstrumentNoteService.NotePhase.ATTACK;
        HeldNoteSound sound = args.sound();
        int soundIndex = sound != null ? sound.index() : -1;
        return processNote(args, soundIndex, phase);
    }

    private static EventResult processNote(InstrumentPlayedEventArgs<?> args,
                                           int soundIndex,
                                           StationaryInstrumentNoteService.NotePhase phase) {
        if (args.level().isClientSide() || !args.isByPlayer()) return EventResult.pass();
        Optional<InstrumentPlayedEventArgs<?>.EntityInfo> infoOpt = unwrapEntityInfo(args);
        if (infoOpt.isEmpty()) return EventResult.pass();

        InstrumentPlayedEventArgs<?>.EntityInfo info = infoOpt.get();
        NoteSoundMetadata meta = args.soundMeta();
        ResourceLocation instrumentId = meta != null ? meta.instrumentId() : null;
        BlockPos metaPos = meta != null ? meta.pos() : null;
        int pitch = meta != null ? meta.pitch() : 0;
        int gridRow = -1;
        int gridCol = -1;
        if (meta != null) {
            Optional<NoteButtonIdentifier> idOpt = meta.noteIdentifier();
            if (idOpt != null && idOpt.isPresent() && idOpt.get() instanceof NoteGridButtonIdentifier gridId) {
                gridRow = gridId.row;
                gridCol = gridId.column;
            }
        }
        BlockPos openBlockPos = (info.isBlockInstrument() && info.entity instanceof Player p)
                ? InstrumentEntityData.getBlockPos(p) : null;

        boolean cancel = GenshinNoteBridge.onNotePlayed(
                args.level(),
                args.isByPlayer(),
                info.entity,
                instrumentId,
                info.hand,
                info.isBlockInstrument(),
                info.isNotInstrument(),
                openBlockPos,
                metaPos,
                phase,
                soundIndex,
                pitch,
                gridRow,
                gridCol);
        return (cancel && phase != StationaryInstrumentNoteService.NotePhase.RELEASE)
                ? EventResult.interruptFalse()
                : EventResult.pass();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Optional<InstrumentPlayedEventArgs<?>.EntityInfo> unwrapEntityInfo(InstrumentPlayedEventArgs<?> args) {
        return (Optional) args.entityInfo();
    }

    private static void onInstrumentStateChanged(InstrumentOpenStateChangedEvent.InstrumentOpenStateChangedEventArgs args) {
        GenshinNoteBridge.onOpenStateChanged(args.isOpen(), args.player(), args.pos(), args.hand());
    }

    private Genshin52EventAdapter() {}
}
