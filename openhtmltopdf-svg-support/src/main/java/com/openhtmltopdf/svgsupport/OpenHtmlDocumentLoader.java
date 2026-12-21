package com.openhtmltopdf.svgsupport;

import com.openhtmltopdf.extend.UserAgentCallback;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceType;
import com.openhtmltopdf.util.LogMessageId;
import com.openhtmltopdf.util.XRLog;
import org.apache.batik.bridge.DocumentLoader;
import org.apache.batik.bridge.UserAgent;
import org.w3c.dom.Document;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.logging.Level;

public class OpenHtmlDocumentLoader extends DocumentLoader {

    private final UserAgentCallback userAgentCallback;

    public OpenHtmlDocumentLoader(UserAgent userAgent, UserAgentCallback userAgentCallback) {
        super(userAgent);
        this.userAgentCallback = userAgentCallback;
    }


    @Override
    public Document loadDocument(String uri) throws IOException {
        if (userAgentCallback == null) {
            throw new IOException("No user agent to load " + uri);
        }
        String resolved = uri;
        try {
            // special handling of relative uri in case of file protocol, we receive something like "file:file.svg"
            // The path will be null, but the scheme specific part will be not null
            URI parsedURI = new URI(uri);
            if ("file".equals(parsedURI.getScheme()) && parsedURI.getPath() == null && parsedURI.getSchemeSpecificPart() != null) {
                resolved = userAgentCallback.resolveURI(parsedURI.getSchemeSpecificPart());
            } else if (!parsedURI.isAbsolute()) {
                resolved = userAgentCallback.resolveURI(uri);
            }
        } catch (URISyntaxException uriSyntaxException) {
            XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_URI_SYNTAX_WHILE_LOADING_EXTERNAL_SVG_RESOURCE, uri, uriSyntaxException);
        }

        if (resolved == null) {
            throw new IOException("Could not resolve " + uri);
        }

        Document cached = checkCache(resolved);
        if (cached != null) {
            return cached;
        }

        // Read through the user agent, after checking the resolved URI against the
        // drawer's protocols. A refused or missing document is an IOException, which
        // Batik reports as a broken reference.
        BatikResourceLoader.Loaded loaded = new BatikResourceLoader(userAgent, userAgentCallback)
                .loadResolved(resolved, ExternalResourceType.SVG_BINARY);
        return super.loadDocument(resolved, new ByteArrayInputStream(loaded.bytes));
    }

    @Override
    public Document loadDocument(String uri, InputStream is) throws IOException {
        Document document = super.loadDocument(uri, is);
        // Referenced documents are built as well, so they are held to the same limit.
        if (document != null && SvgLimits.hasTooManyUseCopies(document.getDocumentElement())) {
            synchronized (cacheMap) {
                cacheMap.remove(uri);
            }
            throw new IOException("Too many <use> copies in " + uri);
        }
        return document;
    }
}
