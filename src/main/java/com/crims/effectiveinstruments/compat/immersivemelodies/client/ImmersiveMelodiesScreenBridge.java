package com.crims.effectiveinstruments.compat.immersivemelodies.client;

import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.Set;

/**
 * Class-name detection of Immersive Melodies' instrument screens. Lives in the
 * IM compat package (1.7.0 audit invariant: IM package names appear only under
 * {@code compat/immersivemelodies/}); imports no IM types.
 */
@OnlyIn(Dist.CLIENT)
public final class ImmersiveMelodiesScreenBridge {

    /** Fully-qualified names of Immersive Melodies' screen classes (optional mod). */
    private static final Set<String> IM_SCREEN_CLASSES = Set.of(
            "immersive_melodies.client.gui.ImmersiveMelodiesScreen",
            "immersive_melodies.client.gui.ImmersiveMelodiesFreePlayingScreen"
    );

    private static final String FREE_PLAY_SCREEN = "immersive_melodies.client.gui.ImmersiveMelodiesFreePlayingScreen";

    public static boolean isImmersiveMelodiesScreen(Screen screen) {
        return IM_SCREEN_CLASSES.contains(screen.getClass().getName());
    }

    public static boolean isFreePlayScreen(Screen screen) {
        return FREE_PLAY_SCREEN.equals(screen.getClass().getName());
    }

    private ImmersiveMelodiesScreenBridge() {}
}
