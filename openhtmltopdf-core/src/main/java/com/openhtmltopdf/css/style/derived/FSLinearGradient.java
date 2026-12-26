package com.openhtmltopdf.css.style.derived;

import java.util.ArrayList;
import java.util.List;
import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.css.parser.CSSPrimitiveValue;
import com.openhtmltopdf.css.parser.FSColor;
import com.openhtmltopdf.css.parser.FSFunction;
import com.openhtmltopdf.css.parser.FSRGBColor;
import com.openhtmltopdf.css.parser.PropertyValue;
import com.openhtmltopdf.css.parser.Token;
import com.openhtmltopdf.css.parser.property.Conversions;
import com.openhtmltopdf.css.style.CalculatedStyle;
import com.openhtmltopdf.css.style.CssContext;

public class FSLinearGradient {

    /**
     * A stop point which does not yet have a length.
     * We need all the stop points first before we can calculate
     * a length for intermediate stop points without a length.
     */
    private static class IntermediateStopPoint {
        private final FSColor _color;

        IntermediateStopPoint(FSColor color) {
            _color = color;
        }

        public FSColor getColor() {
            return _color;
        }
    }

    public static class StopPoint extends IntermediateStopPoint {
        private final float _length;

        StopPoint(FSColor color, float length) {
            super(color);
            this._length = length;
        }

        public float getLength() {
            return _length;
        }

        @Override
        public String toString() {
            return "StopPoint [length=" + _length +
            ", color=" + getColor() + "]";
        }
    }

    /**
     * Keeps the gradient axis from collapsing to a point when every stop point
     * of the gradient sits at the same position.
     */
    private static final float MIN_AXIS_LENGTH = 0.01f;

    private final List<StopPoint> _stopPoints;
    private final float _angle;
    private int x1;
    private int x2;
    private int y1;
    private int y2;

    public FSLinearGradient(CalculatedStyle style, FSFunction function, int boxWidth, int boxHeight, CssContext ctx) {
        List<PropertyValue> params = function.getParameters();
        boolean noDirection = isColor(params.get(0));
        int stopsStartIndex = noDirection ? 0 : FSLinearGradientUtil.getStopsStartIndex(params);

        // Without a direction the gradient runs to the bottom.
        float prelimAngle = noDirection ? 180f : FSLinearGradientUtil.calculateAngle(params, stopsStartIndex);
        prelimAngle = prelimAngle % 360f;
        if (prelimAngle < 0) {
            prelimAngle += 360f;
        }

        this._angle = prelimAngle;
        endPointsFromAngle(_angle, boxWidth, boxHeight);
        // Stop points are positioned along the gradient line, so that - rather than
        // the width of the box - is what a percentage is a percentage of.
        List<StopPoint> stops = calculateStopPoints(params, style, ctx, getGradientLineLength(), stopsStartIndex);
        if (function.getName().startsWith("repeating-")) {
            stops = repeat(stops, 0, getGradientLineLength());
        }
        this._stopPoints = premultiplied(stops);
    }

    /**
     * @return whether there are two stops and every stop has a color. A stop that is
     * not a color, such as an unknown keyword after "to", makes the gradient invalid,
     * and it is not drawn.
     */
    public boolean isDrawable() {
        return _stopPoints.size() >= 2 && hasColors(_stopPoints);
    }

    private static FSColor getNamedColor(CalculatedStyle style, String name) {
        if ("transparent".equalsIgnoreCase(name)) {
            return new FSRGBColor(0, 0, 0, 0f);
        } else if ("currentcolor".equalsIgnoreCase(name)) {
            FSColor color = style.getColor();
            return color instanceof FSRGBColor ? color : null;
        }
        return Conversions.getColor(name);
    }

    /** The parts between two colors of different alpha, neither of them 0. */
    private static final int ALPHA_STEPS = 8;

    /**
     * Adds stops where the alpha changes, so that color and alpha can be interpolated on
     * their own. Colors are mixed with their alpha as weight (CSS Images 3, 3.4.2): one that
     * fades to transparent keeps its hue, rather than turning to the black of
     * <code>transparent</code>.
     */
    static List<StopPoint> premultiplied(List<StopPoint> stops) {
        if (stops.isEmpty() || !hasColors(stops)) {
            return stops;
        }

        List<StopPoint> result = new ArrayList<>(stops.size());
        result.add(stops.get(0));
        for (int i = 1; i < stops.size(); i++) {
            StopPoint from = stops.get(i - 1);
            StopPoint to = stops.get(i);
            if (from.getColor() instanceof FSRGBColor && to.getColor() instanceof FSRGBColor) {
                addAlphaSteps(from, to, result);
            }
            result.add(to);
        }
        return result;
    }

