package com.openhtmltopdf.render;

import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.util.Arrays;

import com.openhtmltopdf.css.style.derived.BorderPropertySet;

/**
 * The shape of a blurred box shadow: a rectangle with rounded corners after a gaussian
 * blur, whose standard deviation is half the blur radius (CSS Backgrounds 3, 6.1.2).
 *
 * <p>The coverage at a point has a closed form for a plain rectangle, the product of one
 * falloff per axis, and needs one sum over the height of the corners for a rounded one.
 * {@link #createGrid(int)} works it out on a grid that is only fine where the coverage
 * changes, so an output device can paint the shadow as a smooth shading, without a bitmap
 * of the shadow's size.</p>
 *
 * <p>Coordinates are relative to the top left of the rectangle before the blur. Two
 * shadows are equal if they have the same shape, wherever they are and whatever their
 * color.</p>
 */
public final class BlurredShadow {
    /** How far the blur reaches, in standard deviations: 0.1% coverage is left there. */
    private static final double REACH = 3;

    /** Grid step in standard deviations. Between grid points at most 0.5% is lost. */
    private static final double GRID_STEP = 0.4;

    private final float _width;
    private final float _height;
    private final float _sigma;

    // Horizontal and vertical radius of the top left, top right, bottom right and
    // bottom left corner.
    private final float[] _radii;

    /**
     * @param bounds the shadow before the blur, of which only the size is used
     * @param border has the radii of the shadow's corners
     */
    public BlurredShadow(Rectangle bounds, BorderPropertySet border, float blurRadius) {
        BorderPropertySet normalized = border.normalizedInstance(new Rectangle(bounds.width, bounds.height));

        _width = bounds.width;
        _height = bounds.height;
        _sigma = blurRadius / 2;
        _radii = new float[] {
                normalized.getTopLeft().right(), normalized.getTopLeft().left(),
                normalized.getTopRight().left(), normalized.getTopRight().right(),
                normalized.getBottomRight().right(), normalized.getBottomRight().left(),
                normalized.getBottomLeft().left(), normalized.getBottomLeft().right(),
        };
        for (int i = 0; i < _radii.length; i += 2) {
            // A corner is only round if both of its radii are.
            if (!(_radii[i] > 0 && _radii[i + 1] > 0)) {
                _radii[i] = 0;
                _radii[i + 1] = 0;
            }
        }
    }

    /** How far a shadow with this blur radius reaches out of its rectangle. */
    public static float reach(float blurRadius) {
        return (float) (REACH * blurRadius / 2);
    }

    /** The area the blurred shadow covers. */
    public Rectangle2D getBounds() {
        float reach = reach(2 * _sigma);
        return new Rectangle2D.Float(-reach, -reach, _width + 2 * reach, _height + 2 * reach);
    }

    /**
     * @param maxStepsPerSide limits the grid where the blur is very small compared to
     *        the radius of the corners: the most steps for one side of the shadow
     */
    public Grid createGrid(int maxStepsPerSide) {
        double[] xs = gridLines(_width, Math.max(_radii[0], _radii[6]), Math.max(_radii[2], _radii[4]), maxStepsPerSide);
        double[] ys = gridLines(_height, Math.max(_radii[1], _radii[3]), Math.max(_radii[5], _radii[7]), maxStepsPerSide);

        double[] slices = slices();
        int sliceCount = slices.length - 1;

        // The shadow is cut into horizontal slices. Each one is a rectangle, and the blur
        // of a rectangle is the product of its horizontal and its vertical falloff.
        double[][] horizontal = new double[sliceCount][xs.length];
        for (int s = 0; s < sliceCount; s++) {
            double middle = (slices[s] + slices[s + 1]) / 2;
            double left = Math.max(
                    cornerInset(middle, _radii[0], _radii[1]),
                    cornerInset(_height - middle, _radii[6], _radii[7]));
            double right = _width - Math.max(
                    cornerInset(middle, _radii[2], _radii[3]),
                    cornerInset(_height - middle, _radii[4], _radii[5]));
            for (int x = 0; x < xs.length; x++) {
                horizontal[s][x] = Math.max(0, normal((xs[x] - left) / _sigma) - normal((xs[x] - right) / _sigma));
            }
        }

        float[][] coverage = new float[ys.length][xs.length];
        for (int y = 0; y < ys.length; y++) {
            double[] row = new double[xs.length];
            double above = normal((ys[y] - slices[0]) / _sigma);
            for (int s = 0; s < sliceCount; s++) {
                double below = normal((ys[y] - slices[s + 1]) / _sigma);
                double vertical = above - below;
                above = below;
                if (vertical > 0) {
                    for (int x = 0; x < xs.length; x++) {
                        row[x] += vertical * horizontal[s][x];
                    }
                }
            }
            for (int x = 0; x < xs.length; x++) {
                coverage[y][x] = (float) Math.min(1, row[x]);
            }
        }

        return new Grid(xs, ys, coverage);
    }

