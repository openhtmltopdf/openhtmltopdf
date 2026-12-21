package com.openhtmltopdf.outputdevice.helper;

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
     * The font cache is shared by all renders: a font of a document keyed on its URI would
     * be used by the next render without its access control, size limit or redirect
     * checks. Such fonts have no key and are cached by content instead.
     */
    @Test
    public void testNoUriKey() {
        assertNull(cacheKey("file:/documents/one/index.html", "font.ttf"));
        assertNull(cacheKey("file:/documents/one/index.html", "http://example.com/font.ttf"));
        assertNull(cacheKey(null, "font.ttf"));
        assertNull(cacheKey(null, "DATA:font/ttf;base64,AAEAAAALAIAAAwAwT1MvMg8SBfoAAAC8AAAAYGNtYXA"));
    }
}
