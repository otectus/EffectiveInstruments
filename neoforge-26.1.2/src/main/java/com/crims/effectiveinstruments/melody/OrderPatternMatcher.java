package com.crims.effectiveinstruments.melody;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 1.8.0: bounded, pure note-order recognition state machine shared across all
 * loaders and instrument tiers.
 *
 * <p>Behavioral invariants:
 * <ul>
 *   <li><b>Order, not rhythm:</b> arbitrary pauses up to {@code inactivityResetTicks}
 *       never penalize or reset a live partial sequence.</li>
 *   <li><b>Held release immunity:</b> {@code isRelease == true} never advances,
 *       counts, or resets a sequence.</li>
 *   <li><b>Session-generation safety:</b> delayed or out-of-session notes with a
 *       mismatched {@code sessionGeneration} are rejected without mutating state.</li>
 *   <li><b>Same-tick chord safety:</b> an identical note repeated on the exact same
 *       server tick is deduplicated; two distinct notes on the same tick constitute
 *       an unordered chord and reset partial progress rather than fabricating order
 *       from packet arrival.</li>
 *   <li><b>No unintended aura activation:</b> in {@link ActivationPolicy#SELECTED_PATTERN}
 *       (single target sequence), KMP longest-proper-prefix retention keeps progress
 *       smoothly on mistyped notes; in {@link ActivationPolicy#PATTERN_SELECTS_AURA}
 *       (prefix-free multi-aura catalog), a mistyped note resets to at most the
 *       single new note ({@code length <= 1 < MIN_LENGTH}), guaranteeing a failed
 *       attempt at one aura can never accidentally complete a different aura.</li>
 * </ul>
 */
public final class OrderPatternMatcher {

    public enum Status {
        /** Partial sequence advanced ({@code matchedCount > 0}). */
        PROGRESS,
        /** Full sequence matched; {@code matchedAuraId} is non-null. */
        MATCHED,
        /** Mistyped note left zero partial progress. */
        RESET_MISMATCH,
        /** Two distinct notes arrived on the same tick; partial progress cleared. */
        RESET_CHORD,
        /** Held-note release event; ignored completely. */
        IGNORED_RELEASE,
        /** Duplicate of the exact same note on the exact same tick; ignored. */
        IGNORED_DUPLICATE,
        /** Event belonged to a stale session generation; rejected. */
        REJECTED_STALE_SESSION,
        /** Note token was outside the instrument's canonical domain; rejected. */
        REJECTED_INVALID_NOTE,
        /** No runnable pattern exists for the current selection/instrument. */
        NO_TARGET_PATTERN
    }

    /**
     * Result of feeding one note event to the matcher.
     *
     * @param status        transition outcome
     * @param matchedCount  current partial note count ({@code patternLength} on {@link Status#MATCHED})
     * @param patternLength target pattern length (or minimum candidate length when narrowing)
     * @param matchedAuraId completed aura id on {@link Status#MATCHED}, else {@code null}
     * @param candidateAura expected or uniquely narrowed aura id during progress, else {@code null}
     */
    public record StepOutcome(
            Status status,
            int matchedCount,
            int patternLength,
            @Nullable String matchedAuraId,
            @Nullable String candidateAura
    ) {
        public boolean isMatch() {
            return status == Status.MATCHED && matchedAuraId != null;
        }
    }

    private long sessionGeneration;
    private ActivationPolicy policy = ActivationPolicy.LEGACY_ACTIVITY;
    private NoteDomain domain = NoteDomain.GRID_3X7;
    @Nullable
    private String selectedAuraId;
    private Map<String, List<String>> activePatterns = Map.of();
    private int inactivityResetTicks = 200;

    private final List<String> buffer = new ArrayList<>(PatternGenerator.MAX_LENGTH);
    private long lastNoteTick = Long.MIN_VALUE;
    @Nullable
    private String lastSameTickNote;
    private boolean sameTickChordPoisoned;

    /** Configure or reconfigure the matcher for a bound session, clearing partial progress. */
    public void configure(
            long sessionGeneration,
            ActivationPolicy policy,
            NoteDomain domain,
            @Nullable String selectedAuraId,
            Map<String, List<String>> activePatterns,
            int inactivityResetTicks
    ) {
        this.sessionGeneration = sessionGeneration;
        this.policy = Objects.requireNonNull(policy, "policy");
        this.domain = Objects.requireNonNull(domain, "domain");
        this.selectedAuraId = selectedAuraId;
        this.activePatterns = activePatterns == null ? Map.of() : activePatterns;
        this.inactivityResetTicks = Math.max(1, inactivityResetTicks);
        resetProgress();
    }

    /** Update only the target aura in {@link ActivationPolicy#SELECTED_PATTERN}, resetting partial notes if changed. */
    public void updateSelectedAura(@Nullable String nextSelectedAuraId, int nextInactivityResetTicks) {
        this.inactivityResetTicks = Math.max(1, nextInactivityResetTicks);
        if (!Objects.equals(this.selectedAuraId, nextSelectedAuraId)) {
            this.selectedAuraId = nextSelectedAuraId;
            resetProgress();
        }
    }

    /** Clear partial sequence progress without changing session generation. */
    public void resetProgress() {
        buffer.clear();
        lastNoteTick = Long.MIN_VALUE;
        lastSameTickNote = null;
        sameTickChordPoisoned = false;
    }

    public long sessionGeneration() {
        return sessionGeneration;
    }

    public ActivationPolicy policy() {
        return policy;
    }

    public NoteDomain domain() {
        return domain;
    }

    @Nullable
    public String selectedAuraId() {
        return selectedAuraId;
    }

    public int matchedCount(long nowGameTime) {
        expireIfStale(nowGameTime);
        return buffer.size();
    }

    /** Expected target length for UI display ({@code 0} when no target pattern applies). */
    public int expectedLength(long nowGameTime) {
        expireIfStale(nowGameTime);
        if (policy == ActivationPolicy.SELECTED_PATTERN) {
            List<String> target = selectedAuraId == null ? null : activePatterns.get(selectedAuraId);
            return target == null ? 0 : target.size();
        }
        if (policy == ActivationPolicy.PATTERN_SELECTS_AURA) {
            return candidateMinLength(buffer);
        }
        return 0;
    }

    /** Uniquely narrowed candidate aura id for UI hints, or {@code selectedAuraId} in {@code SELECTED_PATTERN}. */
    @Nullable
    public String expectedAuraId(long nowGameTime) {
        expireIfStale(nowGameTime);
        if (policy == ActivationPolicy.SELECTED_PATTERN) {
            return selectedAuraId != null && activePatterns.containsKey(selectedAuraId) ? selectedAuraId : null;
        }
        if (policy == ActivationPolicy.PATTERN_SELECTS_AURA && !buffer.isEmpty()) {
            return uniqueCandidateAura(buffer);
        }
        return null;
    }

    /** Process one server-verified note event. */
    public StepOutcome step(long eventSessionGeneration, @Nullable String rawToken, boolean isRelease, long gameTime) {
        if (isRelease) {
            return new StepOutcome(Status.IGNORED_RELEASE, buffer.size(), currentReferenceLength(), null, currentCandidate());
        }
        if (eventSessionGeneration != this.sessionGeneration) {
            return new StepOutcome(Status.REJECTED_STALE_SESSION, buffer.size(), currentReferenceLength(), null, currentCandidate());
        }
        String token = domain.normalizeToken(rawToken);
        if (token == null) {
            return new StepOutcome(Status.REJECTED_INVALID_NOTE, buffer.size(), currentReferenceLength(), null, currentCandidate());
        }

        // Expire forgotten partial fragments after prolonged inactivity (no tempo grading).
        expireIfStale(gameTime);

        // Same-tick chord vs duplicate handling.
        if (lastNoteTick != Long.MIN_VALUE && gameTime == lastNoteTick) {
            if (sameTickChordPoisoned) {
                return new StepOutcome(Status.RESET_CHORD, 0, currentReferenceLength(), null, null);
            }
            if (token.equals(lastSameTickNote)) {
                return new StepOutcome(Status.IGNORED_DUPLICATE, buffer.size(), currentReferenceLength(), null, currentCandidate());
            }
            buffer.clear();
            sameTickChordPoisoned = true;
            lastSameTickNote = null;
            return new StepOutcome(Status.RESET_CHORD, 0, currentReferenceLength(), null, null);
        }
        if (lastNoteTick == Long.MIN_VALUE || gameTime > lastNoteTick) {
            lastNoteTick = gameTime;
            lastSameTickNote = token;
            sameTickChordPoisoned = false;
        } else {
            // Non-monotonic tick should never occur on GameClock; reject safely without advancing.
            return new StepOutcome(Status.REJECTED_STALE_SESSION, buffer.size(), currentReferenceLength(), null, currentCandidate());
        }

        if (policy == ActivationPolicy.SELECTED_PATTERN) {
            return stepSelectedPattern(token);
        }
        if (policy == ActivationPolicy.PATTERN_SELECTS_AURA) {
            return stepSelectsAura(token);
        }
        return new StepOutcome(Status.NO_TARGET_PATTERN, 0, 0, null, null);
    }

    private StepOutcome stepSelectedPattern(String token) {
        List<String> target = selectedAuraId == null ? null : activePatterns.get(selectedAuraId);
        if (target == null || target.isEmpty()) {
            buffer.clear();
            return new StepOutcome(Status.NO_TARGET_PATTERN, 0, 0, null, null);
        }
        int k = buffer.size();
        if (k < target.size() && token.equals(target.get(k))) {
            buffer.add(token);
            if (buffer.size() == target.size()) {
                int fullLen = target.size();
                buffer.clear();
                return new StepOutcome(Status.MATCHED, fullLen, fullLen, selectedAuraId, selectedAuraId);
            }
            return new StepOutcome(Status.PROGRESS, buffer.size(), target.size(), null, selectedAuraId);
        }

        // Mistyped note against the single chosen target: retain longest valid proper prefix (KMP).
        List<String> attempt = new ArrayList<>(buffer.size() + 1);
        attempt.addAll(buffer);
        attempt.add(token);
        buffer.clear();
        int maxKeep = Math.min(target.size() - 1, attempt.size() - 1);
        for (int len = maxKeep; len >= 1; len--) {
            boolean matchesPrefix = true;
            int offset = attempt.size() - len;
            for (int i = 0; i < len; i++) {
                if (!attempt.get(offset + i).equals(target.get(i))) {
                    matchesPrefix = false;
                    break;
                }
            }
            if (matchesPrefix) {
                for (int i = 0; i < len; i++) buffer.add(target.get(i));
                break;
            }
        }
        if (buffer.isEmpty()) {
            return new StepOutcome(Status.RESET_MISMATCH, 0, target.size(), null, selectedAuraId);
        }
        return new StepOutcome(Status.PROGRESS, buffer.size(), target.size(), null, selectedAuraId);
    }

    private StepOutcome stepSelectsAura(String token) {
        if (activePatterns.isEmpty()) {
            buffer.clear();
            return new StepOutcome(Status.NO_TARGET_PATTERN, 0, 0, null, null);
        }
        buffer.add(token);
        String exactMatch = findExactMatch(buffer);
        if (exactMatch != null) {
            int fullLen = buffer.size();
            buffer.clear();
            return new StepOutcome(Status.MATCHED, fullLen, fullLen, exactMatch, exactMatch);
        }
        if (isPrefixOfAny(buffer)) {
            return new StepOutcome(Status.PROGRESS, buffer.size(),
                    candidateMinLength(buffer), null, uniqueCandidateAura(buffer));
        }

        // Mismatch in multi-aura mode: NEVER fall back to multi-note suffixes (which could
        // accidentally complete an unintended aura). Restart at [token] (length 1 < MIN_LENGTH)
        // only if [token] starts at least one configured pattern.
        buffer.clear();
        List<String> single = List.of(token);
        if (isPrefixOfAny(single)) {
            buffer.add(token);
            return new StepOutcome(Status.PROGRESS, 1,
                    candidateMinLength(buffer), null, uniqueCandidateAura(buffer));
        }
        return new StepOutcome(Status.RESET_MISMATCH, 0, minConfiguredLength(), null, null);
    }

    private void expireIfStale(long nowGameTime) {
        if (!buffer.isEmpty() && lastNoteTick != Long.MIN_VALUE
                && nowGameTime > lastNoteTick
                && (nowGameTime - lastNoteTick) > inactivityResetTicks) {
            buffer.clear();
            lastSameTickNote = null;
            sameTickChordPoisoned = false;
        }
    }

    @Nullable
    private String findExactMatch(List<String> candidate) {
        for (Map.Entry<String, List<String>> e : activePatterns.entrySet()) {
            if (e.getValue().equals(candidate)) return e.getKey();
        }
        return null;
    }

    private boolean isPrefixOfAny(List<String> prefix) {
        for (List<String> seq : activePatterns.values()) {
            if (PatternGenerator.isPrefix(prefix, seq)) return true;
        }
        return false;
    }

    @Nullable
    private String uniqueCandidateAura(List<String> prefix) {
        String found = null;
        for (Map.Entry<String, List<String>> e : activePatterns.entrySet()) {
            if (PatternGenerator.isPrefix(prefix, e.getValue())) {
                if (found != null) return null;
                found = e.getKey();
            }
        }
        return found;
    }

    private int candidateMinLength(List<String> prefix) {
        int best = Integer.MAX_VALUE;
        for (List<String> seq : activePatterns.values()) {
            if (prefix.isEmpty() || PatternGenerator.isPrefix(prefix, seq)) {
                best = Math.min(best, seq.size());
            }
        }
        return best == Integer.MAX_VALUE ? minConfiguredLength() : best;
    }

    private int minConfiguredLength() {
        int best = Integer.MAX_VALUE;
        for (List<String> seq : activePatterns.values()) {
            best = Math.min(best, seq.size());
        }
        return best == Integer.MAX_VALUE ? 0 : best;
    }

    private int currentReferenceLength() {
        if (policy == ActivationPolicy.SELECTED_PATTERN) {
            List<String> target = selectedAuraId == null ? null : activePatterns.get(selectedAuraId);
            return target == null ? 0 : target.size();
        }
        if (policy == ActivationPolicy.PATTERN_SELECTS_AURA) {
            return candidateMinLength(buffer);
        }
        return 0;
    }

    @Nullable
    private String currentCandidate() {
        if (policy == ActivationPolicy.SELECTED_PATTERN) return selectedAuraId;
        if (policy == ActivationPolicy.PATTERN_SELECTS_AURA && !buffer.isEmpty()) return uniqueCandidateAura(buffer);
        return null;
    }
}
