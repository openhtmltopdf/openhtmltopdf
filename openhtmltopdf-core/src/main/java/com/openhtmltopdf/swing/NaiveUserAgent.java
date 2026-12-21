/*
 * NaiveUserAgent.java
 * Copyright (c) 2004, 2005 Torbjoern Gannholm
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public License
 * as published by the Free Software Foundation; either version 2.1
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA 02111-1307, USA.
 *
 */

package com.openhtmltopdf.swing;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;
import java.util.logging.Level;
import java.util.regex.Pattern;

import com.openhtmltopdf.event.DocumentListener;
import com.openhtmltopdf.extend.FSImage;
import com.openhtmltopdf.extend.FSUriResolver;
import com.openhtmltopdf.extend.FSStreamFactory;
import com.openhtmltopdf.extend.FSStream;
import com.openhtmltopdf.extend.SVGDrawer;
import com.openhtmltopdf.extend.UserAgentCallback;
import com.openhtmltopdf.render.FSSVGImage;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceType;
import com.openhtmltopdf.outputdevice.helper.RenderLimits;
import com.openhtmltopdf.resource.CSSResource;
import com.openhtmltopdf.resource.ImageResource;
import com.openhtmltopdf.resource.XMLResource;
import com.openhtmltopdf.util.LogMessageId;
import com.openhtmltopdf.util.OpenUtil;
import com.openhtmltopdf.util.ThreadCtx;
import com.openhtmltopdf.util.XRLog;

/**
 * <p>NaiveUserAgent is a simple implementation of {@link UserAgentCallback} which places no restrictions on what
 * XML, CSS or images are loaded.</p>
 *
 * <p>The NaiveUserAgent has a simple per-run cache for images so that the same image is not embedded in a document
 * multiple times.</p>
 *
 * @author Torbjoern Gannholm
 */
public abstract class NaiveUserAgent implements UserAgentCallback, DocumentListener {

  /**
   * a (simple) cache
   * This is only useful for the one run.
   */
  protected final LinkedHashMap<String, ImageResource> _imageCache = new LinkedHashMap<>();
  protected final FSUriResolver DEFAULT_URI_RESOLVER = new DefaultUriResolver();

  protected final Map<ExternalResourceControlPriority, BiPredicate<String, ExternalResourceType>> _accessControllers =
      new EnumMap<>(ExternalResourceControlPriority.class);

  protected FSUriResolver _resolver = DEFAULT_URI_RESOLVER;
  protected String _baseUri;
  protected Map<String, FSStreamFactory> _protocolsStreamFactory = new HashMap<>();
  protected SVGDrawer _svgDrawer;

  protected long _maxResourceSize = RenderLimits.DEFAULT.getMaxResourceSize();

  /**
   * Hosts that timed out during this render. They are not asked again, so that many
   * URLs on a silent server do not each cost the full timeout.
   */
  protected final Set<String> _timedOutHosts = new HashSet<>();

  /** The most HTTP redirects followed for one resource. */
  static final int MAX_REDIRECTS = 5;

  /**
   * The user agent and resource type of the stream being opened on this thread, so that
   * {@link DefaultHttpStreamFactory} can check redirects and report timeouts.
   */
  private static final ThreadLocal<Fetch> FETCH = new ThreadLocal<>();

  private static final class Fetch {
    final NaiveUserAgent agent;
    final ExternalResourceType type;
    /** When opening began, for {@link RenderLimits#getMaxResourceTime()}. */
    final long start = System.nanoTime();
    /** The URI last opened for this resource, after redirects. */
    String finalUri;

    Fetch(NaiveUserAgent agent, ExternalResourceType type) {
      this.agent = agent;
      this.type = type;
    }
  }

  /**
   * The URI last passed to {@link #openStream(String, ExternalResourceType)} and where it
   * led after redirects, so that an image found to be an SVG is checked at its final URI.
   */
  private String _lastOpened;
  private String _lastFinal;

  /**
   * Disconnects an HTTP request whose headers have not arrived within the time left for
   * the resource: the read timeout only bounds the wait for each packet, so headers sent
   * a byte at a time would otherwise never time out.
   */
  private static final class Watchdog {
    static final ScheduledThreadPoolExecutor EXECUTOR = new ScheduledThreadPoolExecutor(1, r -> {
      Thread thread = new Thread(r, "openhtmltopdf-resource-timeout");
      thread.setDaemon(true);
      thread.setContextClassLoader(null);
      return thread;
    });

    static {
      EXECUTOR.setKeepAliveTime(10, TimeUnit.SECONDS);
      EXECUTOR.allowCoreThreadTimeOut(true);
      EXECUTOR.setRemoveOnCancelPolicy(true);
    }
  }

  public NaiveUserAgent() {
    FSStreamFactory factory = new DefaultHttpStreamFactory();
    this._protocolsStreamFactory.put("http", factory);
    this._protocolsStreamFactory.put("https", factory);
    this._protocolsStreamFactory.put("data", new DataUriFactory());
    this._protocolsStreamFactory.put("classpath", new ClassPathStreamFactory());
  }

  public static class ClassPathStream implements FSStream {

    private final InputStream strm;

    public ClassPathStream(InputStream strm) {
      this.strm = strm;
    }

    @Override
    public InputStream getStream() {
      return strm;
    }

    @Override
    public Reader getReader() {
      InputStream is = getStream();
      if (is == null) {
        return null;
      }
      return new InputStreamReader(is, StandardCharsets.UTF_8);
    }
  }

