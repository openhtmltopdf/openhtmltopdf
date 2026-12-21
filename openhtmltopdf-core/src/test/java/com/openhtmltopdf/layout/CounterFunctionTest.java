package com.openhtmltopdf.layout;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;

import org.junit.Test;

import com.openhtmltopdf.css.constants.IdentValue;

public class CounterFunctionTest {
    @Test
    public void testCountersText() {
        assertEquals("1.2.3", new CounterFunction(Arrays.asList(1, 2, 3), ".", IdentValue.DECIMAL).evaluate());
        assertEquals("i - ii", new CounterFunction(Arrays.asList(1, 2), " - ", IdentValue.LOWER_ROMAN).evaluate());
    }

    /**
     * The text of counters() is cut at 1000 characters, but the whole separator
     * was copied first, for every element.
     */
    @Test(timeout = 2_000)
    public void testLongSeparatorNotCopied() {
        char[] chars = new char[8_000_000];
        Arrays.fill(chars, '-');
        String separator = new String(chars);
        CounterFunction f = new CounterFunction(Arrays.asList(1, 2), separator, IdentValue.DECIMAL);
        for (int i = 0; i < 20_000; i++) {
            String text = f.evaluate();
            assertEquals(1000, text.length());
            assertEquals('1', text.charAt(0));
        }
        assertEquals("1" + separator.substring(0, 999), f.evaluate());
        assertEquals("1--2", new CounterFunction(Arrays.asList(1, 2), "--", IdentValue.DECIMAL).evaluate());
    }
}
