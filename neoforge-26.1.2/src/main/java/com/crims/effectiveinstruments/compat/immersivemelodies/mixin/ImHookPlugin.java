package com.crims.effectiveinstruments.compat.immersivemelodies.mixin;

import com.crims.effectiveinstruments.util.HookSignatures;
import com.crims.effectiveinstruments.util.HookSignatures.Requirement;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Gate for EI's Immersive Melodies free-play hook
 * ({@code effectiveinstruments.im.mixins.json}, non-required). Applies only when IM
 * is installed and its server-side {@code NoteBroadcastRequest.handle(Player)} exists
 * with the pinned signature (present in IM 0.5.0 and 0.8.0). Otherwise free-play
 * spell casting is reported as unavailable; IM autoplay is unaffected.
 *
 * <p>Results go out through system properties (mod code must not load classes from
 * a declared mixin package).
 */
public final class ImHookPlugin implements IMixinConfigPlugin {

    public static final String PROP_DECISION = "effectiveinstruments.im.hooks.decision";
    public static final String PROP_APPLIED = "effectiveinstruments.im.hooks.applied";
    static final String TARGET = "immersive_melodies/network/c2s/NoteBroadcastRequest";

    private static final Logger LOG = LoggerFactory.getLogger("EffectiveInstruments/ImHooks");
    private static final Function<String, ClassNode> CLASS_FILES = HookSignatures.modFileReader("immersive_melodies");

    private Boolean decision;

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public synchronized boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (decision != null) return decision;
        String reason = null;
        String version = null;
        try {
            var loader = net.neoforged.fml.loading.FMLLoader.getCurrentOrNull();
            LoadingModList mods = loader == null ? null : loader.getLoadingModList();
            ModFileInfo im = mods == null ? null : mods.getModFileById("immersive_melodies");
            if (im == null) {
                reason = "absent";
            } else {
                version = im.getMods().isEmpty() ? null : im.getMods().get(0).getVersion().toString();
                Optional<String> failure = HookSignatures.verify(List.of(
                        new Requirement(TARGET, Set.of("handle"), "(Lnet/minecraft/world/entity/player/Player;)V", null),
                        new Requirement(TARGET, Set.of("tone"), "()I", null),
                        new Requirement(TARGET, Set.of("velocity"), "()I", null)
                ), CLASS_FILES);
                if (failure.isPresent()) reason = "signature mismatch: " + failure.get();
            }
        } catch (Throwable t) {
            reason = "verification error: " + t;
        }
        decision = reason == null;
        System.setProperty(PROP_DECISION, decision ? "apply:" + version : "skip:" + reason);
        if (!decision && !"absent".equals(reason)) {
            LOG.warn("EI Immersive Melodies free-play hook disabled — {}. Free-play will not cast spells.", reason);
        }
        return decision;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        System.setProperty(PROP_APPLIED, mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1));
    }
}