  public static class ClassPathStreamFactory implements FSStreamFactory {

    private final ClassLoader classLoader;

    public ClassPathStreamFactory() {
      this(null);
    }

    public ClassPathStreamFactory(ClassLoader classLoader) {
      this.classLoader = classLoader != null ? classLoader : getClassLoader();
    }

    @Override
    public FSStream getUrl(String uri) {
      InputStream is = uri != null ? getStream(uri) : null;
      return new ClassPathStream(is);
    }

    private String getPath(String uri) {
      URI fullUri;
      try {
        fullUri = new URI(uri);
      } catch (URISyntaxException e) {
        XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_MALFORMED_URL, uri, e);
        return null;
      }

      String path = fullUri.isOpaque() ? fullUri.getSchemeSpecificPart() : fullUri.getPath();
      if (path.startsWith("/")) {
        path = path.substring(1);
      }
      return path;
    }

    private InputStream getStream(String uri) {
      if (uri == null) {
        return null;
      }

      String path = getPath(uri);
      if (path == null) {
        return null;
      }

      InputStream is;
      if (classLoader != null) {
        is = classLoader.getResourceAsStream(path);
      }
      else {
        is = ClassLoader.getSystemResourceAsStream(path);
      }
      if (is == null) {
        XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_ITEM_AT_URI_NOT_FOUND, uri);
      }
      return is;
    }

    /**
     * Return the ClassLoader to use: typically the thread context ClassLoader, if available;
     * the ClassLoader that loaded this class will be used as fallback.
     *
     * @return the ClassLoader (only {@code null} if even the system ClassLoader isn't accessible)
     * @see Thread#getContextClassLoader()
     * @see ClassLoader#getSystemClassLoader()
     */
    private static ClassLoader getClassLoader() {
      ClassLoader cl = null;
      try {
        cl = Thread.currentThread().getContextClassLoader();
      }
      catch (Throwable ex) {
        // Cannot access thread context ClassLoader - falling back...
      }
      if (cl == null) {
        // No thread context class loader -> use class loader of this class.
        cl = ClassPathStream.class.getClassLoader();
        if (cl == null) {
          // getClassLoader() returning null indicates the bootstrap ClassLoader
          try {
            cl = ClassLoader.getSystemClassLoader();
          }
          catch (Throwable ex) {
            // Cannot access system ClassLoader - oh well, maybe the caller can live with null...
          }
        }
      }
      return cl;
    }
  }

  /**
   * Get the binary content of an embedded base 64 image.
   *
   * @param imageDataUri URI of the embedded image
   * @return The binary content
   */
  public static byte[] getEmbeddedBase64Image(String imageDataUri) {
    int b64Index = imageDataUri.indexOf("base64,");
    if (b64Index != -1) {
      String b64encoded = imageDataUri.substring(b64Index + "base64,".length());
      return DataUriFactory.fromBase64Encoded(b64encoded);
    } else {
      XRLog.log(Level.SEVERE, LogMessageId.LogMessageId0Param.LOAD_EMBEDDED_DATA_URI_MUST_BE_ENCODED_IN_BASE64);
    }
    return null;
  }

  public void setProtocolsStreamFactory(Map<String, FSStreamFactory> protocolsStreamFactory) {
    this._protocolsStreamFactory = protocolsStreamFactory;
  }

  /**
   * The most bytes (characters for a reader) read from one resource, such as an image,
   * font or stylesheet. Reading past it fails like any other read error, so that an
   * endless resource can not fill the heap. The renderers set it from
   * {@link RenderLimits#getMaxResourceSize()}.
   */
  public long getMaxResourceSize() {
    return _maxResourceSize;
  }

  /**
   * Sets the most bytes read from one resource, see {@link #getMaxResourceSize()}.
   */
  public void setMaxResourceSize(long maxResourceSize) {
    this._maxResourceSize = maxResourceSize;
  }

  public void setUriResolver(FSUriResolver resolver) {
    this._resolver = resolver;
  }

  /**
   * Sets the drawer used for SVG images that arrive through the image pipeline rather than
   * as a replaced element, ie. SVGs used as CSS images such as <code>background-image</code>.
   * Without one, such images can not be drawn.
   */
  public void setSVGDrawer(SVGDrawer svgDrawer) {
    this._svgDrawer = svgDrawer;
  }

  /**
   * Builds an image for SVG content, to be drawn by the SVG drawer rather than decoded as a
   * bitmap.
   *
   * @param uri the resolved URI, for logging
   * @param content the SVG document
   * @param dotsPerPixel dots per CSS pixel of the output
   *
   * @return the image, or null if there is no SVG drawer or the content could not be used.
   */
  protected FSImage buildSVGImage(String uri, byte[] content, double dotsPerPixel) {
    if (this._svgDrawer == null) {
      XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.LOAD_SVG_IMAGE_WITHOUT_SVG_DRAWER, uri);
      return null;
    }

    FSImage image = null;

    try (InputStream svgStream = new ByteArrayInputStream(content)) {
      XMLResource xml = XMLResource.load(svgStream);

      if (xml != null && xml.getDocument() != null) {
        image = FSSVGImage.create(
            xml.getDocument().getDocumentElement(), this._svgDrawer, dotsPerPixel, uri);
      }
    } catch (IOException | RuntimeException e) {
      // XMLResource::load throws an unchecked XRRuntimeException for malformed content.
      XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_CANT_READ_IMAGE_FILE_FOR_URI, uri, e);
      return null;
    }

    // A null image has already been reported, either by the drawer or by FSSVGImage.
    return image;
  }

  /**
   * Throws an {@link IOException} when an image of this size, in pixels, is larger than
   * {@link RenderLimits#getMaxImagePixels()} of the render running on this thread, so that
   * it fails to load like a missing image instead of being decoded.
   */
  protected static void checkImagePixels(long width, long height, String uri) throws IOException {
    long max = ThreadCtx.limits().getMaxImagePixels();
    if (width < 0 || height < 0 || (double) width * height > max) {
      throw new IOException("The image " + (uri != null && uri.length() > 100 ? uri.substring(0, 100) + "..." : uri) +
          " of " + width + " x " + height + " pixels is larger than the limit of " + max + " pixels");
    }
  }

  /**
   * Whether an image that turned out to be an SVG may be drawn as one: it was checked
   * as a raster image, so it is checked again as {@link ExternalResourceType#XML_SVG}.
   */
  protected boolean isSvgAllowed(String uri, String resolved) {
    if (!checkAccessAllowed(uri, ExternalResourceType.XML_SVG, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI) ||
        !checkAccessAllowed(resolved, ExternalResourceType.XML_SVG, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI)) {
      return false;
    }
    // Redirected: the content came from elsewhere, which was only checked as an image.
    String redirected = resolved != null && resolved.equals(_lastOpened) ? _lastFinal : null;
    return redirected == null || redirected.equals(resolved) ||
           checkAccessAllowed(redirected, ExternalResourceType.XML_SVG, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
  }

  /**
   * Whether the resource this user agent opened last was the given resolved URI and was read
   * from that URI itself, not from where a redirect led, so that it may be cached under it.
   */
  public boolean wasReadFrom(String resolvedUri) {
    return resolvedUri != null && resolvedUri.equals(_lastOpened) && resolvedUri.equals(_lastFinal);
  }

  public FSUriResolver getDefaultUriResolver() {
    return DEFAULT_URI_RESOLVER;
  }

  /**
   * Empties the image cache entirely.
   */
  @Deprecated
  public void clearImageCache() {
    _imageCache.clear();
  }

  protected FSStreamFactory getProtocolFactory(String protocol) {
    FSStreamFactory factory = _protocolsStreamFactory.get(protocol);
    if (factory == null && protocol != null) {
      // URI schemes are case-insensitive: HTTP: is http:.
      factory = _protocolsStreamFactory.get(protocol.toLowerCase(Locale.ROOT));
    }
    return factory;
  }

  protected boolean hasProtocolFactory(String protocol) {
    return getProtocolFactory(protocol) != null;
  }

  /**
   * Opens a URI whose scheme has no stream factory, with the connect and read timeouts
   * of {@link DefaultHttpStreamFactory}, so that a silent server can not hold the
   * render forever.
   */
  private static InputStream openWithTimeouts(String uri) throws URISyntaxException, IOException {
    if (uri.regionMatches(true, 0, "jar:", 0, 4) && !uri.regionMatches(true, 4, "file:", 0, 5)) {
      // The JDK downloads a jar: archive from any other scheme to a temporary file itself,
      // with no timeout and no size limit, before our stream sees a byte.
      throw new IOException("jar: URLs are only read from local files, not " + uri);
    }
    return openConnection(uri, DefaultHttpStreamFactory.CONNECTION_TIMEOUT, DefaultHttpStreamFactory.READ_TIMEOUT);
  }

  /**
   * Opens a URI with the given timeouts. HTTP redirects are followed here, not by the JDK,
   * so that each target is checked like the first URI; file: URIs are only opened for
   * regular files, as they have no timeout and a FIFO or device would block or never end.
   * Connecting, the headers and every redirect count against
   * {@link RenderLimits#getMaxResourceTime()}: the timeouts are cut to the time left.
   */
  static InputStream openConnection(String uri, int connectTimeout, int readTimeout)
      throws URISyntaxException, IOException {
    Fetch fetch = FETCH.get();
    long start = fetch != null ? fetch.start : System.nanoTime();
    long budget = ThreadCtx.limits().getMaxResourceTime();
    String current = uri;

    for (int redirects = 0; ; redirects++) {
      requireRegularFile(current);

      long remaining = remainingMillis(start, budget);
      if (remaining <= 0) {
        timedOut(current);
        throw new SocketTimeoutException(uri + " took longer than the limit of " + budget + " ms to open");
      }

      URLConnection conn;
      try {
        conn = new URI(current).toURL().openConnection();
      } catch (IllegalArgumentException e) {
        throw new MalformedURLException(current + ": " + e.getMessage());
      }
      conn.setConnectTimeout(clampTimeout(connectTimeout, remaining));
      conn.setReadTimeout(clampTimeout(readTimeout, remaining));

      if (fetch != null) {
        fetch.finalUri = current;
      }

      if (!(conn instanceof HttpURLConnection)) {
        return conn.getInputStream();
      }

      HttpURLConnection http = (HttpURLConnection) conn;
      http.setInstanceFollowRedirects(false);

      int code;
      AtomicBoolean cutOff = new AtomicBoolean();
      ScheduledFuture<?> watchdog = Watchdog.EXECUTOR.schedule(() -> {
        cutOff.set(true);
        http.disconnect();
      }, remaining, TimeUnit.MILLISECONDS);
      try {
        code = http.getResponseCode();
      } catch (InterruptedIOException e) {
        timedOut(current);
        throw e;
      } catch (IOException e) {
        if (cutOff.get()) {
          timedOut(current);
          throw new SocketTimeoutException(uri + " took longer than the limit of " + budget + " ms to open");
        }
        throw e;
      } finally {
        watchdog.cancel(false);
      }
      if (cutOff.get()) {
        timedOut(current);
        throw new SocketTimeoutException(uri + " took longer than the limit of " + budget + " ms to open");
      }

      if (code != 301 && code != 302 && code != 303 && code != 307 && code != 308) {
        return http.getInputStream();
      }

      String location = http.getHeaderField("Location");
      http.disconnect();

      if (location == null) {
        throw new IOException("Redirect without a location from " + current);
      }
      if (redirects >= MAX_REDIRECTS) {
        throw new IOException("More than " + MAX_REDIRECTS + " redirects for " + uri);
      }

      current = redirectTarget(current, location);
    }
  }

  /** The milliseconds left of the budget since start, 0 or less when it is used up. */
  private static long remainingMillis(long start, long budget) {
    long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    return budget - elapsed;
  }

  /**
   * A timeout of at most the time left: 0, which is no timeout to the JDK, becomes the
   * time left too.
   */
  private static int clampTimeout(int timeout, long remaining) {
    long clamped = timeout <= 0 ? remaining : Math.min(timeout, remaining);
    return (int) Math.max(1, Math.min(Integer.MAX_VALUE, clamped));
  }

  /**
   * Checks a redirect as a new resource: the access controllers before and after
   * resolving it, and the scheme, which must stay the same (the JDK did not follow
   * redirects to another scheme either).
   *
   * @return the resolved target
   * @throws IOException if the redirect is refused
   */
  private static String redirectTarget(String from, String location) throws IOException, URISyntaxException {
    Fetch fetch = FETCH.get();

    if (fetch != null && !fetch.agent.allowsRedirect(location, fetch.type, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI)) {
      throw new IOException("Redirect from " + from + " to " + location + " refused");
    }

    String target = fetch != null ?
        fetch.agent._resolver.resolveURI(from, location) :
        new URI(from).resolve(location).toString();

    if (target == null) {
      throw new IOException("Redirect from " + from + " to " + location + " can not be resolved");
    }

    String fromScheme = new URI(from).getScheme();
    String toScheme = new URI(target).getScheme();
    if (toScheme == null || !toScheme.equalsIgnoreCase(fromScheme) ||
        !(toScheme.equalsIgnoreCase("http") || toScheme.equalsIgnoreCase("https"))) {
      throw new IOException("Redirect from " + from + " to another scheme refused: " + target);
    }

    if (fetch != null) {
      if (fetch.agent.isTimedOutHost(target)) {
        throw new IOException("Redirect to " + target + " refused, the host timed out before");
      }
      if (!fetch.agent.allowsRedirect(target, fetch.type, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI)) {
        throw new IOException("Redirect from " + from + " to " + target + " refused");
      }
    }

    return target;
  }

  private static void restoreFetch(Fetch previous) {
    if (previous == null) {
      FETCH.remove();
    } else {
      FETCH.set(previous);
    }
  }

  private boolean allowsRedirect(String uri, ExternalResourceType type, ExternalResourceControlPriority priority) {
    if (type == null) {
      // Opened without saying what for: follow only if nothing would be checked.
      return _accessControllers.get(priority) == null;
    }
    return checkAccessAllowed(uri, type, priority);
  }

  /**
   * Throws a {@link FileNotFoundException} for a file: URI, or a jar: URI in a file, that
   * does not name a regular file, such as a FIFO, a device or a directory. A file is
   * local when the JDK opens it as one: no host, or the host "~" or "localhost", whatever
   * the port or user.
   */
  private static void requireRegularFile(String uri) throws IOException, URISyntaxException {
    String file;
    if (uri.regionMatches(true, 0, "file:", 0, 5)) {
      file = uri;
    } else if (uri.regionMatches(true, 0, "jar:file:", 0, 9) && uri.indexOf("!/") > 0) {
      file = uri.substring(4, uri.indexOf("!/"));
    } else {
      return;
    }

    try {
      URI parsed = new URI(file);
      String host = parsed.toURL().getHost();
      if (host != null && !host.isEmpty() && !host.equals("~") && !host.equalsIgnoreCase("localhost")) {
        // A file on another host (UNC), left to the JDK as before.
        return;
      }

      File path = parsed.isOpaque() ?
          new File(parsed.getSchemeSpecificPart()) :
          new File(new URI("file", null, parsed.getPath(), null));
      if (Files.isRegularFile(path.toPath())) {
        return;
      }
    } catch (IllegalArgumentException | MalformedURLException e) {
      // Such as a path with a NUL character (InvalidPathException), or none at all: no file to open.
    }
    throw new FileNotFoundException(uri + " is not a regular file");
  }

  /**
   * scheme://host:port of an http(s) URI, with the default port filled in, or null for
   * any other.
   */
  static String hostKey(String uri) {
    boolean https = uri != null && uri.regionMatches(true, 0, "https:", 0, 6);
    if (uri == null || !(https || uri.regionMatches(true, 0, "http:", 0, 5))) {
      return null;
    }
    try {
      URI parsed = new URI(uri);
      if (parsed.getHost() == null) {
        return null;
      }
      int port = parsed.getPort() != -1 ? parsed.getPort() : https ? 443 : 80;
      return (https ? "https://" : "http://") + parsed.getHost().toLowerCase(Locale.ROOT) + ":" + port;
    } catch (URISyntaxException e) {
      return null;
    }
  }

  /** Remembers the host of the URI being opened on this thread as timed out. */
  private static void timedOut(String uri) {
    Fetch fetch = FETCH.get();
    if (fetch != null) {
      fetch.agent.addTimedOutHost(uri);
    }
  }

  private void addTimedOutHost(String uri) {
    String key = hostKey(uri);
    if (key != null) {
      _timedOutHosts.add(key);
    }
  }

  private boolean isTimedOutHost(String uri) {
    String key = hostKey(uri);
    return key != null && _timedOutHosts.contains(key);
  }

  /**
   * Checks what can be checked before a resource is opened: a host that timed out
   * before, and a data: URI whose decoded content is longer than the size limit, which
   * would otherwise be decoded in full first.
   */
  private boolean mayOpen(String uri) {
    if (isTimedOutHost(uri)) {
      XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_IO_PROBLEM_FOR_URI, uri,
          new IOException("Not requested, as an earlier request to this host timed out"));
      return false;
    }
    if (uri.regionMatches(true, 0, "data:", 0, 5) && DataUriFactory.decodedLengthAtLeast(uri) > _maxResourceSize) {
      XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_IO_PROBLEM_FOR_URI, "data: URI",
          new IOException("The data: URI is larger than the limit of " + _maxResourceSize + " bytes"));
      return false;
    }
    return true;
  }

  /**
   * The time left to read a resource whose opening began at the fetch's start: opening
   * it, with its redirects, counted against the same budget.
   */
  private static long timeLeft(Fetch fetch) {
    return Math.max(1, remainingMillis(fetch.start, ThreadCtx.limits().getMaxResourceTime()));
  }

  /** The URI the resource was read from, after redirects. */
  private static String finalUri(Fetch fetch, String uri) {
    return fetch.finalUri != null ? fetch.finalUri : uri;
  }

  /** Remembers the host as timed out when a read times out or runs out of time. */
  private InputStream trackTimeouts(InputStream is, String uri) {
    if (is == null || hostKey(uri) == null) {
      return is;
    }
    return new FilterInputStream(is) {
      @Override
      public int read() throws IOException {
        try {
          return super.read();
        } catch (InterruptedIOException e) {
          addTimedOutHost(uri);
          throw e;
        }
      }

      @Override
      public int read(byte[] b, int off, int len) throws IOException {
        try {
          return super.read(b, off, len);
        } catch (InterruptedIOException e) {
          addTimedOutHost(uri);
          throw e;
        }
      }
    };
  }

  private Reader trackTimeouts(Reader reader, String uri) {
    if (reader == null || hostKey(uri) == null) {
      return reader;
    }
    return new FilterReader(reader) {
      @Override
      public int read() throws IOException {
        try {
          return super.read();
        } catch (InterruptedIOException e) {
          addTimedOutHost(uri);
          throw e;
        }
      }

      @Override
      public int read(char[] cbuf, int off, int len) throws IOException {
        try {
          return super.read(cbuf, off, len);
        } catch (InterruptedIOException e) {
          addTimedOutHost(uri);
          throw e;
        }
      }
    };
  }

  protected String extractProtocol(String uri) throws URISyntaxException {
    int idxSeparator;
    if (uri != null && (idxSeparator = uri.indexOf(':')) > 0) {
      return uri.substring(0, idxSeparator);
    } else {
      throw new URISyntaxException(uri, "missing protocol for URI");
    }
  }

  /**
   * Gets a InputStream for the resource identified by a resolved URI.
   * Redirects are only followed if no access controller is set, see
   * {@link #openStream(String, ExternalResourceType)}.
   */
  protected InputStream openStream(String uri) {
    return openStream(uri, null);
  }

  /**
   * Gets a InputStream for the resource identified by a resolved URI.
   *
   * @param type what the resource is for, so that HTTP redirects can be checked by the
   *        access controllers like the URI itself.
   */
  protected InputStream openStream(String uri, ExternalResourceType type) {
    java.io.InputStream is = null;
    Fetch previous = FETCH.get();
    Fetch fetch = new Fetch(this, type);
    _lastOpened = uri;
    _lastFinal = null;

    try {
      String protocol = extractProtocol(uri);

      if (!mayOpen(uri)) {
        return null;
      }

      FETCH.set(fetch);

      if (hasProtocolFactory(protocol)) {
        FSStream stream = getProtocolFactory(protocol).getUrl(uri);
        is = stream == null ? null : stream.getStream();
      } else {
        try {
          is = openWithTimeouts(uri);
        } catch (java.net.MalformedURLException e) {
          XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_MALFORMED_URL, uri, e);
        } catch (java.io.FileNotFoundException e) {
          XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_ITEM_AT_URI_NOT_FOUND, uri, e);
        } catch (java.io.IOException e) {
          XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_IO_PROBLEM_FOR_URI, uri, e);
        }
      }
    } catch (URISyntaxException e1) {
      XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_MALFORMED_URL, uri, e1);
    } finally {
      restoreFetch(previous);
    }

    String read = finalUri(fetch, uri);
    _lastFinal = read;
    return trackTimeouts(OpenUtil.limit(is, _maxResourceSize, timeLeft(fetch), read), read);
  }

  /**
   * Gets a reader for the identified resource by a resolved URI.
   * Redirects are only followed if no access controller is set, see
   * {@link #openReader(String, ExternalResourceType)}.
   */
  protected Reader openReader(String uri) {
    return openReader(uri, null);
  }

  /**
   * Gets a reader for the identified resource by a resolved URI.
   *
   * @param type what the resource is for, see {@link #openStream(String, ExternalResourceType)}.
   */
  protected Reader openReader(String uri, ExternalResourceType type) {
    InputStream is = null;
    Fetch previous = FETCH.get();
    Fetch fetch = new Fetch(this, type);

    try {
      String protocol = extractProtocol(uri);

      if (!mayOpen(uri)) {
        return null;
      }

      FETCH.set(fetch);

      if (hasProtocolFactory(protocol)) {
        FSStream stream = getProtocolFactory(protocol).getUrl(uri);
        Reader reader = stream == null ? null : stream.getReader();
        String read = finalUri(fetch, uri);
        return trackTimeouts(OpenUtil.limit(reader, _maxResourceSize, timeLeft(fetch), read), read);
      } else {
        try {
          is = openWithTimeouts(uri);
        } catch (java.net.MalformedURLException e) {
          XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_MALFORMED_URL, uri, e);
        } catch (java.io.FileNotFoundException e) {
          XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_ITEM_AT_URI_NOT_FOUND, uri, e);
        } catch (java.io.IOException e) {
          XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_IO_PROBLEM_FOR_URI, uri, e);
        }
      }
    } catch (URISyntaxException e1) {
      XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_MALFORMED_URL, uri, e1);
    } finally {
      restoreFetch(previous);
    }

    String read = finalUri(fetch, uri);
    is = trackTimeouts(OpenUtil.limit(is, _maxResourceSize, timeLeft(fetch), read), read);
    return is == null ? null : new InputStreamReader(is, StandardCharsets.UTF_8);
  }

  protected String readAll(Reader reader) throws IOException {
    return OpenUtil.readAll(reader);
  }

  /**
   * Retrieves the CSS located at the given URI.  It's assumed the URI does point to a CSS file--the URI will
   * be resolved, accessed (using the set FSStreamFactory or URL::openStream), opened, read and then passed into the CSS parser.
   * The result is packed up into an CSSResource for later consumption.
   *
   * @param uri Location of the CSS source.
   * @return A CSSResource containing the CSS reader or null if not available.
   */
  @SuppressWarnings("resource")
  @Override
  public CSSResource getCSSResource(String uri, ExternalResourceType type) {
    if (!checkAccessAllowed(uri, type, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI)) {
      return null;
    }

    String resolved = _resolver.resolveURI(this._baseUri, uri);
    if (!checkAccessAllowed(resolved, type, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI)) {
      return null;
    }

    if (resolved == null) {
      XRLog.log(Level.INFO, LogMessageId.LogMessageId2Param.LOAD_URI_RESOLVER_REJECTED_LOADING_AT_URI, "CSS resource", uri);
      return null;
    }

    // Ownership is transferred to CSSResource which implements Closeable.
    return new CSSResource(openReader(resolved, type));
  }

  public abstract ImageResource getImageResource(String uri, ExternalResourceType type);

  /**
   * Retrieves the XML located at the given URI. It's assumed the URI does point to a XML--the URI will
   * be accessed (using the set HttpStreamFactory or URL::openStream), opened, read and then passed into the XML parser (XMLReader)
   * configured for Flying Saucer. The result is packed up into an XMLResource for later consumption.
   *
   * @param uri Location of the XML source.
   * @return An XMLResource containing the image.
   */
  @Override
  public XMLResource getXMLResource(String uri, ExternalResourceType type) {
    if (!checkAccessAllowed(uri, type, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI)) {
      return null;
    }
    String resolved = _resolver.resolveURI(this._baseUri, uri);
    if (!checkAccessAllowed(resolved, type, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI)) {
      return null;
    }

    if (resolved == null) {
      XRLog.log(Level.INFO, LogMessageId.LogMessageId2Param.LOAD_URI_RESOLVER_REJECTED_LOADING_AT_URI, "XML resource", uri);
      return null;
    }

    try (Reader inputReader = openReader(resolved, type)) {
      return inputReader == null ? null :
          XMLResource.load(inputReader);
    } catch (IOException e) {
      // On auto close, swallow.
      return null;
    }
  }

  @Override
  public byte[] getBinaryResource(String uri, ExternalResourceType type) {
    if (!checkAccessAllowed(uri, type, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI)) {
      return null;
    }
    String resolved = _resolver.resolveURI(this._baseUri, uri);
    if (!checkAccessAllowed(resolved, type, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI)) {
      return null;
    }

    if (resolved == null) {
      XRLog.log(Level.INFO, LogMessageId.LogMessageId2Param.LOAD_URI_RESOLVER_REJECTED_LOADING_AT_URI, "binary resource", uri);
      return null;
    }

    try (InputStream is = openStream(resolved, type)) {
      if (is == null) {
        return null;
      }

      return OpenUtil.readAll(is);
    } catch (IOException e) {
      return null;
    }
  }

  /**
   * Returns true if the given URI was visited, meaning it was requested at some point since initialization.
   *
   * @param uri A URI which might have been visited.
   * @return Always false; visits are not tracked in the NaiveUserAgent.
   */
  @Override
  public boolean isVisited(String uri) {
    return false;
  }

  public void setAccessController(
      ExternalResourceControlPriority prio,
      BiPredicate<String, ExternalResourceType> controller) {
    this._accessControllers.put(prio, controller);
  }

  public boolean checkAccessAllowed(
      String uriOrResolved,
      ExternalResourceType type,
      ExternalResourceControlPriority priority) {
    BiPredicate<String, ExternalResourceType> controller = this._accessControllers.get(priority);

    if (uriOrResolved == null) {
      return false;
    }

    if (controller == null) {
      return true;
    }

    boolean passed = controller.test(uriOrResolved, type);

    if (!passed) {
      XRLog.log(Level.WARNING, LogMessageId.LogMessageId2Param.LOAD_RESOURCE_ACCESS_REJECTED, uriOrResolved, type);
    }

    return passed;
  }

  /**
   * Returns the current baseUrl for this class.
   */
  @Override
  public String getBaseURL() {
    return _baseUri;
  }

  /**
   * URL relative to which URIs are resolved.
   *
   * @param uri A URI which anchors other, possibly relative URIs.
   */
  @Override
  public void setBaseURL(String uri) {
    _baseUri = uri;
  }

  @Override
  @Deprecated
  public void documentStarted() {
    clearImageCache();
  }

  @Override
  @Deprecated
  public void documentLoaded() { /* ignore*/ }

  @Override
  @Deprecated
  public void onLayoutException(Throwable t) { /* ignore*/ }

  @Override
  @Deprecated
  public void onRenderException(Throwable t) { /* ignore*/ }

  @Override
  public String resolveURI(String uri) {
    return _resolver.resolveURI(getBaseURL(), uri);
  }

  @Override
  public String resolveUri(String baseUri, String uri) {
    return _resolver.resolveURI(baseUri, uri);
  }

  public static class DefaultHttpStream implements FSStream {
    private InputStream strm;

    public DefaultHttpStream(InputStream strm) {
      this.strm = strm;
    }

    @Override
    public InputStream getStream() {
      return this.strm;
    }

    @Override
    public Reader getReader() {
      if (this.strm != null) {
        return new InputStreamReader(this.strm, StandardCharsets.UTF_8);
      }
      return null;
    }
  }

  public static class DefaultHttpStreamFactory implements FSStreamFactory {
    final static int CONNECTION_TIMEOUT = 10_000;
    final static int READ_TIMEOUT = 30_000;

    final int connectTimeout;
    final int readTimeout;

    /**
     * Create a FSStreamFactory for http, https with specified timeouts.
     * Uses URLConnection to perform requests.
     * Zero value for timeout specifies no timeout.
     */
    public DefaultHttpStreamFactory(int connectTimeout, int readTimeout) {
      this.connectTimeout = connectTimeout;
      this.readTimeout = readTimeout;
    }

    /**
     * Create a FSStreamFactory with 10 second connect timeout and
     * 30 second read timeout.
     */
    public DefaultHttpStreamFactory() {
      this(CONNECTION_TIMEOUT, READ_TIMEOUT);
    }

    @SuppressWarnings("resource")
    @Override
    public FSStream getUrl(String uri) {
      InputStream is = null;

      try {
        // Follows redirects itself, checking each with the user agent opening the stream.
        is = openConnection(uri, this.connectTimeout, this.readTimeout);
      } catch (java.net.MalformedURLException | URISyntaxException e) {
        XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_MALFORMED_URL, uri, e);
      } catch (java.io.FileNotFoundException e) {
        XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_ITEM_AT_URI_NOT_FOUND, uri, e);
      } catch (java.io.IOException e) {
        XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_IO_PROBLEM_FOR_URI, uri, e);
      }

      // Ownership is transferred to DefaultHttpStream which implements Closeable.
      return new DefaultHttpStream(is);
    }
  }

  private static class ByteStream implements FSStream {

    private final byte[] input;

    ByteStream(byte[] input) {
      this.input = input;
    }

    @Override
    public InputStream getStream() {
      return new ByteArrayInputStream(input);
    }

    @Override
    public Reader getReader() {
      return new InputStreamReader(getStream(), StandardCharsets.UTF_8);
    }
  }

  public static class DataUriFactory implements FSStreamFactory {

    static final Pattern WHITE_SPACE = Pattern.compile("\\s+");

    /**
     * The fewest bytes the data of a data: URI decodes to, counted without decoding it,
     * so that a URI past the size limit is refused before it is decoded.
     */
    static long decodedLengthAtLeast(String url) {
      int idxSeparator = url.indexOf(',');
      if (idxSeparator < 0) {
        return 0;
      }
      long length = 0;
      if (url.indexOf("base64,") == idxSeparator - 6 /* 6 = "base64,".length */) {
        // Four characters, other than white space and padding, make three bytes.
        for (int i = idxSeparator + 1; i < url.length(); i++) {
          char c = url.charAt(i);
          if (!Character.isWhitespace(c) && c != '=') {
            length++;
          }
        }
        return length * 3 / 4;
      }
      // Each character makes at least one byte, each %XX exactly one.
      for (int i = idxSeparator + 1; i < url.length(); i++) {
        if (url.charAt(i) == '%' && i + 2 < url.length()) {
          i += 2;
        }
        length++;
      }
      return length;
    }

    static byte[] fromBase64Encoded(String b64encoded) {
      return Base64.getMimeDecoder().decode(WHITE_SPACE.matcher(b64encoded).replaceAll(""));
    }

    /**
     * Decodes the data part of a data URI that is not base64 encoded. Such data is
     * URL encoded (RFC 2397), so <code>%3Csvg%3E</code> has to become
     * <code>&lt;svg&gt;</code> and <code>%23gradient</code> has to become
     * <code>#gradient</code>.
     *
     * <p>Decoding is lenient: a percent sign that is not followed by two hex digits
     * is kept as-is rather than treated as an error. Inline SVG images are full of
     * unencoded percent signs (<code>width='100%'</code>) and browsers accept them,
     * so rejecting them would be unhelpful.</p>
     */
    static byte[] fromPercentEncoded(String data) {
      ByteArrayOutputStream out = new ByteArrayOutputStream(data.length());
      StringBuilder literal = new StringBuilder(data.length());

      for (int i = 0; i < data.length(); i++) {
        char c = data.charAt(i);
        int hi;
        int lo;

        if (c == '%' &&
            i + 2 < data.length() &&
            (hi = Character.digit(data.charAt(i + 1), 16)) != -1 &&
            (lo = Character.digit(data.charAt(i + 2), 16)) != -1) {

          // Flush the literal characters seen so far, so that we never split a
          // surrogate pair or a multi byte character while encoding them.
          appendUtf8(out, literal);
          out.write((hi << 4) + lo);
          i += 2;
        } else {
          literal.append(c);
        }
      }

      appendUtf8(out, literal);
      return out.toByteArray();
    }

    private static void appendUtf8(ByteArrayOutputStream out, StringBuilder literal) {
      if (literal.length() != 0) {
        byte[] bytes = literal.toString().getBytes(StandardCharsets.UTF_8);
        out.write(bytes, 0, bytes.length);
        literal.setLength(0);
      }
    }

    @Override
    public FSStream getUrl(String url) {
      int idxSeparator;
      if (url != null && url.regionMatches(true, 0, "data:", 0, 5) && (idxSeparator = url.indexOf(',')) > 0) {
        String data = url.substring(idxSeparator + 1);
        byte[] res;
        if (url.indexOf("base64,") == idxSeparator - 6 /* 6 = "base64,".length */) {
          try {
            res = fromBase64Encoded(data);
          } catch (IllegalArgumentException e) {
            // Malformed, such as with a #fragment: a missing resource, not a failed render.
            XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_MALFORMED_URL,
                url.length() > 100 ? url.substring(0, 100) + "..." : url, e);
            return null;
          }
        } else {
          res = fromPercentEncoded(data);
        }
        return new ByteStream(res);
      }
      return null;
    }
  }

  public static class DefaultAccessController
      implements BiPredicate<String, ExternalResourceType> {

    public boolean test(String uri, ExternalResourceType resourceType) {
      if (resourceType == null) {
        return false;
      }

      switch (resourceType) {
        case BINARY:
        case CSS:
        case FONT:
        case IMAGE_RASTER:
        case XML_XHTML:
        case XML_SVG:
        case PDF:
        case SVG_BINARY:
          return true;
        case FILE_EMBED:
          return false;
      }

      return false;
    }
  }

  public static class DefaultUriResolver implements FSUriResolver {
    /**
     * Resolves the URI; if absolute, leaves as is, if relative, returns an
     * absolute URI based on the baseUrl for the agent.
     *
     * @param uri A URI, possibly relative.
     * @return A URI as String, resolved, or null if there was an exception
     * (for example if the URI is malformed).
     */
    @Override
    public String resolveURI(String baseUri, String uri) {
      if (uri == null || uri.isEmpty()) {
        return null;
      }

      if (uri.regionMatches(true, 0, "data:", 0, 5)) {
        return uri; //bypass URI "formatting" check for data uri, as we may have whitespace in the base64 encoded data
      }

      try {
        URI possiblyRelative = new URI(uri);

        if (possiblyRelative.isAbsolute()) {
          return possiblyRelative.toString();
        } else {
          if (baseUri == null) {
            // If user hasn't provided base URI, just reject resolving relative URIs.
            XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.LOAD_COULD_NOT_RESOLVE_RELATIVE_URI_BECAUSE_NO_BASE_URI_WAS_PROVIDED,
                uri);
            return null;
          } else if (baseUri.startsWith("jar")) {
            // Fix for OpenHTMLtoPDF issue-#125, jar: scheme urls are opaque URIs, so calling
            // base.resolve(relative) on them returns only the relative part. Instead, we resolve
            // against the entry path inside the archive (which is hierarchical) and re-attach the
            // jar part afterwards. This mirrors what java.net.URL's jar handler does, without
            // using the URL constructors, which are deprecated since Java 20.
            int entryStart = baseUri.indexOf("!/");

            if (entryStart < 0) {
              // Same as the URL jar handler, which rejects such base urls with
              // MalformedURLException("no !/ in spec").
              XRLog.log(Level.WARNING, LogMessageId.LogMessageId3Param.EXCEPTION_URI_WITH_BASE_URI_INVALID, uri, "jar scheme", baseUri);
              return null;
            }

            URI baseEntry = new URI(baseUri.substring(entryStart + 1));
            return baseUri.substring(0, entryStart + 1) + baseEntry.resolve(possiblyRelative);
          } else {
            URI base = new URI(baseUri);
            URI absolute = base.resolve(uri);
            return absolute.toString();
          }
        }
      } catch (URISyntaxException e) {
        XRLog.log(Level.WARNING, LogMessageId.LogMessageId3Param.EXCEPTION_URI_WITH_BASE_URI_INVALID, uri, "", baseUri, e);
        return null;
      }
    }
  }
}
