package com.crims.effectiveinstruments.compat.immersivemelodies.mixin;

import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesFreePlay;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-observed Immersive Melodies free-play (1.7.0 / 1.8.0): IM's client sends
 * {@code NoteBroadcastRequest(int tone, int velocity)} per free-play note press
 * ({@code velocity > 0}) and release ({@code velocity <= 0}), handled server-side
 * by {@code handle(Player)}.
 *
 * <p>Injected at {@code RETURN} so EI only observes notes after IM's native handler
 * accepted and relayed them; {@code tone()} and {@code velocity()} are forwarded for
 * server-side MIDI validation and note-order invocation. Targeted by name — EI
 * imports no IM class.
 */
@Pseudo
@Mixin(targets = "immersive_melodies.network.c2s.NoteBroadcastRequest", remap = false)
public abstract class NoteBroadcastRequestMixin {

    @Shadow
    public abstract int tone();

    @Shadow
    public abstract int velocity();

    @Inject(method = "handle(Lnet/minecraft/world/entity/player/Player;)V", at = @At("RETURN"))
    private void effectiveinstruments$observeFreePlayNote(Player player, CallbackInfo ci) {
        ImmersiveMelodiesFreePlay.onNoteBroadcast(player, this.tone(), this.velocity());
    }
}
