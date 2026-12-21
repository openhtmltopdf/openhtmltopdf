package com.openhtmltopdf.outputdevice.helper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;


import org.junit.Test;

import com.openhtmltopdf.layout.SharedContext;
import com.openhtmltopdf.resource.ImageResource;
import com.openhtmltopdf.swing.NaiveUserAgent;

public class FontFaceFontSupplierTest {
    private static SharedContext context(String baseUri) {
        NaiveUserAgent uac = new NaiveUserAgent() {
            @Override
            public ImageResource getImageResource(String uri, ExternalResourceType type) {
                throw new UnsupportedOperationException();
            }
        };
        uac.setBaseURL(baseUri);

        SharedContext ctx = new SharedContext();
        ctx.setUserAgentCallback(uac);

        return ctx;
    }

    private static String cacheKey(String baseUri, String src) {
        return new FontFaceFontSupplier(context(baseUri), src).cacheKey();
    }

    /**
     * The same relative src in two documents usually refers to two different fonts.
     */
    @Test
    public void testRelativeSrcIsResolvedAgainstBaseUri() {
        String one = cacheKey("file:/documents/one/index.html", "font.ttf");
        String two = cacheKey("file:/documents/two/index.html", "font.ttf");

        assertEquals("file:/documents/one/font.ttf", one);
        assertEquals("file:/documents/two/font.ttf", two);
        assertNotEquals(one, two);
    }

    @Test
    public void testAbsoluteSrcIsUsedAsIs() {
        assertEquals("http://example.com/font.ttf",
                cacheKey("file:/documents/one/index.html", "http://example.com/font.ttf"));
    }

    /**
     * Without a base URI we can not tell which font a relative src refers to, so it must not be
     * cached at all.
     */
    @Test
    public void testUnresolvableSrcIsNotCacheable() {
        assertNull(cacheKey(null, "font.ttf"));
    }

    /**
     * A data URI carries the font itself and is checked by the user agent every time, so it is
     * cached by content, not by a key of its own: in any case of the scheme.
     */
    @Test
    public void testDataSrcHasNoKey() {
        String src = "data:font/ttf;base64,AAEAAAALAIAAAwAwT1MvMg8SBfoAAAC8AAAAYGNtYXA";
        assertNull(cacheKey("file:/documents/one/index.html", src));
        assertNull(cacheKey("file:/documents/one/index.html", "DATA" + src.substring(4)));
    }
}