    /**
     * Grid lines along one axis: evenly spaced where the coverage changes, at the start
     * and at the end, with a single step over what is in between.
     */
    private double[] gridLines(double size, double startRadius, double endRadius, int maxSteps) {
        double reach = REACH * _sigma;
        double startEnd = startRadius + reach;
        double endStart = size - endRadius - reach;

        if (startEnd >= endStart) {
            return evenly(-reach, size + reach, 2 * maxSteps);
        }

        double[] start = evenly(-reach, startEnd, maxSteps);
        double[] end = evenly(endStart, size + reach, maxSteps);
        double[] all = Arrays.copyOf(start, start.length + end.length);
        System.arraycopy(end, 0, all, start.length, end.length);
        return all;
    }

    private double[] evenly(double from, double to, int maxSteps) {
        int steps = (int) Math.max(1, Math.min(maxSteps, Math.ceil((to - from) / (GRID_STEP * _sigma))));
        double[] lines = new double[steps + 1];
        for (int i = 0; i <= steps; i++) {
            lines[i] = from + (to - from) * i / steps;
        }
        return lines;
    }

    /**
     * Where to cut the shadow into slices: often within the height of rounded corners,
     * more so towards the top and bottom edge where they are flat, and not in between.
     */
    private double[] slices() {
        double[] cuts = { 0, _height };
        for (int i = 0; i < _radii.length; i += 2) {
            double radius = _radii[i + 1];
            if (radius > 0) {
                int count = (int) Math.max(8, Math.min(128, Math.ceil(4 * Math.max(_radii[i], radius) / _sigma)));
                double[] corner = new double[count];
                for (int k = 0; k < count; k++) {
                    double y = radius * (1 - Math.cos(Math.PI / 2 * (k + 1) / count));
                    corner[k] = i < 4 ? y : _height - y;
                }
                int length = cuts.length;
                cuts = Arrays.copyOf(cuts, length + count);
                System.arraycopy(corner, 0, cuts, length, count);
            }
        }
        for (int i = 0; i < cuts.length; i++) {
            cuts[i] = Math.max(0, Math.min(_height, cuts[i]));
        }
        return Arrays.stream(cuts).sorted().distinct().toArray();
    }

    /** How far a corner moves the side in, at this distance from the top or bottom edge. */
    private static double cornerInset(double distance, double radiusX, double radiusY) {
        if (distance >= radiusY) {
            return 0;
        }
        double t = 1 - distance / radiusY;
        return radiusX * (1 - Math.sqrt(1 - t * t));
    }

    /**
     * The cumulative normal distribution, by formula 26.2.17 of Abramowitz and Stegun,
     * which is off by less than 1e-7.
     */
    private static double normal(double x) {
        if (x < 0) {
            return 1 - normal(-x);
        }
        double t = 1 / (1 + 0.2316419 * x);
        double poly = t * (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))));
        return 1 - Math.exp(-x * x / 2) / Math.sqrt(2 * Math.PI) * poly;
    }

    @Override
    public int hashCode() {
        return 31 * (31 * (31 * Float.hashCode(_width) + Float.hashCode(_height)) + Float.hashCode(_sigma))
                + Arrays.hashCode(_radii);
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof BlurredShadow)) {
            return false;
        }
        BlurredShadow other = (BlurredShadow) obj;
        return _width == other._width && _height == other._height && _sigma == other._sigma
                && Arrays.equals(_radii, other._radii);
    }

    /**
     * The coverage, from 0 to 1, where the grid lines cross. In between it is to be
     * interpolated.
     */
    public static final class Grid {
        private final double[] _xs;
        private final double[] _ys;
        private final float[][] _coverage;

        private Grid(double[] xs, double[] ys, float[][] coverage) {
            _xs = xs;
            _ys = ys;
            _coverage = coverage;
        }

        public int getColumnCount() {
            return _xs.length;
        }

        public int getRowCount() {
            return _ys.length;
        }

        public double getX(int column) {
            return _xs[column];
        }

        public double getY(int row) {
            return _ys[row];
        }

        public float getCoverage(int column, int row) {
            return _coverage[row][column];
        }

        /** The interpolated coverage at any point, 0 outside the grid. */
        public double coverageAt(double x, double y) {
            int column = cell(_xs, x);
            int row = cell(_ys, y);
            if (column < 0 || row < 0) {
                return 0;
            }
            double fx = (x - _xs[column]) / (_xs[column + 1] - _xs[column]);
            double fy = (y - _ys[row]) / (_ys[row + 1] - _ys[row]);
            double top = _coverage[row][column] * (1 - fx) + _coverage[row][column + 1] * fx;
            double bottom = _coverage[row + 1][column] * (1 - fx) + _coverage[row + 1][column + 1] * fx;
            return top * (1 - fy) + bottom * fy;
        }

        private static int cell(double[] lines, double value) {
            if (!(value >= lines[0] && value < lines[lines.length - 1])) {
                return -1;
            }
            int found = Arrays.binarySearch(lines, value);
            return found >= 0 ? found : -found - 2;
        }
    }
}
