package com.openhtmltopdf.svgsupport;

import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Base64;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.apache.batik.anim.dom.SVGOMDocument;
import org.apache.batik.bridge.BridgeContext;
import org.apache.batik.bridge.BridgeException;
import org.apache.batik.bridge.DocumentLoader;
import org.apache.batik.bridge.SVGBridgeExtension;
import org.apache.batik.bridge.SVGImageElementBridge;
import org.apache.batik.bridge.SVGTextElementBridge;
import org.apache.batik.bridge.SVGUseElementBridge;
import org.apache.batik.bridge.CSSUtilities;
import org.apache.batik.gvt.text.TextPath;
import org.apache.batik.css.engine.SVGCSSEngine;
import org.apache.batik.bridge.UserAgent;
import org.apache.batik.bridge.svg12.SVG12BridgeContext;
import org.apache.batik.bridge.svg12.SVG12BridgeExtension;
import org.apache.batik.dom.util.XLinkSupport;
import org.apache.batik.gvt.CompositeGraphicsNode;
import org.apache.batik.gvt.GraphicsNode;
import org.apache.batik.util.ParsedURL;
import org.w3c.dom.DOMException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.svg.SVGDocument;

import com.openhtmltopdf.extend.UserAgentCallback;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceType;
import com.openhtmltopdf.util.LogMessageId;
import com.openhtmltopdf.util.OpenUtil;
import com.openhtmltopdf.util.ThreadCtx;
import com.openhtmltopdf.util.XRLog;

public class SVGImageExtension {
    public static BridgeContext newBridge(String svgVersion, UserAgent userAgent, UserAgentCallback uac) {
        if ("1.2".equals(svgVersion)) {
            return new Bridge12Ctx(userAgent, uac);
        } else {
            return new BridgeCtx(userAgent, uac);
        }
    }

