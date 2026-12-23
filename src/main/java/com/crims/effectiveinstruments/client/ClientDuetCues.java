package com.crims.effectiveinstruments.client;

import com.crims.effectiveinstruments.config.EIClientConfig;
import com.crims.effectiveinstruments.network.packet.DuetCueS2CPacket;
import com.crims.effectiveinstruments.particle.AuraNoteParticleOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * 1.7.0 (handoff §8D): render a duet cue — a short trail of aura notes linking the
 * performers and an optional local chime. Honors {@code visuals.showDuetCues},
 * {@code visuals.duetSound}, {@code particlesMode} and {@code reducedMotion}.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientDuetCues {

    public static void accept(DuetCueS2CPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || msg.positions.size() < 2) return;
        if (EIClientConfig.SHOW_DUET_CUES.get()
                && EIClientConfig.PARTICLES_MODE.get() != EIClientConfig.ParticlesMode.NONE) {
            float r = ((msg.color >> 16) & 0xFF) / 255f, g = ((msg.color >> 8) & 0xFF) / 255f, b = (msg.color & 0xFF) / 255f;
            AuraNoteParticleOptions options = new AuraNoteParticleOptions(r, g, b);
            int steps = EIClientConfig.PARTICLES_MODE.get() == EIClientConfig.ParticlesMode.MINIMAL ? 3 : 8;
            double vy = EIClientConfig.REDUCED_MOTION.get() ? 0.0 : 0.02;
            for (int i = 0; i < msg.positions.size(); i++) {
                Vec3 a = msg.positions.get(i);
                Vec3 c = msg.positions.get((i + 1) % msg.positions.size());
                for (int s = 0; s <= steps; s++) {
                    Vec3 p = a.lerp(c, s / (double) steps);
                    level.addParticle(options, p.x, p.y + 0.4, p.z, 0, vy, 0);
                }
                if (msg.positions.size() == 2) break;
            }
        }
        if (msg.sound && EIClientConfig.DUET_SOUND.get()) {
            Vec3 a = msg.positions.get(0);
            level.playLocalSound(a.x, a.y, a.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.RECORDS, 0.6f, 1.2f, false);
        }
    }

    private ClientDuetCues() {}
}
