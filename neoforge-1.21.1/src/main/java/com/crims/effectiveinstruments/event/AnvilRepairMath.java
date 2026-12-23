package com.crims.effectiveinstruments.event;

/**
 * 1.7.0 (handoff §6 "Anvil repairs"): the anvil arithmetic, pure and widened.
 * Every intermediate is computed in {@code long} and clamped once, so JSON-derived
 * maxima and repair values can never overflow; results are always within
 * {@code [0, max]} and costs within {@code [0, Integer.MAX_VALUE]}.
 */
public final class AnvilRepairMath {

    /** Result of one repair, or {@code null} when it would not gain anything. */
    public record Repair(int newDurability, int materialsUsed, int levelCost, int nextRepairCost) {}

    /** Vanilla {@code AnvilMenu.calculateIncreasedRepairCost}: {@code prev * 2 + 1}, saturating. */
    public static int increasedRepairCost(int prev) {
        long next = (long) Math.max(0, prev) * 2L + 1L;
        return (int) Math.min(Integer.MAX_VALUE, next);
    }

    /**
     * Combine two copies. Prior work is the larger of the two inputs' repair costs
     * (vanilla's rule), so a heavily-worked right-hand copy cannot launder its cost.
     */
    public static Repair combine(int max, int leftCurrent, int rightCurrent, int bonusPercent,
                                 int leftRepairCost, int rightRepairCost) {
        if (max <= 0 || leftCurrent >= max) return null;
        long bonus = (long) max * Math.max(0, Math.min(100, bonusPercent)) / 100L;
        long sum = (long) Math.max(0, leftCurrent) + Math.max(0, rightCurrent) + bonus;
        int next = (int) Math.min(max, sum);
        if (next <= leftCurrent) return null; // no gain: no recipe
        int nextCost = increasedRepairCost(Math.max(leftRepairCost, rightRepairCost));
        long level = (long) nextCost + 2L;
        return new Repair(next, 1, (int) Math.min(Integer.MAX_VALUE, level), nextCost);
    }

    /** Material repair: one unit per {@code perUnit} missing points (rounded up), bounded by the stack. */
    public static Repair material(int max, int current, int perUnit, int stackCount, int leftRepairCost) {
        if (max <= 0 || current >= max || stackCount <= 0) return null;
        long needed = (long) max - Math.max(0, current);
        long unit = Math.max(1, perUnit);
        long units = Math.min(stackCount, (needed + unit - 1) / unit);
        if (units <= 0) return null;
        long restored = Math.min(needed, units * unit);
        int next = (int) Math.min(max, Math.max(0, current) + restored);
        if (next <= current) return null;
        int nextCost = increasedRepairCost(leftRepairCost);
        long level = (long) nextCost + units * 2L;
        return new Repair(next, (int) units, (int) Math.min(Integer.MAX_VALUE, level), nextCost);
    }

    private AnvilRepairMath() {}
}
