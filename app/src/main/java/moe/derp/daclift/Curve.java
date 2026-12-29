package moe.derp.daclift;

final class Curve {
    static final int DEFAULT = 9, MAX = 12;

    static final int DEFAULT_START = 50, MAX_START = 99;

    static int firstStep(int max, int start) {
        return (int) ((long) start * max / 100) + 1;
    }

    static int mb(int tick, int max, int peakDb) {
        return mb(tick, max, peakDb, DEFAULT_START);
    }

    // Interpolate from the exact percentage, not from a rounded volume step.
    static int mb(int tick, int max, int peakDb, int start) {
        if (tick <= 0 || tick > max || peakDb < 1 || peakDb > MAX
                || start < 0 || start > MAX_START || tick < firstStep(max, start)) return 0;
        double fraction = (100.0 * tick - (double) start * max) / ((100.0 - start) * max);
        // Even on very fine volume scales, the first step above start must be positive.
        return Math.max(1, (int) Math.round(100 * peakDb * fraction));
    }
}
