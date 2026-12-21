package com.openhtmltopdf.outputdevice.helper;

import java.awt.Font;
import java.awt.FontFormatException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.logging.Level;

import com.openhtmltopdf.extend.FSSupplier;
import com.openhtmltopdf.extend.UserAgentCallback;
import com.openhtmltopdf.layout.SharedContext;
import com.openhtmltopdf.swing.NaiveUserAgent;
import com.openhtmltopdf.util.LogMessageId;
import com.openhtmltopdf.util.XRLog;

public class FontFaceFontSupplier implements FSSupplier<InputStream> {
    private final String src;
    private final SharedContext ctx;
    
    public FontFaceFontSupplier(SharedContext ctx, String src) {
        this.src = src;
        this.ctx = ctx;
    }
    
    @Override
    public InputStream supply() {
        byte[] font1 = ctx.getUserAgentCallback().getBinaryResource(src, ExternalResourceType.FONT);
        
        if (font1 == null) {
            XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_COULD_NOT_LOAD_FONT_FACE, src);
            return null;
        }
        
        return new ByteArrayInputStream(font1);
    }

    /**
     * The font, through the {@link FontCache} shared by all renders. A font loaded from its
     * resolved URI itself is cached under that URI and only used again by a render whose size
     * limit it fits; any other font, such as one a redirect led to or one in a data: URI, is
     * loaded through the user agent, with its checks, every time and only cached by content.
     */
    public Font cachedFont() throws IOException, FontFormatException {
        String key = cacheKey();

        if (key == null) {
            return FontCache.getTrueTypeFontByContent(this);
        }

        // A key means the user agent is a NaiveUserAgent, see cacheKey().
        NaiveUserAgent uac = (NaiveUserAgent) ctx.getUserAgentCallback();

        return FontCache.getTrueTypeFontByUri(key, uac.getMaxResourceSize(), () -> {
            byte[] font = uac.getBinaryResource(src, ExternalResourceType.FONT);

            if (font == null) {
                XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_COULD_NOT_LOAD_FONT_FACE, src);
                return null;
            }

            return new FontCache.FetchedFont(font, uac.wasReadFrom(key));
        });
    }

    /**
     * The URI of the font resolved against the base URI of the document, so that the same
     * relative src - {@code src: url(font.ttf)} - in two documents does not share a cache entry.
     * Null when the access control refuses the font, so that a font cached by one render does not
     * skip the access check of the next, and for data: URIs, which carry the font itself.
     */
    @Override
    public String cacheKey() {
        UserAgentCallback uac = ctx.getUserAgentCallback();

        if (!(uac instanceof NaiveUserAgent) ||
            src == null || src.regionMatches(true, 0, "data:", 0, 5) ||
            !((NaiveUserAgent) uac).checkAccessAllowed(src, ExternalResourceType.FONT, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI)) {
            return null;
        }

        String resolved = uac.resolveURI(src);

        if (resolved == null ||
            // A relative URI without a base URI, so we can not tell which font this is.
            resolved.regionMatches(true, 0, "data:", 0, 5) ||
            !((NaiveUserAgent) uac).checkAccessAllowed(resolved, ExternalResourceType.FONT, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI)) {
            return null;
        }

        return resolved;
    }
}
