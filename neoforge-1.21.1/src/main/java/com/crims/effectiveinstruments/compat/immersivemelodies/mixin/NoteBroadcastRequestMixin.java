package com.crims.effectiveinstruments.compat.immersivemelodies.mixin;

import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesFreePlay;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-observed Immersive Melodies free-play: IM's client sends one
 * {@code NoteBroadcastRequest} per free-play note, handled server-side by
 * {@code handle(Player)}. EI records that as verified playback; the note is still
 * relayed exactly as before. Targeted by name — EI imports no IM class.
 */
@Pseudo
@Mixin(targets = "immersive_melodies.network.c2s.NoteBroadcastRequest", remap = false)
public abstract class NoteBroadcastRequestMixin {

    @Inject(method = "handle(Lnet/minecraft/world/entity/player/Player;)V", at = @At("HEAD"))
    private void effectiveinstruments$observeFreePlayNote(Player player, CallbackInfo ci) {
        ImmersiveMelodiesFreePlay.onNoteBroadcast(player);
    }
}