    private static void addAlphaSteps(StopPoint from, StopPoint to, List<StopPoint> result) {
        FSRGBColor a = (FSRGBColor) from.getColor();
        FSRGBColor b = (FSRGBColor) to.getColor();
        float alphaA = a.getAlpha();
        float alphaB = b.getAlpha();

        if (alphaA == alphaB || !(to.getLength() > from.getLength())) {
            return;
        } else if (alphaA == 0) {
            result.add(new StopPoint(b.withAlpha(0), from.getLength()));
        } else if (alphaB == 0) {
            result.add(new StopPoint(a.withAlpha(0), to.getLength()));
        } else if (!a.withAlpha(1).equals(b.withAlpha(1))) {
            for (int i = 1; i < ALPHA_STEPS; i++) {
                float t = (float) i / ALPHA_STEPS;
                float alpha = alphaA + (alphaB - alphaA) * t;
                float weight = alphaB * t / alpha;
                result.add(new StopPoint(new FSRGBColor(
                        mix(a.getRed(), b.getRed(), weight),
                        mix(a.getGreen(), b.getGreen(), weight),
                        mix(a.getBlue(), b.getBlue(), weight), alpha),
                        from.getLength() + (to.getLength() - from.getLength()) * t));
            }
        }
    }

    private static int mix(int from, int to, float weight) {
        return Math.round(from + (to - from) * weight);
    }

    /** Whether any of the stops is not opaque. */
    public static boolean hasAlpha(List<StopPoint> stops) {
        for (StopPoint stop : stops) {
            if (stop.getColor() instanceof FSRGBColor && ((FSRGBColor) stop.getColor()).hasAlpha()) {
                return true;
            }
        }
        return false;
    }