    public static String resolveUri(String uri, UserAgentCallback userAgentCallback) {
        try {
            // special handling of relative uri in case of file protocol, we receive something like "file:file.svg"
            // ie. Batik adds file: to the start of relative uris for some reason.
            URI parsedURI = new URI(uri);

            if ("file".equals(parsedURI.getScheme())) {
                // file://host/path names a host; only the part after a bare file: is relative.
                boolean absolute = parsedURI.getRawAuthority() != null
                        || parsedURI.getRawSchemeSpecificPart().startsWith("//")
                        || new URI(parsedURI.getSchemeSpecificPart()).isAbsolute();
                return absolute ?
                        userAgentCallback.resolveURI(parsedURI.toString()) :
                        userAgentCallback.resolveURI(parsedURI.getSchemeSpecificPart());
            } else {
                return userAgentCallback.resolveURI(uri);
            }
        } catch (URISyntaxException uriSyntaxException) {
            XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_URI_SYNTAX_WHILE_LOADING_EXTERNAL_SVG_RESOURCE, uri, uriSyntaxException);
            return null;
        }
    }

    /**
     * Elements copied by &lt;use&gt; in one SVG, its referenced documents and the SVG
     * images inside it, counted as Batik copies them.
     */
    static final class UseBudget {
        // A copy from another document costs far more than its elements: Batik resolves
        // the reference and the xml:base of every element above it for each copy.
        // Sprite sheets use a few dozen.
        private static final int MAX_OTHER_DOCUMENT_COPIES = 1_000;

        private long copies;
        private int otherDocumentCopies;
        private boolean logged;

        /** Adds the elements of one copy; false once the SVG has copied too many. */
        boolean add(long elements, boolean otherDocument) {
            copies += elements;
            if (otherDocument) {
                otherDocumentCopies++;
            }
            if (copies > SvgLimits.MAX_USE_COPIES || otherDocumentCopies > MAX_OTHER_DOCUMENT_COPIES) {
                if (!logged) {
                    logged = true;
                    XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.GENERAL_MESSAGE,
                            "SVG not drawn: its <use> references copy more than " + SvgLimits.MAX_USE_COPIES +
                            " elements or more than " + MAX_OTHER_DOCUMENT_COPIES + " times from other documents.");
                }
                return false;
            }
            return true;
        }
    }

    interface BudgetedContext {
        UseBudget useBudget();
    }

    private static class BridgeCtx extends BridgeContext implements BudgetedContext {
        final UserAgentCallback uac;
        final UseBudget budget;

        public BridgeCtx(UserAgent userAgent, UserAgentCallback userAgentCallback) {
            this(userAgent, new OpenHtmlDocumentLoader(userAgent, userAgentCallback), userAgentCallback, new UseBudget());
        }

        BridgeCtx(UserAgent userAgent, DocumentLoader loader, UserAgentCallback userAgentCallback, UseBudget budget) {
            super(userAgent, loader);
            this.uac = userAgentCallback;
            this.budget = budget;
        }

        @Override
        public UseBudget useBudget() {
            return budget;
        }

        // Referenced documents and SVG images are built in contexts of their own; give
        // them our bridges and the same budget.
        @Override
        public BridgeContext createBridgeContext(SVGOMDocument doc) {
            return subContext(super.createBridgeContext(doc), getUserAgent(), getDocumentLoader(), uac, budget);
        }

        @SuppressWarnings({ "rawtypes", "unchecked" })
        @Override
        public List getBridgeExtensions(Document doc) {
            List existing = super.getBridgeExtensions(doc);
            existing.add(new Ext(uac));
            return existing;
        }
    }

    private static class Bridge12Ctx extends SVG12BridgeContext implements BudgetedContext {
        final UserAgentCallback uac;
        final UseBudget budget;

        public Bridge12Ctx(UserAgent userAgent, UserAgentCallback userAgentCallback) {
            this(userAgent, new OpenHtmlDocumentLoader(userAgent, userAgentCallback), userAgentCallback, new UseBudget());
        }

        Bridge12Ctx(UserAgent userAgent, DocumentLoader loader, UserAgentCallback userAgentCallback, UseBudget budget) {
            super(userAgent, loader);
            this.uac = userAgentCallback;
            this.budget = budget;
        }

        @Override
        public UseBudget useBudget() {
            return budget;
        }

        @Override
        public BridgeContext createBridgeContext(SVGOMDocument doc) {
            return subContext(super.createBridgeContext(doc), getUserAgent(), getDocumentLoader(), uac, budget);
        }

        @SuppressWarnings({ "rawtypes", "unchecked" })
        @Override
        public List getBridgeExtensions(Document doc) {
            List existing = super.getBridgeExtensions(doc);
            existing.add(new Ext12(uac));
            return existing;
        }
    }

    /** Ours in place of the context Batik would create for the document. */
    private static BridgeContext subContext(BridgeContext stock, UserAgent userAgent, DocumentLoader loader,
            UserAgentCallback uac, UseBudget budget) {
        return stock instanceof SVG12BridgeContext
                ? new Bridge12Ctx(userAgent, loader, uac, budget)
                : new BridgeCtx(userAgent, loader, uac, budget);
    }

    private static class Ext extends SVGBridgeExtension {
        final UserAgentCallback uac;

        public Ext(UserAgentCallback uac) {
            this.uac = uac;
        }

        @Override
        public void registerTags(BridgeContext ctx) {
            super.registerTags(ctx);
            ctx.putBridge(new ImageBridge(uac));
            ctx.putBridge(new TextBridge());
            ctx.putBridge(new UseBridge());
        }
    }

    private static class Ext12 extends SVG12BridgeExtension {
        final UserAgentCallback uac;

        public Ext12(UserAgentCallback uac) {
            this.uac = uac;
        }

        @Override
        public void registerTags(BridgeContext ctx) {
            super.registerTags(ctx);
            ctx.putBridge(new ImageBridge(uac));
            ctx.putBridge(new UseBridge());
        }
    }

    /**
     * Counts the elements each &lt;use&gt; copies against the budget of the SVG, also
     * across documents, which the check before building can not see.
     */
    private static class UseBridge extends SVGUseElementBridge {
        @Override
        public org.apache.batik.bridge.Bridge getInstance() {
            return new UseBridge();
        }

        @Override
        public CompositeGraphicsNode buildCompositeGraphicsNode(BridgeContext ctx, Element e, CompositeGraphicsNode gn) {
            String href = XLinkSupport.getXLinkHref(e);
            if (ctx instanceof BudgetedContext && href != null && !href.isEmpty()) {
                // The element Batik is about to copy; it resolves the reference the same way.
                Element ref = ctx.getReferencedElement(e, href);
                boolean otherDocument = ref != null && ref.getOwnerDocument() != e.getOwnerDocument();
                if (ref != null && !((BudgetedContext) ctx).useBudget().add(SvgLimits.countElements(ref), otherDocument)) {
                    throw new BridgeException(ctx, e, "Too many elements copied by <use>");
                }
            }
            return super.buildCompositeGraphicsNode(ctx, e, gn);
        }
    }

    /**
     * Batik only heeds the direction property together with unicode-bidi.
     */
    private static class TextBridge extends SVGTextElementBridge {
        @Override
        public org.apache.batik.bridge.Bridge getInstance() {
            return new TextBridge();
        }

        @SuppressWarnings({ "rawtypes", "unchecked" })
        @Override
        protected Map getAttributeMap(BridgeContext ctx, Element element, TextPath textPath, Integer bidiLevel, Map result) {
            Map inherited = super.getAttributeMap(ctx, element, textPath, bidiLevel, result);

            if (!result.containsKey(TextAttribute.RUN_DIRECTION) &&
                "rtl".equals(CSSUtilities.getComputedStyle(element, SVGCSSEngine.DIRECTION_INDEX).getStringValue())) {
                result.put(TextAttribute.RUN_DIRECTION, TextAttribute.RUN_DIRECTION_RTL);
                if (bidiLevel == null) {
                    result.put(TextAttribute.BIDI_EMBEDDING, 1);
                }
            }
            return inherited;
        }
    }

    private static class ImageBridge extends SVGImageElementBridge {
        final UserAgentCallback uac;

        public ImageBridge(UserAgentCallback uac) {
            this.uac = uac;
        }

        @Override
        public org.apache.batik.bridge.Bridge getInstance() {
            return new ImageBridge(uac);
        }

        @Override
        protected GraphicsNode createImageGraphicsNode(BridgeContext ctx, Element e, ParsedURL purl) {
            BatikResourceLoader loader = new BatikResourceLoader(ctx.getUserAgent(), uac);
            String uri;
            byte[] bytes;
            try {
                if ("data".equalsIgnoreCase(purl.getProtocol())) {
                    uri = purl.toString();
                    try (InputStream in = purl.openStreamRaw()) {
                        bytes = OpenUtil.readAll(in);
                    }
                } else {
                    BatikResourceLoader.Loaded loaded = loader.load(purl.toString(), ExternalResourceType.IMAGE_RASTER);
                    uri = loaded.uri;
                    bytes = loaded.bytes;
                }
            } catch (IOException ex) {
                return createSVGImageNode(ctx, e, ctx.getUserAgent().getBrokenLinkDocument(e, purl.toString(), ex.getMessage()));
            }

            try {
                InputStream in = new BufferedInputStream(BatikResourceLoader.checkGzip(new ByteArrayInputStream(bytes)));
                if (startsWithMarkup(in)) {
                    // It was asked for as a raster image; ask again for it as an SVG.
                    BatikResourceLoader.Loaded svg = loader.loadResolved(uri, ExternalResourceType.SVG_BINARY);
                    in = new BufferedInputStream(BatikResourceLoader.checkGzip(new ByteArrayInputStream(svg.bytes)));
                    // Loaded under its own URI, so that relative references inside resolve.
                    imgDocument = (SVGDocument) ctx.getDocumentLoader().loadDocument(svg.uri, in);
                    return createSVGImageNode(ctx, e, imgDocument);
                }
                checkPixels(bytes, uri);
            } catch (IOException | DOMException | ClassCastException ex) {
                return createSVGImageNode(ctx, e, ctx.getUserAgent().getBrokenLinkDocument(e, uri, ex.getMessage()));
            }

            // A raster image is handed over as a data: URL. Given the original URL, Batik
            // would fetch any format it can not decode from memory again itself, and keep
            // the image in its global cache under that URL for every later render.
            if (isGif(bytes)) {
                bytes = gifToPng(bytes);
            }
            String data = "data:;base64," + Base64.getEncoder().encodeToString(bytes);
            return super.createImageGraphicsNode(ctx, e, new ParsedURL(data));
        }

        /**
         * Refuses an image larger than {@link com.openhtmltopdf.outputdevice.helper.RenderLimits#getMaxImagePixels()}
         * from its header, before Batik decodes it. A format the JDK can not read the size
         * of is left to Batik.
         */
        private static void checkPixels(byte[] bytes, String uri) throws IOException {
            long max = ThreadCtx.limits().getMaxImagePixels();
            try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                Iterator<ImageReader> readers = in != null ? ImageIO.getImageReaders(in) : null;
                if (readers == null || !readers.hasNext()) {
                    return;
                }
                ImageReader reader = readers.next();
                long width;
                long height;
                try {
                    reader.setInput(in, true, true);
                    width = reader.getWidth(0);
                    height = reader.getHeight(0);
                } catch (IOException | RuntimeException unreadable) {
                    return;
                } finally {
                    reader.dispose();
                }
                if ((double) width * height > max) {
                    throw new IOException("The image " + (uri.length() > 100 ? uri.substring(0, 100) + "..." : uri) +
                            " of " + width + " x " + height + " pixels is larger than the limit of " + max + " pixels");
                }
            }
        }

        private static boolean isGif(byte[] bytes) {
            return bytes.length > 4 && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8';
        }

        /**
         * Batik decodes GIF only from a URL, through the JDK, so a GIF is converted to PNG
         * here, after its size was checked. Returns the bytes as they are if they can not
         * be converted.
         */
        private static byte[] gifToPng(byte[] gif) {
            try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(gif))) {
                Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
                if (!readers.hasNext()) {
                    return gif;
                }
                ImageReader reader = readers.next();
                try {
                    reader.setInput(in);
                    BufferedImage image = reader.read(0);
                    ByteArrayOutputStream png = new ByteArrayOutputStream();
                    return ImageIO.write(image, "png", png) ? png.toByteArray() : gif;
                } finally {
                    reader.dispose();
                }
            } catch (IOException | RuntimeException e) {
                return gif;
            }
        }

        /**
         * Whether the content starts with '&lt;' (after a byte order mark or white space),
         * which no raster format does.
         */
        private static boolean startsWithMarkup(InputStream in) throws IOException {
            in.mark(512);
            try {
                for (int i = 0; i < 512; i++) {
                    int c = in.read();
                    if (c == '<') {
                        return true;
                    } else if (c != 0xEF && c != 0xBB && c != 0xBF && !Character.isWhitespace(c)) {
                        return false;
                    }
                }
                return false;
            } finally {
                in.reset();
            }
        }
    }
}
