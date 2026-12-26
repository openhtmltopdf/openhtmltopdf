package com.openhtmltopdf.render;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.awt.Rectangle;
import java.awt.geom.RoundRectangle2D;

import org.junit.Test;

import com.openhtmltopdf.css.style.BorderRadiusCorner;
import com.openhtmltopdf.css.style.derived.BorderPropertySet;

/**
 * Tests the coverage of blurred box shadows. The standard deviation of the blur is half
 * the blur radius.
 */
public class BlurredShadowTest {
    private static BorderPropertySet border(float radius) {
        BorderPropertySet border = new BorderPropertySet(false, 0, 0, 0, 0);
        border.setTopLeft(new BorderRadiusCorner(radius, radius));
        border.setTopRight(new BorderRadiusCorner(radius, radius));
        border.setBottomRight(new BorderRadiusCorner(radius, radius));
        border.setBottomLeft(new BorderRadiusCorner(radius, radius));
        return border;
    }

    private static BlurredShadow shadow(int width, int height, float radius, float blur) {
        return new BlurredShadow(new Rectangle(0, 0, width, height), border(radius), blur);
    }

    @Test
    public void testSharpCorners() {
        BlurredShadow.Grid grid = shadow(200, 100, 0, 20).createGrid(80);

        assertEquals("middle", 1, grid.coverageAt(100, 50), 0.004);
        assertEquals("on an edge", 0.5, grid.coverageAt(0, 50), 0.005);
        assertEquals("on a corner", 0.25, grid.coverageAt(200, 100), 0.005);
        assertEquals("one standard deviation out", 0.1587, grid.coverageAt(210, 50), 0.005);
        assertEquals("one standard deviation in", 0.8413, grid.coverageAt(100, 10), 0.005);
        assertEquals("beyond the blur", 0, grid.coverageAt(-31, 50), 0);
    }

    @Test
    public void testRoundCornersMatchBlurOfShape() {
        assertMatchesBlurOfShape(100, 60, 10, 20);
        assertMatchesBlurOfShape(100, 60, 30, 8);
        // Smaller than the blur.
        assertMatchesBlurOfShape(10, 16, 4, 30);
    }

    /** Compares with a sum over the shape, weighted with the normal distribution. */
    private static void assertMatchesBlurOfShape(int width, int height, int radius, float blur) {
        BlurredShadow.Grid grid = shadow(width, height, radius, blur).createGrid(80);
        RoundRectangle2D shape = new RoundRectangle2D.Double(0, 0, width, height, 2 * radius, 2 * radius);
        double sigma = blur / 2;
        double step = 0.25;

        for (double y = -blur; y <= height / 2.0; y += height / 7.0) {
            for (double x = -blur; x <= width / 2.0; x += width / 9.0) {
                double sum = 0;
                for (double v = step / 2; v < height; v += step) {
                    for (double u = step / 2; u < width; u += step) {
                        if (shape.contains(u, v)) {
                            sum += Math.exp(-((u - x) * (u - x) + (v - y) * (v - y)) / (2 * sigma * sigma));
                        }
                    }
                }
                double expected = sum * step * step / (2 * Math.PI * sigma * sigma);
                assertEquals(width + "x" + height + " at " + x + "," + y, expected, grid.coverageAt(x, y), 0.012);
            }
        }
    }

    @Test
    public void testGridSizeIsLimited() {
        // A blur far smaller than the radius, and a box far larger than the blur.
        BlurredShadow.Grid grid = shadow(100000, 100000, 50000, 1).createGrid(80);
        assertTrue(grid.getColumnCount() <= 2 * 80 + 2);
        assertTrue(grid.getRowCount() <= 2 * 80 + 2);

        assertTrue("no steps in between", shadow(100000, 100000, 0, 20).createGrid(80).getColumnCount() < 40);
    }

    @Test
    public void testEqualByShape() {
        BlurredShadow shadow = shadow(100, 50, 5, 10);
        BlurredShadow elsewhere = new BlurredShadow(new Rectangle(7, 8, 100, 50), border(5), 10);
        assertEquals(shadow, elsewhere);
        assertEquals(shadow.hashCode(), elsewhere.hashCode());
        assertNotEquals(shadow, shadow(100, 50, 6, 10));
        assertNotEquals(shadow, shadow(100, 50, 5, 11));
    }

    @Test
    public void testSpreadGrowsRadii() {
        Rectangle box = new Rectangle(0, 0, 100, 50);
        assertEquals("grows", 16, border(10).withSpreadRadii(box, 6).getTopLeft().left(), 0.001);
        assertEquals("shrinks", 4, border(10).withSpreadRadii(box, -6).getTopLeft().left(), 0.001);
        assertEquals("not below 0", 0, border(10).withSpreadRadii(box, -12).getTopLeft().left(), 0.001);
        assertEquals("stays sharp", 0, border(0).withSpreadRadii(box, 6).getTopLeft().left(), 0.001);
        // 5 + 10 * (1 + (5 / 10 - 1) ^ 3)
        assertEquals("grows by less", 13.75, border(5).withSpreadRadii(box, 10).getTopLeft().left(), 0.001);
    }
}