    static boolean hasColors(List<StopPoint> stops) {
        for (StopPoint stop : stops) {
            if (stop.getColor() == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * @return whether value is a color, which a gradient's arguments start with when
     * they give no direction, shape or position.
     */
    static boolean isColor(PropertyValue value) {
        if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_RGBCOLOR) {
            return true;
        }
        return value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT &&
               value.getStringValue() != null &&
               ("transparent".equalsIgnoreCase(value.getStringValue()) ||
                "currentcolor".equalsIgnoreCase(value.getStringValue()) ||
                Conversions.getColor(value.getStringValue()) != null);
    }

    /**
     * The most repetitions of the stops of a repeating gradient; a gradient with
     * more, a period of a hair's width in a large box, is drawn without repeating.
     */
    private static final int MAX_REPEATED_STOPS = 4096;

    /**
     * For a repeating gradient: the stops repeated, period after period, so that
     * they cover the gradient line from from to to.
     */
    static List<StopPoint> repeat(List<StopPoint> stops, float from, float to) {
        if (stops.size() < 2) {
            return stops;
        }
        float first = stops.get(0).getLength();
        float period = stops.get(stops.size() - 1).getLength() - first;
        if (!(period > 0) || Float.isInfinite(period)) {
            // An infinite period, two huge stops far apart, repeats no more than once.
            return stops;
        }

        // In double: a hair's period overflows an int, and the difference wrapped
        // round to look small.
        double start = Math.floor((from - first) / period);
        double end = Math.ceil((to - first) / period);
        if (!(end > start && (end - start) * stops.size() <= MAX_REPEATED_STOPS)) {
            // Too many repetitions, or none at all: an empty list has nothing to draw.
            return stops;
        }
        int startRepeat = (int) start;
        int endRepeat = (int) end;

        List<StopPoint> result = new ArrayList<>();
        for (int k = startRepeat; k < endRepeat; k++) {
            for (StopPoint stop : stops) {
                result.add(new StopPoint(stop.getColor(), stop.getLength() + k * period));
            }
        }
        return result;
    }

    // Compute the endpoints so that a gradient of the given angle
	// covers a box of the given size.
	// From: https://github.com/WebKit/webkit/blob/master/Source/WebCore/css/CSSGradientValue.cpp
    private void endPointsFromAngle(float angleDeg, final int w, final int h) {
        if (angleDeg == 0) {
            x1 = 0;
            y1 = h;

            x2 = 0;
            y2 = 0;
            return;
        }

        if (angleDeg == 90) {
            x1 = 0;
            y1 = 0;

            x2 = w;
            y2 = 0;
            return;
        }

        if (angleDeg == 180) {
            x1 = 0;
            y1 = 0;

            x2 = 0;
            y2 = h;
            return;
        }

        if (angleDeg == 270) {
            x1 = w;
            y1 = 0;

            x2 = 0;
            y2 = 0;
            return;
        }

        // angleDeg is a "bearing angle" (0deg = N, 90deg = E),
        // but tan expects 0deg = E, 90deg = N.
        final float slope = (float) Math.tan(FSLinearGradientUtil.deg2rad(90 - angleDeg));

        // We find the endpoint by computing the intersection of the line formed by the
        // slope,
        // and a line perpendicular to it that intersects the corner.
        final float perpendicularSlope = -1 / slope;

        // Compute start corner relative to center, in Cartesian space (+y = up).
        final float halfHeight = h / 2;
        final float halfWidth = w / 2;
        float xEnd, yEnd;

        if (angleDeg < 90) {
            xEnd = halfWidth;
            yEnd = halfHeight;
        } else if (angleDeg < 180) {
            xEnd = halfWidth;
            yEnd = -halfHeight;
        } else if (angleDeg < 270) {
            xEnd = -halfWidth;
            yEnd = -halfHeight;
        } else {
            xEnd = -halfWidth;
            yEnd = halfHeight;
        }

        // Compute c (of y = mx + c) using the corner point.
        final float c = yEnd - perpendicularSlope * xEnd;
        final float endX = c / (slope - perpendicularSlope);
        final float endY = perpendicularSlope * endX + c;

        // We computed the end point, so set the second point,
        // taking into account the moved origin and the fact that we're in drawing space
        // (+y = down).
        x2 = (int) (halfWidth + endX);
        y2 = (int) (halfHeight - endY);

        // Reflect around the center for the start point.
        x1 = (int) (halfWidth - endX);
        y1 = (int) (halfHeight + endY);
    }

    /**
     * The color stops of a gradient from its arguments, starting at stopsStartIndex,
     * positioned along a gradient line (or ray) of the given length.
     */
    static List<StopPoint> calculateStopPoints(
        List<PropertyValue> params, CalculatedStyle style, CssContext ctx, float gradientLineLength, int stopsStartIndex) {

        List<IntermediateStopPoint> points = new ArrayList<>();

        for (int i = stopsStartIndex; i < params.size();) {
            PropertyValue value = params.get(i);
            FSColor color;

            if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                color = getNamedColor(style, value.getStringValue());
            } else {
                color = value.getFSColor();
            }

            if (i + 1 < params.size() && FSLinearGradientUtil.isLengthOrPercentage(params.get(i + 1))) {

                PropertyValue lengthValue = params.get(i + 1);
                float length = LengthValue.calcFloatProportionalValue(style, CSSName.BACKGROUND_IMAGE, lengthValue.getCssText(),
                        lengthValue.getFloatValue(), lengthValue.getPrimitiveType(), gradientLineLength, ctx);
                points.add(new StopPoint(color, length));
                i += 2;

                if (i < params.size() && params.get(i).getOperator() != Token.TK_COMMA &&
                    FSLinearGradientUtil.isLengthOrPercentage(params.get(i))) {
                    // A color with two positions is two stops of that color.
                    PropertyValue second = params.get(i);
                    points.add(new StopPoint(color, LengthValue.calcFloatProportionalValue(style, CSSName.BACKGROUND_IMAGE,
                            second.getCssText(), second.getFloatValue(), second.getPrimitiveType(), gradientLineLength, ctx)));
                    i += 1;
                }
            } else {
                points.add(new IntermediateStopPoint(color));
                i += 1;
            }
        }

        List<StopPoint> ret = new ArrayList<>(points.size());

        for (int i = 0; i < points.size(); i++) {
            IntermediateStopPoint pt = points.get(i);
            boolean intermediate = pt.getClass() == IntermediateStopPoint.class;
            
            if (!intermediate) {
                ret.add((StopPoint) pt);
            } else if (i == 0) {
                ret.add(new StopPoint(pt.getColor(), 0f));
            } else if (i == points.size() - 1) {
                float len = FSLinearGradientUtil.get100PercentDefaultStopLength(style, ctx, gradientLineLength);
                ret.add(new StopPoint(pt.getColor(), len));
            } else {
                // Poo, we've got a length-less stop in the middle.
                // Lets say we have linear-gradient(to right, red, blue 10px, orange, yellow, black 100px, purple):
                // In this case because orange and yellow don't have lengths we have to devide the difference
                // between them. So difference = 90px and there are 3 color changes means that the interval
                // will be 30px and that orange will be at 40px and yellow at 70px.
                int nextWithLengthIndex = getNextStopPointWithLengthIndex(points, i + 1);
                int prevWithLengthIndex = getPrevStopPointWithLengthIndex(points, i - 1);

                float nextLength = nextWithLengthIndex == -1 ?
                                    FSLinearGradientUtil.get100PercentDefaultStopLength(style, ctx, gradientLineLength) :
                                    ((StopPoint) points.get(nextWithLengthIndex)).getLength();

                float prevLength = prevWithLengthIndex == -1 ? 0 :
                                    ((StopPoint) points.get(prevWithLengthIndex)).getLength();

                float range = nextLength - prevLength;

                int topRangeIndex = nextWithLengthIndex == -1 ? points.size() - 1 : nextWithLengthIndex;
                int bottomRangeIndex = prevWithLengthIndex == -1 ? 0 : prevWithLengthIndex;
                
                int rangeCount = topRangeIndex - bottomRangeIndex;
                int thisCount = i - bottomRangeIndex;

                // rangeCount should never be zero.
                if (rangeCount != 0) {
                    float interval = range / rangeCount;
                    float thisLength = prevLength + (interval * thisCount);
                    ret.add(new StopPoint(pt.getColor(), thisLength));
                }
            }
        }

        // A stop point is not allowed to sit before the one preceding it. Where the
        // author asked for that anyway, it moves up to the previous position, which
        // gives a hard change of colour there.
        // https://www.w3.org/TR/css-images-3/#color-stop-fixup
        for (int i = 1; i < ret.size(); i++) {
            float previousLength = ret.get(i - 1).getLength();

            if (ret.get(i).getLength() < previousLength) {
                ret.set(i, new StopPoint(ret.get(i).getColor(), previousLength));
            }
        }

        return ret;
    }

    private static int getPrevStopPointWithLengthIndex(List<IntermediateStopPoint> points, int maxIndex) {
        for (int i = maxIndex; i >= 0; i--) {
            if (isStopPointWithLength(points.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isStopPointWithLength(IntermediateStopPoint pt) {
        return pt.getClass() == StopPoint.class;
    }

    private static int getNextStopPointWithLengthIndex(List<IntermediateStopPoint> points, int startIndex) {
        for (int i = startIndex; i < points.size(); i++) {
            if (isStopPointWithLength(points.get(i))) {
                return i;
            }
        }
        return -1;
    }

    public List<StopPoint> getStopPoints() {
        return _stopPoints;
    }

    /**
     * The angle of this linear gradient in compass degrees.
     */
    public float getAngle() {
        return _angle;
    }

    /**
     * The length of the gradient line, ie. the distance from (x1, y1) to (x2, y2).
     * Stop point lengths are distances along this line, measured from (x1, y1).
     */
    public float getGradientLineLength() {
        return (float) Math.hypot((double) x2 - x1, (double) y2 - y1);
    }

    /**
     * Where the ramp of colours begins, as a distance along the gradient line: the
     * position of the first stop point. Whatever comes before takes its colour.
     */
    public float getAxisStart() {
        return axisStart(_stopPoints);
    }

    /**
     * The position of the first stop, a little before it when the color changes
     * right there (two stops at the same position), so that the first color shows
     * before it.
     */
    static float axisStart(List<StopPoint> stops) {
        float first = stops.get(0).getLength();
        return stops.size() > 1 && stops.get(1).getLength() <= first ? first - HARD_STOP_PAD : first;
    }

    /**
     * The position of the last stop, a little after it when the color changes right
     * there, so that the last color shows after it.
     */
    static float axisEnd(List<StopPoint> stops, float start) {
        float last = stops.get(stops.size() - 1).getLength();
        if (stops.size() > 1 && stops.get(stops.size() - 2).getLength() >= last) {
            last += Math.max(HARD_STOP_PAD, (last - start) * HARD_STOP_PAD_SHARE);
        }
        return Math.max(last, start + MIN_AXIS_LENGTH);
    }

    private static final float HARD_STOP_PAD = 0.01f;

    /**
     * PDFium, and with it Chrome, takes 256 samples of the colors along the axis, and the
     * last of them for all that follows: the last color needs more than that share of it.
     */
    private static final float HARD_STOP_PAD_SHARE = 1 / 200f;

    /**
     * Where the ramp of colours ends, as a distance along the gradient line: the
     * position of the last stop point, held far enough from {@link #getAxisStart()}
     * that the axis cannot collapse to a point. Whatever follows takes its colour.
     */
    public float getAxisEnd() {
        return axisEnd(_stopPoints, getAxisStart());
    }

    public int getX1() {
        return x1;
    }

    public int getX2() {
        return x2;
    }

    public int getY1() {
        return y1;
    }

    public int getY2() {
        return y2;
    }

    @Override
    public String toString() {
        return "FSLinearGradient [_angle=" + _angle + ", _stopPoints=" + _stopPoints + ", x1=" + x1 + ", x2=" + x2
                + ", y1=" + y1 + ", y2=" + y2 + "]";
    }
}
