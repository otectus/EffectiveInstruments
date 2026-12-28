package com.crims.effectiveinstruments.performer.ai;

import com.crims.effectiveinstruments.aura.AuraApplicator;
import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.aura.AuraSelections;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.Polarity;
import com.crims.effectiveinstruments.aura.SelectionMode;
import com.crims.effectiveinstruments.aura.SelectionRules;
import com.crims.effectiveinstruments.compat.TemporaryPropFilter;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.event.StationaryInstrumentNoteService;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.InstrumentEligibility;
import com.crims.effectiveinstruments.performer.NpcPolicy;
import com.crims.effectiveinstruments.performer.PerformerRegistry;
import com.crims.effectiveinstruments.performer.PerformerTier;
import com.crims.effectiveinstruments.spell.PerformanceSpellScheduler;
import com.crims.effectiveinstruments.spell.StopReason;
import com.crims.effectiveinstruments.util.GameClock;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reusable {@link Goal} for NPC performers (every Tier-1 adapter subclasses it).
 *
 * <p>1.7.0 (handoff §5):
 * <ul>
 *   <li><b>Eligibility by game time.</b> The next eligible server game time is
 *       stamped on every stop and checked in {@link #canUse()}, independent of
 *       whether the goal ticks, so a performer plays again after its cooldown.</li>
 *   <li><b>One resolved session.</b> Before starting, the instrument, tier, hand and
 *       aura are resolved together: a held Immersive Melodies instrument enters the
 *       mobile path (its pulses own aura and wear), a stationary instrument the note
 *       path. Exactly one of them processes the performance.</li>
 *   <li><b>Rechecks during play</b> every {@code npcs.performerScanIntervalTicks}:
 *       the same instrument still held and unbroken, host vetoes (combat, work,
 *       owner policy), companion mode, capacity after moving, and recent damage.</li>
 *   <li><b>Release on every exit</b>: effects, spell session, mobile registration and
 *       the admission slot are released in {@link #stop()}; death, removal, unload and
 *       dimension transfer are handled by the server lifecycle hooks.</li>
 *   <li><b>Audible phrases</b> ({@link NpcCue}) at a musical cadence; one note charge
 *       per phrase note on the stationary path.</li>
 *   <li><b>Policy</b> via {@link NpcPolicy} and capacity via {@link PerformanceAdmission}.</li>
 * </ul>
 */
public class PlayInstrumentGoal extends Goal {

    public enum State {
        INACTIVE,
        READY,
        PLAYING_SUPPORT,
        PLAYING_OFFENSIVE,
        INTERRUPTED,
        COOLDOWN
    }

    /** Why the goal last declined to start or stopped (diagnostics), by host UUID. */
    private static final Map<UUID, String> INHIBITION = new ConcurrentHashMap<>();

    protected final Mob host;
    protected State state = State.INACTIVE;
    protected int stateTicks;
    @Nullable protected IAuraPerformer perf;
    protected PerformerTier tier = PerformerTier.STATIONARY;
    @Nullable protected String adapter;
    /** Cooldown between performances; subclasses may raise it. */
    protected int cooldownTicks;
    /** Ticks between phrase notes. */
    protected int noteIntervalTicks;
    protected long nextEligibleGameTime = GameClock.NEVER;

    @Nullable private ResourceLocation instrumentId;
    @Nullable private String auraId;
    private int phraseSeed;
    private int phraseIndex;
    private int restTicks;
    private int performanceTicks;
    private boolean phraseOnly;

    public PlayInstrumentGoal(Mob host, EnumSet<Flag> mutex) {
        this.host = host;
        this.setFlags(mutex);
        this.cooldownTicks = EIServerConfig.safe(EIServerConfig.NPCS_PERFORMER_COOLDOWN_TICKS, 60);
        this.noteIntervalTicks = EIServerConfig.safe(EIServerConfig.NPCS_CUE_NOTE_INTERVAL_TICKS, 6);
    }

    /** Combat veto shared by every adapter: no attack target. Subclasses add mod-specific vetoes. */
    protected boolean combatAllowsPerforming() {
        return host.getTarget() == null;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        if (!(host.level() instanceof ServerLevel level)) return false;
        long now = level.getGameTime();
        if (!coolDownElapsed()) return inhibit("cooldown");
        if (!EIServerConfig.aurasEnabledSafe()) return inhibit("auras disabled (general.enabled)");
        if (!combatAllowsPerforming()) return inhibit("in combat");
        boolean phraseRequested = CompanionSettings.consumePhraseRequest(host.getUUID(), now);
        if (!phraseRequested && CompanionSettings.get(level.getServer()).mode(host.getUUID())
                == CompanionSettings.Mode.QUIET) {
            return inhibit("quiet (companion setting)");
        }
        if (!resolveSession(level)) return false;
        BuffTier buffTier = tier == PerformerTier.MOBILE ? BuffTier.MOBILE : BuffTier.STATIONARY;
        if (AuraRegistry.resolvedPatterns(buffTier, instrumentId).requiresPattern()) {
            com.crims.effectiveinstruments.melody.NpcPatternPolicy npcPol = EIServerConfig.npcPatternPolicySafe();
            if (npcPol == com.crims.effectiveinstruments.melody.NpcPatternPolicy.QUIET_WHEN_REQUIRED) {
                return inhibit("pattern required on instrument (npcPatternPolicy=QUIET_WHEN_REQUIRED)");
            }
            if (npcPol == com.crims.effectiveinstruments.melody.NpcPatternPolicy.REQUIRE_VERIFIED_EMITTER) {
                return inhibit("pattern required — waiting for verified NPC note emitter");
            }
        }
        if (!perf.canPerformNow(level)) return inhibit("host veto (work, owner offline, state)");
        AuraPreset preset = currentPreset();
        if (preset != null && preset.isOffensive() && adapter != null && !NpcPolicy.adapterOffensiveAllowed(adapter)) {
            return inhibit("offensive auras disabled for " + adapter);
        }
        if (!PerformanceAdmission.tryAdmit(host.getUUID(), slot(level), now)) {
            return inhibit("waiting for capacity (npcs.maxPerformersPer*)");
        }
        phraseOnly = phraseRequested;
        INHIBITION.remove(host.getUUID());
        return true;
    }

    /** Resolve the playable instrument, its tier and the claiming adapter. */
    private boolean resolveSession(ServerLevel level) {
        for (PerformerTier t : new PerformerTier[]{PerformerTier.STATIONARY, PerformerTier.MOBILE}) {
            Optional<PerformerRegistry.Wrapped> w = PerformerRegistry.wrapWithAdapter(host, t);
            if (w.isEmpty()) continue;
            ItemStack stack = w.get().performer().instrumentStack();
            if (!InstrumentEligibility.isPlayable(stack, t)) continue;
            perf = w.get().performer();
            adapter = w.get().adapter();
            tier = t;
            instrumentId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            return true;
        }
        perf = null;
        return inhibit("no playable instrument");
    }

    @Override
    public boolean canContinueToUse() {
        return perf != null && (state == State.READY || state == State.PLAYING_SUPPORT || state == State.PLAYING_OFFENSIVE);
    }

    @Override
    public void start() {
        if (!(host.level() instanceof ServerLevel level) || perf == null) return;
        AuraPreset preset = currentPreset();
        auraId = preset == null ? null : preset.id();
        transitionTo(preset != null && preset.polarity() == Polarity.NEGATIVE ? State.PLAYING_OFFENSIVE : State.PLAYING_SUPPORT);
        phraseSeed = level.random.nextInt(1 << 16);
        phraseIndex = 0;
        restTicks = 0;
        performanceTicks = phraseOnly
                ? EIServerConfig.safe(EIServerConfig.NPCS_CUE_PHRASE_NOTES, 6) * Math.max(2, noteIntervalTicks) + 1
                : EIServerConfig.safe(EIServerConfig.NPCS_PERFORMANCE_TICKS, 200);
        if (tier == PerformerTier.MOBILE) {
            ImmersiveMelodiesAuraHandler.registerActiveMobileNpc(host.getUUID(), level.dimension());
        }
        CompanionSettings.clearPhraseRequest(host.getUUID());
    }

    @Override
    public void stop() {
        transitionTo(State.COOLDOWN);
        nextEligibleGameTime = host.level().getGameTime() + Math.max(1, cooldownTicks);
        ImmersiveMelodiesAuraHandler.unregisterActiveMobileNpc(host.getUUID());
        AuraManager.stopPerformer(host.getUUID(), StopReason.CLOSED);
        PerformanceSpellScheduler.stop(host.getUUID(), StopReason.CLOSED);
        PerformanceAdmission.release(host.getUUID());
        perf = null;
        auraId = null;
        instrumentId = null;
    }

    @Override
    public void tick() {
        if (!(host.level() instanceof ServerLevel level) || perf == null) return;
        stateTicks++;
        if (state != State.PLAYING_SUPPORT && state != State.PLAYING_OFFENSIVE) return;

        int scan = EIServerConfig.safe(EIServerConfig.NPCS_PERFORMER_SCAN_INTERVAL_TICKS, 20);
        if (stateTicks % Math.max(1, scan) == 0 && !stillValid(level)) {
            transitionTo(State.INTERRUPTED);
            return;
        }
        if (stateTicks >= performanceTicks) {
            transitionTo(State.COOLDOWN);
            return;
        }
        if (restTicks > 0) {
            restTicks--;
            return;
        }
        if ((stateTicks - 1) % Math.max(2, noteIntervalTicks) != 0) return;
        playPhraseNote(level);
    }

    private void playPhraseNote(ServerLevel level) {
        ItemStack stack = perf.instrumentStack();
        if (stack.isEmpty() || instrumentId == null || TemporaryPropFilter.isTemporaryProp(stack)) return;
        // Skip synthetic note-block cues when holding an actively playing IM instrument so
        // synthetic chimes never collide with Immersive Melodies' own melody playback.
        if (!(tier == PerformerTier.MOBILE
                && com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesCompat.isMarkedPlaying(stack))) {
            NpcCue.playNote(level, host, perf.instrumentHand(), instrumentId, phraseSeed, phraseIndex);
        }
        if (tier == PerformerTier.STATIONARY) {
            // The note path owns stationary activation, aura application and wear.
            boolean broken = StationaryInstrumentNoteService.processNote(perf, stack);
            if (broken) {
                transitionTo(State.INTERRUPTED);
                return;
            }
        }
        if (phraseIndex == 0 && auraId != null) {
            AuraRegistry.getById(auraId).ifPresent(p -> AuraManager.spawnAuraNotes(host, p,
                    AuraApplicator.effectiveRadius(perf, p.getEffectiveRadius())));
        }
        phraseIndex++;
        int phraseNotes = EIServerConfig.safe(EIServerConfig.NPCS_CUE_PHRASE_NOTES, 6);
        if (phraseIndex >= phraseNotes) {
            phraseIndex = 0;
            phraseSeed++;
            restTicks = 2 * Math.max(2, noteIntervalTicks);
        }
    }

    /** Recheck the session during play. */
    private boolean stillValid(ServerLevel level) {
        if (!EIServerConfig.aurasEnabledSafe()) return inhibit("auras disabled (general.enabled)");
        if (!combatAllowsPerforming()) return inhibit("in combat");
        if (host.getLastHurtByMob() != null && host.tickCount - host.getLastHurtByMobTimestamp() < 40) {
            return inhibit("hurt");
        }
        ItemStack stack = perf.instrumentStack();
        ResourceLocation id = stack.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !id.equals(instrumentId) || !InstrumentEligibility.isPlayable(stack, tier)) {
            return inhibit("instrument changed, missing or broken");
        }
        BuffTier buffTier = tier == PerformerTier.MOBILE ? BuffTier.MOBILE : BuffTier.STATIONARY;
        if (AuraRegistry.resolvedPatterns(buffTier, instrumentId).requiresPattern()
                && EIServerConfig.npcPatternPolicySafe() != com.crims.effectiveinstruments.melody.NpcPatternPolicy.LEGACY_AUTOMATIC) {
            return inhibit("pattern required by npcPatternPolicy (" + EIServerConfig.npcPatternPolicySafe() + ")");
        }
        if (!phraseOnly && CompanionSettings.get(level.getServer()).mode(host.getUUID()) == CompanionSettings.Mode.QUIET) {
            return inhibit("quiet (companion setting)");
        }
        if (!perf.canPerformNow(level)) return inhibit("host veto (work, owner offline, state)");
        if (!PerformanceAdmission.refresh(host.getUUID(), slot(level), level.getGameTime())) {
            return inhibit("moved into a full chunk");
        }
        AuraPreset preset = currentPreset();
        String nowId = preset == null ? null : preset.id();
        if (!java.util.Objects.equals(nowId, auraId)) {
            // Choice or data changed: release the old aura and continue with the new one.
            AuraManager.stopPerformer(host.getUUID(), StopReason.AURA_CHANGED);
            auraId = nowId;
            if (preset != null && preset.isOffensive() && adapter != null && !NpcPolicy.adapterOffensiveAllowed(adapter)) {
                return inhibit("offensive auras disabled for " + adapter);
            }
        }
        return true;
    }

    private PerformanceAdmission.Slot slot(ServerLevel level) {
        UUID owner = perf == null ? null : perf.ownerUuid().orElse(null);
        return new PerformanceAdmission.Slot(level.dimension().location().toString(),
                host.chunkPosition().toLong(), owner);
    }

    protected void transitionTo(State next) {
        this.state = next;
        this.stateTicks = 0;
    }

    /** True once the cooldown deadline (server game time) has passed. */
    protected boolean coolDownElapsed() {
        if (nextEligibleGameTime == GameClock.NEVER) return true;
        long now = host.level().getGameTime();
        // A clock that moved backwards (another world, /time set) must not lock the performer out.
        return now >= nextEligibleGameTime || nextEligibleGameTime - now > Math.max(1, cooldownTicks);
    }

    /**
     * The aura this performer plays: its stored (companion) choice for the instrument
     * and tier, else the instrument's default. {@code null} for Off or no usable aura.
     */
    @Nullable
    protected AuraPreset currentPreset() {
        if (perf == null || instrumentId == null) return null;
        BuffTier buffTier = tier == PerformerTier.MOBILE ? BuffTier.MOBILE : BuffTier.STATIONARY;
        AuraSelections.Choice choice = AuraSelections.get(host.getServer()).get(host.getUUID(), buffTier, instrumentId);
        SelectionRules.Outcome out = AuraRegistry.resolveChoice(buffTier, instrumentId, choice);
        if (out.auraId() == null) return null;
        return AuraRegistry.getById(out.auraId()).filter(AuraPreset::enabled).orElse(null);
    }

    /** Current state (diagnostics). */
    public State state() {
        return state;
    }

    public PerformerTier tier() {
        return tier;
    }

    @Nullable
    public String adapter() {
        return adapter;
    }

    private boolean inhibit(String why) {
        INHIBITION.put(host.getUUID(), why);
        return false;
    }

    /** Last reason a performer did not (or stopped) playing, for {@code npcs diagnose}. */
    @Nullable
    public static String inhibitionOf(UUID host) {
        return INHIBITION.get(host);
    }

    public static void forget(UUID host) {
        INHIBITION.remove(host);
    }

    /** Whether the host's stored choice is Off (practice). */
    protected boolean isOff(ServerLevel level) {
        if (instrumentId == null) return false;
        BuffTier buffTier = tier == PerformerTier.MOBILE ? BuffTier.MOBILE : BuffTier.STATIONARY;
        return AuraSelections.get(level.getServer()).get(host.getUUID(), buffTier, instrumentId).mode() == SelectionMode.OFF;
    }
}
