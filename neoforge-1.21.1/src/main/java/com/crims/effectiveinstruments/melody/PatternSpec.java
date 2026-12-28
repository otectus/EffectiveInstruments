package com.crims.effectiveinstruments.melody;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;

/**
 * 1.8.0: authored or auto-generated note-sequence specification for one aura on an
 * instrument.
 */
public record PatternSpec(
        Mode mode,
        List<String> fixedNotes,
        int minLength,
        int maxLength,
        @Nullable List<String> customAlphabet
) {
    public enum Mode { FIXED, GENERATED }

    public PatternSpec {
        Objects.requireNonNull(mode, "mode");
        fixedNotes = fixedNotes == null ? List.of() : List.copyOf(fixedNotes);
        customAlphabet = customAlphabet == null || customAlphabet.isEmpty() ? null : List.copyOf(customAlphabet);
        if (mode == Mode.FIXED) {
            if (fixedNotes.size() < PatternGenerator.MIN_LENGTH || fixedNotes.size() > PatternGenerator.MAX_LENGTH) {
                throw new IllegalArgumentException("Fixed pattern length must be between "
                        + PatternGenerator.MIN_LENGTH + " and " + PatternGenerator.MAX_LENGTH);
            }
            minLength = fixedNotes.size();
            maxLength = fixedNotes.size();
        } else {
            if (minLength < PatternGenerator.MIN_LENGTH || maxLength > PatternGenerator.MAX_LENGTH || minLength > maxLength) {
                throw new IllegalArgumentException("Generated pattern bounds must satisfy "
                        + PatternGenerator.MIN_LENGTH + " <= minLength <= maxLength <= " + PatternGenerator.MAX_LENGTH);
            }
        }
    }

    public static PatternSpec fixed(List<String> notes) {
        return new PatternSpec(Mode.FIXED, notes, notes.size(), notes.size(), null);
    }

    public static PatternSpec generated(int length) {
        return new PatternSpec(Mode.GENERATED, List.of(), length, length, null);
    }

    public static PatternSpec generated(int minLength, int maxLength, @Nullable List<String> customAlphabet) {
        return new PatternSpec(Mode.GENERATED, List.of(), minLength, maxLength, customAlphabet);
    }
}
