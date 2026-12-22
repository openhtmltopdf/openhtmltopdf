package com.openhtmltopdf.render;

/**
 * Resolves the flexible lengths of one flex line, CSS Flexbox 9.7.
 * Sizes are those of the content boxes; <code>space</code> is the size of the container
 * less gaps, margins, borders and padding.
 */
final class FlexLengths {
    /** Larger than any page, but sums and products of it stay finite. */
    static final double MAX_SIZE = 1e9;

    private FlexLengths() {
    }

    /**
     * A size or factor from a style can be infinite or, as a percentage of 0, not a number.
     */
    static double limit(double value, double max) {
        return value >= 0 ? Math.min(value, max) : 0;
    }

    private static double[] limit(double[] values, double max) {
        double[] result = new double[values.length];
        for (int i = 0; i < values.length; i++) {
            result[i] = limit(values[i], max);
        }
        return result;
    }

    static int[] resolve(double space, double[] base, double[] min, double[] max, double[] grow, double[] shrink) {
        int n = base.length;
        base = limit(base, MAX_SIZE);
        min = limit(min, MAX_SIZE);
        max = limit(max, MAX_SIZE);
        grow = limit(grow, Float.MAX_VALUE);
        shrink = limit(shrink, Float.MAX_VALUE);

        double[] size = new double[n];
        boolean[] frozen = new boolean[n];

        double sumHypothetical = 0;
        for (int i = 0; i < n; i++) {
            size[i] = clamp(base[i], min[i], max[i]);
            sumHypothetical += size[i];
        }
        boolean growing = sumHypothetical < space;

        for (int i = 0; i < n; i++) {
            double factor = growing ? grow[i] : shrink[i];
            frozen[i] = factor == 0 || (growing ? base[i] > size[i] : base[i] < size[i]);
        }

        double initialFree = free(space, base, size, frozen);

        // Every round freezes an item at least.
        for (int round = 0; round < n; round++) {
            double sumFactors = 0;
            double sumScaled = 0;
            for (int i = 0; i < n; i++) {
                if (!frozen[i]) {
                    sumFactors += growing ? grow[i] : shrink[i];
                    sumScaled += shrink[i] * base[i];
                }
            }
            if (sumFactors == 0) {
                break;
            }

            double free = free(space, base, size, frozen);
            if (sumFactors < 1 && Math.abs(initialFree * sumFactors) < Math.abs(free)) {
                free = initialFree * sumFactors;
            }

            double violation = 0;
            double[] target = new double[n];
            for (int i = 0; i < n; i++) {
                if (frozen[i]) {
                    continue;
                }
                double t = base[i];
                if (growing) {
                    t += free * grow[i] / sumFactors;
                } else if (sumScaled > 0) {
                    t += free * shrink[i] * base[i] / sumScaled;
                }
                target[i] = t;
                size[i] = clamp(t, min[i], max[i]);
                violation += size[i] - t;
            }

            for (int i = 0; i < n; i++) {
                if (!frozen[i]) {
                    double v = size[i] - target[i];
                    frozen[i] = Math.abs(violation) < 1e-6 || (violation > 0 ? v > 0 : v < 0);
                }
            }
        }

        // Round the edges rather than the sizes, so no pixel is lost along the line.
        int[] result = new int[n];
        double edge = 0;
        for (int i = 0; i < n; i++) {
            result[i] = (int) (Math.round(edge + size[i]) - Math.round(edge));
            edge += size[i];
        }
        return result;
    }

    private static double free(double space, double[] base, double[] size, boolean[] frozen) {
        double free = space;
        for (int i = 0; i < base.length; i++) {
            free -= frozen[i] ? size[i] : base[i];
        }
        return free;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(0, Math.max(min, Math.min(max, value)));
    }
}
