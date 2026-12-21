package com.openhtmltopdf.svgsupport;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

import org.apache.batik.anim.dom.SVGDOMImplementation;
import org.apache.batik.bridge.UserAgent;
import org.apache.batik.util.ParsedURL;
import org.apache.batik.util.ParsedURLData;
import org.apache.batik.util.ParsedURLProtocolHandler;

import com.openhtmltopdf.extend.UserAgentCallback;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceType;
import com.openhtmltopdf.util.ThreadCtx;

/**
 * Loads the external resources of an SVG through the user agent of the render, so that
 * the access control, the stream factories, their timeouts and the size limit apply.
 *
 * <p>Batik opens images, stylesheets, fonts, color profiles and referenced documents with
 * {@link ParsedURL}, whose protocol handlers are global. They are wrapped once: while one
 * of our SVGs is built or painted on a thread (see {@link #enter}), every URL Batik parses
 * on that thread is opened through this loader, and a compressed resource is inflated
 * within the resource size limit. At any other time the original handlers
 * are used unchanged, so other users of Batik in the same JVM are not affected.</p>
 */
final class BatikResourceLoader {
    private static final ThreadLocal<BatikResourceLoader> CURRENT = new ThreadLocal<>();

    // Batik reads its own user agent stylesheet from its jar while setting up a document.
    private static final String USER_AGENT_STYLESHEET =
            String.valueOf(SVGDOMImplementation.class.getResource("resources/UserAgentStyleSheet.css"));

    static {
        // The handlers Batik registers by name; any other scheme, data: aside, goes to the
        // default handler, which is wrapped last.
        for (String protocol : new String[] { "http", "https", "file", "jar", "ftp" }) {
            ParsedURL.registerHandler(new RoutingHandler(protocol, ParsedURL.getHandler(protocol)));
        }
        ParsedURL.registerHandler(new RoutingHandler(null, ParsedURL.getHandler(null)));
    }

    private final UserAgent batikUserAgent;
    private final UserAgentCallback userAgentCallback;

    BatikResourceLoader(UserAgent batikUserAgent, UserAgentCallback userAgentCallback) {
        this.batikUserAgent = batikUserAgent;
        this.userAgentCallback = userAgentCallback;
    }

    /**
     * Routes the URLs Batik parses on this thread through the given loader, until
     * {@link #exit} is called with the returned value.
     */
    static BatikResourceLoader enter(BatikResourceLoader loader) {
        BatikResourceLoader previous = CURRENT.get();
        CURRENT.set(loader);
        return previous;
    }

    static void exit(BatikResourceLoader previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }

    /**
     * Resolves a URI as Batik gives it, checks the resolved URI against the drawer's
     * protocols, then reads it through the user agent.
     *
     * @return the resolved URI and its content
     * @throws IOException if the resource is refused or can not be read
     */
    Loaded load(String uri, ExternalResourceType type) throws IOException {
        if (userAgentCallback == null) {
            throw new IOException("No user agent to load " + uri);
        }

        return loadResolved(SVGImageExtension.resolveUri(uri, userAgentCallback), type);
    }

    /**
     * As {@link #load}, for a URI that has already been resolved.
     */
    Loaded loadResolved(String resolved, ExternalResourceType type) throws IOException {
        if (userAgentCallback == null || resolved == null) {
            throw new IOException("Could not resolve " + resolved);
        }

        // Batik checked the URI before it was resolved, when a relative one still looks
        // like a file: URL, so check what will actually be read.
        try {
            batikUserAgent.checkLoadExternalResource(new ParsedURL(resolved), null);
        } catch (SecurityException e) {
            throw new IOException(e.getMessage(), e);
        }

        byte[] bytes = userAgentCallback.getBinaryResource(resolved, type);
        if (bytes == null) {
            throw new IOException("Could not load " + resolved);
        }
        return new Loaded(resolved, bytes);
    }

    /**
     * The stream, inflated if it is gzip compressed (an .svgz), as Batik's
     * {@link ParsedURL#checkGZIP} does, but no further than
     * {@link com.openhtmltopdf.outputdevice.helper.RenderLimits#getMaxResourceSize()}:
     * a small compressed file can inflate a thousandfold.
     */
    static InputStream checkGzip(InputStream raw) throws IOException {
        InputStream in = raw.markSupported() ? raw : new BufferedInputStream(raw);
        in.mark(2);
        int b0 = in.read();
        int b1 = in.read();
        in.reset();
        if (b0 != 0x1f || b1 != 0x8b) {
            return in;
        }
        return new LimitedInputStream(new GZIPInputStream(in), ThreadCtx.limits().getMaxResourceSize());
    }

