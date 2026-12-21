package com.openhtmltopdf.swing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * Hosts that timed out are remembered by this key: with the default port left out,
 * the same host was a different one with its port spelled out, and http and https
 * on the same host and port were one.
 */
public class HostKeyTest {
    @Test
    public void testDefaultPorts() {
        assertEquals(NaiveUserAgent.hostKey("http://Example.com/a.png"), NaiveUserAgent.hostKey("http://example.com:80/b.png"));
        assertEquals(NaiveUserAgent.hostKey("https://example.com/a.png"), NaiveUserAgent.hostKey("HTTPS://example.com:443/b.png"));
    }

    @Test
    public void testSchemesAreApart() {
        assertNotEquals(NaiveUserAgent.hostKey("http://example.com:8080/"), NaiveUserAgent.hostKey("https://example.com:8080/"));
    }

    @Test
    public void testOtherSchemes() {
        assertNull(NaiveUserAgent.hostKey("file:/a.png"));
        assertNull(NaiveUserAgent.hostKey(null));
    }
}
