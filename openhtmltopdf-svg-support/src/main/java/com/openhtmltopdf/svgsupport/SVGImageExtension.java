package com.openhtmltopdf.svgsupport;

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
import java.util.logging.Level;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.apache.batik.bridge.BridgeContext;
import org.apache.batik.bridge.SVGBridgeExtension;
import org.apache.batik.bridge.SVGImageElementBridge;
import org.apache.batik.bridge.UserAgent;
import org.apache.batik.bridge.svg12.SVG12BridgeContext;
import org.apache.batik.bridge.svg12.SVG12BridgeExtension;
import org.apache.batik.gvt.GraphicsNode;
import org.apache.batik.util.ParsedURL;
import org.w3c.dom.DOMException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.svg.SVGDocument;

import com.openhtmltopdf.extend.UserAgentCallback;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceType;
import com.openhtmltopdf.util.LogMessageId;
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
                return new URI(parsedURI.getSchemeSpecificPart()).isAbsolute() ?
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

    private static class BridgeCtx extends BridgeContext {
        UserAgentCallback uac;

        public BridgeCtx(UserAgent userAgent, UserAgentCallback userAgentCallback) {
            super(userAgent, new OpenHtmlDocumentLoader(userAgent, userAgentCallback));
            this.uac = userAgentCallback;
        }

        @SuppressWarnings({ "rawtypes", "unchecked" })
        @Override
        public List getBridgeExtensions(Document doc) {
            List existing = super.getBridgeExtensions(doc);
            existing.add(new Ext(uac));
            return existing;
        }
    }

    private static class Bridge12Ctx extends SVG12BridgeContext {
        UserAgentCallback uac;

        public Bridge12Ctx(UserAgent userAgent, UserAgentCallback userAgentCallback) {
            super(userAgent, new OpenHtmlDocumentLoader(userAgent, userAgentCallback));
            this.uac = userAgentCallback;
        }

        @SuppressWarnings({ "rawtypes", "unchecked" })
        @Override
        public List getBridgeExtensions(Document doc) {
            List existing = super.getBridgeExtensions(doc);
            existing.add(new Ext12(uac));
            return existing;
        }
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
        }
    }

    private static class ImageBridge extends SVGImageElementBridge {
        // 4096x4096; the JDK decoder Batik used for GIF had no limit at all.
        private static final long MAX_GIF_PIXELS = 1L << 24;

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
            if ("data".equalsIgnoreCase(purl.getProtocol())) {
                return super.createImageGraphicsNode(ctx, e, purl);
            }

            BatikResourceLoader.Loaded loaded;
            try {
                loaded = new BatikResourceLoader(ctx.getUserAgent(), uac).load(purl.toString(), ExternalResourceType.IMAGE_RASTER);
            } catch (IOException ex) {
                return createSVGImageNode(ctx, e, ctx.getUserAgent().getBrokenLinkDocument(e, purl.toString(), ex.getMessage()));
            }

            try {
                InputStream in = new BufferedInputStream(ParsedURL.checkGZIP(new ByteArrayInputStream(loaded.bytes)));
                if (startsWithMarkup(in)) {
                    // Loaded under its own URI, so that relative references inside resolve.
                    imgDocument = (SVGDocument) ctx.getDocumentLoader().loadDocument(loaded.uri, in);
                    return createSVGImageNode(ctx, e, imgDocument);
                }
            } catch (IOException | DOMException | ClassCastException ex) {
                return createSVGImageNode(ctx, e, ctx.getUserAgent().getBrokenLinkDocument(e, loaded.uri, ex.getMessage()));
            }

            // A raster image is handed over as a data: URL. Given the original URL, Batik
            // would fetch any format it can not decode from memory again itself, and keep
            // the image in its global cache under that URL for every later render.
            byte[] bytes = isGif(loaded.bytes) ? gifToPng(loaded.bytes) : loaded.bytes;
            String data = "data:;base64," + Base64.getEncoder().encodeToString(bytes);
            return super.createImageGraphicsNode(ctx, e, new ParsedURL(data));
        }

        private static boolean isGif(byte[] bytes) {
            return bytes.length > 4 && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8';
        }

        /**
         * Batik decodes GIF only from a URL, through the JDK, so a GIF is converted to PNG
         * here. Returns the bytes as they are if they can not be converted.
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
                    // Only the size is read so far; refuse a small file that decodes huge.
                    if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_GIF_PIXELS) {
                        return gif;
                    }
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