    private static final class LimitedInputStream extends FilterInputStream {
        private final long limit;
        private long count;

        LimitedInputStream(InputStream in, long limit) {
            super(in);
            this.limit = limit;
        }

        private void counted(long n) throws IOException {
            if (n > 0) {
                count += n;
                if (count > limit) {
                    throw new IOException("Compressed SVG resource inflates to more than " + limit + " bytes");
                }
            }
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                counted(1);
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            counted(n);
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            long skipped = super.skip(n);
            counted(skipped);
            return skipped;
        }

        @Override
        public boolean markSupported() {
            return false;
        }
    }

    static final class Loaded {
        final String uri;
        final byte[] bytes;

        Loaded(String uri, byte[] bytes) {
            this.uri = uri;
            this.bytes = bytes;
        }
    }

    /**
     * The resource type Batik is after, from the mime types it accepts.
     */
    static ExternalResourceType typeOf(Iterator<?> mimeTypes, String uri) {
        boolean css = false;
        boolean raster = false;
        boolean svg = false;

        while (mimeTypes != null && mimeTypes.hasNext()) {
            String mimeType = String.valueOf(mimeTypes.next());
            if (mimeType.equals("text/css")) {
                css = true;
            } else if (mimeType.startsWith("image/svg")) {
                svg = true;
            } else if (mimeType.startsWith("image/")) {
                raster = true;
            } else if (mimeType.endsWith("/xml")) {
                svg = true;
            }
        }

        if (css) {
            return ExternalResourceType.CSS;
        } else if (raster) {
            return ExternalResourceType.IMAGE_RASTER;
        } else if (svg) {
            return ExternalResourceType.SVG_BINARY;
        }

        // Fonts and color profiles are opened without mime types.
        String lower = uri.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".ttf") || lower.endsWith(".otf") || lower.endsWith(".woff") || lower.endsWith(".woff2")) {
            return ExternalResourceType.FONT;
        }
        return ExternalResourceType.BINARY;
    }

    private static final class RoutingHandler implements ParsedURLProtocolHandler {
        private final String protocol;
        private final ParsedURLProtocolHandler original;

        RoutingHandler(String protocol, ParsedURLProtocolHandler original) {
            this.protocol = protocol;
            this.original = original;
        }

        @Override
        public String getProtocolHandled() {
            return protocol;
        }

        @Override
        public ParsedURLData parseURL(String urlStr) {
            return route(original.parseURL(urlStr), urlStr);
        }

        @Override
        public ParsedURLData parseURL(ParsedURL baseURL, String urlStr) {
            return route(original.parseURL(baseURL, urlStr), urlStr);
        }

        private static ParsedURLData route(ParsedURLData data, String urlStr) {
            BatikResourceLoader loader = CURRENT.get();
            if (loader == null || data == null || USER_AGENT_STYLESHEET.equals(urlStr)) {
                return data;
            }
            return new RoutedData(data, loader);
        }
    }

    /**
     * A parsed URL that is opened through the loader of the render it was parsed in.
     */
    private static final class RoutedData extends ParsedURLData {
        private final ParsedURLData original;
        private final BatikResourceLoader loader;
        private IOException failure;

        RoutedData(ParsedURLData original, BatikResourceLoader loader) {
            this.original = original;
            this.loader = loader;
            this.protocol = original.protocol;
            this.host = original.host;
            this.port = original.port;
            this.path = original.path;
            this.ref = original.ref;
            this.contentType = original.contentType;
            this.contentEncoding = original.contentEncoding;
        }

        @Override
        public String toString() {
            return original.toString();
        }

        // As the original, but with a bound on what a compressed resource inflates to.
        @Override
        public InputStream openStream(String userAgent, Iterator mimeTypes) throws IOException {
            InputStream raw = openStreamInternal(userAgent, mimeTypes, null);
            if (raw == null) {
                return null;
            }
            stream = null;
            return checkGzip(raw);
        }

        @Override
        protected InputStream openStreamInternal(String userAgent, Iterator mimeTypes, Iterator encodingTypes) throws IOException {
            if (stream != null) {
                return stream;
            }
            if (failure != null) {
                // Asked again after a failed open, eg. content type first: do not fetch twice.
                throw failure;
            }
            hasBeenOpened = true;

            String uri = original.toString();
            if (ref != null && uri.endsWith("#" + ref)) {
                uri = uri.substring(0, uri.length() - ref.length() - 1);
            }

            try {
                stream = new ByteArrayInputStream(loader.load(uri, typeOf(mimeTypes, uri)).bytes);
            } catch (IOException e) {
                failure = e;
                throw e;
            }
            return stream;
        }
    }
}
