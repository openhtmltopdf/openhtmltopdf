package com.openhtmltopdf.css.style.derived;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import com.openhtmltopdf.css.parser.FSRGBColor;
import com.openhtmltopdf.css.style.derived.FSLinearGradient.StopPoint;

public class GradientRepeatTest {
    private static final FSRGBColor RED = new FSRGBColor(255, 0, 0);
    private static final FSRGBColor BLUE = new FSRGBColor(0, 0, 255);

    /**
     * Two stops far enough apart that the period overflowed to infinity repeated zero
     * times, leaving no stops at all, and a gradient without stops counted as drawable.
     * Such stops are kept as they are.
     */
    @Test(timeout = 5_000)
    public void testInfinitePeriodKeepsStops() {
        List<StopPoint> stops = Arrays.asList(new StopPoint(RED, -2e38f), new StopPoint(BLUE, 2e38f));

        List<StopPoint> repeated = FSLinearGradient.repeat(stops, 0, 100);

        assertEquals(stops, repeated);
    }

    /** An ordinary repeating gradient still repeats. */
    @Test(timeout = 5_000)
    public void testRepeats() {
        List<StopPoint> stops = Arrays.asList(new StopPoint(RED, 0), new StopPoint(BLUE, 10));

        List<StopPoint> repeated = FSLinearGradient.repeat(stops, 0, 100);

        assertEquals(20, repeated.size());
        assertTrue(repeated.get(19).getLength() >= 100);
    }
}
