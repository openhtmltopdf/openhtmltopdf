package com.openhtmltopdf.outputdevice.helper;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.logging.Level;

import com.openhtmltopdf.extend.FSSupplier;
import com.openhtmltopdf.layout.SharedContext;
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
     * None: the cache of fonts is shared by all renders, and a font cached under its URI by one
     * render would be used by the next without its checks, such as its access control, its
     * size limit, or those of where a redirect leads. Such fonts are loaded through the user
     * agent every time and cached by their content instead, see
     * {@link FontCache#getTrueTypeFontByContent(FSSupplier)}.
     */
    @Override
    public String cacheKey() {
        return null;
    }
}
