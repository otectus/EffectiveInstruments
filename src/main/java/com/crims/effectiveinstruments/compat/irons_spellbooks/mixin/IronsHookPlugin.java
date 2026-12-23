package com.crims.effectiveinstruments.compat.irons_spellbooks.mixin;

import com.crims.effectiveinstruments.util.HookSignatures;
import com.crims.effectiveinstruments.util.HookSignatures.Call;
import com.crims.effectiveinstruments.util.HookSignatures.Requirement;
import net.minecraftforge.fml.loading.LoadingModList;
import net.minecraftforge.fml.loading.moddiscovery.ModFileInfo;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Loader-safe, version-aware gate for EI's Iron's Spells hooks
 * ({@code effectiveinstruments.irons.mixins.json}, a non-required config).
 *
 * <p>The decision is made once, before any target class is transformed:
 * Iron's must be present in the loading mod list, belong to the tested API family
 * ({@value #SUPPORTED_FAMILY}x; tested {@value #TESTED_VERSION}), and every pinned
 * method and call site the gameplay hooks inject at must exist in the
 * untransformed bytecode ({@link HookSignatures}). Otherwise every gameplay hook
 * is skipped and the spell provider reports itself unavailable — catching an
 * exception later could not repair a failed transformation, and a hook that
 * quietly matched nothing must never let a spell run unfiltered.
 *
 * <p>Gameplay hooks are all-or-nothing. Presentation hooks (native particles,
 * camera shake, field tick scope) are verified individually and may be skipped on
 * their own without affecting gameplay safety.
 *
 * <p>Results are published through system properties — read by
 * {@code IronsSpellProvider} — because mod code must not load classes from a
 * declared mixin package.
 */
public final class IronsHookPlugin implements IMixinConfigPlugin {

    public static final String PROP_DECISION = "effectiveinstruments.irons.hooks.decision";
    public static final String PROP_APPLIED = "effectiveinstruments.irons.hooks.applied";
    public static final String PROP_PRESENTATION = "effectiveinstruments.irons.hooks.presentation";
    public static final String SUPPORTED_FAMILY = "1.20.1-3.16.";
    public static final String TESTED_VERSION = "1.20.1-3.16.4";

    private static final Logger LOG = LoggerFactory.getLogger("EffectiveInstruments/IronsHooks");
    private static final Function<String, ClassNode> CLASS_FILES = HookSignatures.modFileReader("irons_spellbooks");

    private static final String LEVEL = "net/minecraft/world/level/Level";
    private static final String LIVING = "net/minecraft/world/entity/LivingEntity";
    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String UTILS = "io/redspace/ironsspellbooks/api/util/Utils";
    private static final String ON_CAST_DESC = "(L" + LEVEL + ";IL" + LIVING
            + ";Lio/redspace/ironsspellbooks/api/spells/CastSource;Lio/redspace/ironsspellbooks/api/magic/MagicData;)V";
    private static final Call GET_ENTITIES = new Call(LEVEL, Set.of("getEntities", "m_6249_"),
            "(L" + ENTITY + ";Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;");
    private static final Call SHOULD_HEAL = new Call(UTILS, Set.of("shouldHealEntity"),
            "(L" + ENTITY + ";L" + ENTITY + ";)Z");
    private static final Call THUNDER_HIT = new Call("net/minecraft/world/entity/monster/Creeper",
            Set.of("thunderHit", "m_8038_"), "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LightningBolt;)V");
    private static final String APPLY_EFFECT_DESC = "(L" + LIVING + ";)V";

    /** Gameplay hooks: mixin simple name → pinned targets. All must verify and apply. */
    static final Map<String, List<Requirement>> GAMEPLAY = Map.of(
            "AoeEntityMixin", List.of(
                    Requirement.method("io/redspace/ironsspellbooks/entity/spells/AoeEntity", "checkHits", "()V")),
            "HealingAoeMixin", List.of(
                    Requirement.callIn("io/redspace/ironsspellbooks/entity/spells/HealingAoe", "applyEffect",
                            APPLY_EFFECT_DESC, SHOULD_HEAL)),
            "EarthquakeAoeMixin", List.of(
                    Requirement.method("io/redspace/ironsspellbooks/entity/spells/EarthquakeAoe", "applyEffect",
                            APPLY_EFFECT_DESC)),
            "PoisonSplashMixin", List.of(
                    Requirement.method("io/redspace/ironsspellbooks/entity/spells/poison_cloud/PoisonSplash",
                            "applyEffect", APPLY_EFFECT_DESC),
                    Requirement.method("io/redspace/ironsspellbooks/entity/spells/poison_cloud/PoisonSplash",
                            "createPoisonCloud", "()V")),
            "PoisonCloudMixin", List.of(
                    Requirement.method("io/redspace/ironsspellbooks/entity/spells/poison_cloud/PoisonCloud",
                            "applyEffect", APPLY_EFFECT_DESC)),
            "FrostwaveSpellMixin", List.of(
                    Requirement.callIn("io/redspace/ironsspellbooks/spells/ice/FrostwaveSpell", "onCast",
                            ON_CAST_DESC, GET_ENTITIES)),
            "HeatSurgeSpellMixin", List.of(
                    Requirement.callIn("io/redspace/ironsspellbooks/spells/fire/HeatSurgeSpell", "onCast",
                            ON_CAST_DESC, GET_ENTITIES)),
            "ShockwaveSpellMixin", List.of(
                    Requirement.callIn("io/redspace/ironsspellbooks/spells/lightning/ShockwaveSpell", "onCast",
                            ON_CAST_DESC, GET_ENTITIES),
                    Requirement.callIn("io/redspace/ironsspellbooks/spells/lightning/ShockwaveSpell", "lambda$onCast$1",
                            "(L" + LIVING + ";FL" + LEVEL + ";Lnet/minecraft/world/phys/Vec3;FLnet/minecraft/world/entity/LightningBolt;L" + ENTITY + ";)V",
                            THUNDER_HIT)),
            "FortifySpellMixin", List.of(
                    Requirement.callIn("io/redspace/ironsspellbooks/spells/holy/FortifySpell", "lambda$onCast$0",
                            "(L" + LIVING + ";IL" + LIVING + ";)V", SHOULD_HEAL)),
            "CleanseSpellMixin", List.of(
                    Requirement.callIn("io/redspace/ironsspellbooks/spells/holy/CleanseSpell", "lambda$onCast$1",
                            "(L" + LIVING + ";L" + LEVEL + ";L" + LIVING + ";)V", SHOULD_HEAL))
    );

    /** Presentation hooks: optional, verified one by one. */
    static final Map<String, List<Requirement>> PRESENTATION = Map.of(
            "MagicManagerMixin", List.of(
                    Requirement.method("io/redspace/ironsspellbooks/capabilities/magic/MagicManager", "spawnParticles",
                            "(L" + LEVEL + ";Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDDZ)V")),
            "CameraShakeManagerMixin", List.of(
                    Requirement.method("io/redspace/ironsspellbooks/api/util/CameraShakeManager", "addCameraShake",
                            "(Lio/redspace/ironsspellbooks/api/util/CameraShakeData;)V")),
            "FieldTickPresentationMixin", List.of(
                    new Requirement("io/redspace/ironsspellbooks/entity/spells/EarthquakeAoe",
                            Set.of("tick", "m_8119_"), "()V", null),
                    new Requirement("io/redspace/ironsspellbooks/entity/spells/poison_cloud/PoisonSplash",
                            Set.of("tick", "m_8119_"), "()V", null))
    );

    private Boolean gameplayDecision;
    private final Set<String> presentationOk = new TreeSet<>();
    private final Set<String> applied = new TreeSet<>();

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!decideGameplay()) return false;
        String simple = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        if (GAMEPLAY.containsKey(simple)) return true;
        return presentationOk.contains(simple);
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
    public synchronized void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        applied.add(mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1));
        System.setProperty(PROP_APPLIED, String.join(",", applied));
    }

    private synchronized boolean decideGameplay() {
        if (gameplayDecision != null) return gameplayDecision;
        String version = null;
        String reason = null;
        try {
            LoadingModList mods = LoadingModList.get();
            ModFileInfo iron = mods == null ? null : mods.getModFileById("irons_spellbooks");
            if (iron == null) {
                reason = "absent";
            } else {
                version = iron.getMods().isEmpty() ? null : iron.getMods().get(0).getVersion().toString();
                if (version == null || !version.startsWith(SUPPORTED_FAMILY)) {
                    reason = "unsupported Iron's version " + version + " (supported " + SUPPORTED_FAMILY + "x, tested "
                            + TESTED_VERSION + ")";
                }
            }
            if (reason == null) {
                for (Map.Entry<String, List<Requirement>> e : GAMEPLAY.entrySet()) {
                    Optional<String> failure = HookSignatures.verify(e.getValue(), CLASS_FILES);
                    if (failure.isPresent()) {
                        reason = "signature mismatch for " + e.getKey() + ": " + failure.get();
                        break;
                    }
                }
            }
            if (reason == null) {
                for (Map.Entry<String, List<Requirement>> e : PRESENTATION.entrySet()) {
                    Optional<String> failure = HookSignatures.verify(e.getValue(), CLASS_FILES);
                    if (failure.isEmpty()) {
                        presentationOk.add(e.getKey());
                    } else {
                        LOG.warn("EI Iron's presentation hook {} skipped: {}", e.getKey(), failure.get());
                    }
                }
            }
        } catch (Throwable t) {
            reason = "verification error: " + t;
        }
        gameplayDecision = reason == null;
        System.setProperty(PROP_DECISION, gameplayDecision ? "apply:" + version : "skip:" + reason);
        System.setProperty(PROP_PRESENTATION, String.join(",", presentationOk));
        if (gameplayDecision) {
            LOG.info("EI Iron's Spells hooks enabled for {} (presentation hooks: {})", version, presentationOk);
        } else if (!"absent".equals(reason)) {
            LOG.warn("EI Iron's Spells hooks disabled — {}. Spell auras will be unavailable; AUTO uses legacy effects.", reason);
        }
        return gameplayDecision;
    }
}
