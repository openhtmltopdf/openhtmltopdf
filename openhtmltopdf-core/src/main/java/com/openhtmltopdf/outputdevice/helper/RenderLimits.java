package com.openhtmltopdf.outputdevice.helper;

/**
 * Limits on what one render may cost, so that a crafted document can not hold a render
 * thread forever or exhaust the heap. The defaults suit ordinary documents; raise a
 * limit for documents that need more, or lower it for untrusted input.
 * <br><br>
 * Instances are immutable: each <code>with...</code> method returns a copy, and every
 * limit must be positive.
 * <pre>
 * builder.useRenderLimits(RenderLimits.DEFAULT
 *     .withMaxPageCount(5_000)
 *     .withMaxResourceSize(16 * 1024 * 1024));
 * </pre>
 */
public final class RenderLimits {
    /** The default limits. */
    public static final RenderLimits DEFAULT = new RenderLimits(
            100_000, 128L * 1024 * 1024, 1L << 27, 1024, 10_000, 250_000, 32L * 1024 * 1024, 512,
            1L << 28, 60_000, 256, 100_000);

    private final int maxPageCount;
    private final long maxResourceSize;
    private final long maxPageImagePixels;
    private final int maxLayerNameLength;
    private final int maxLeaderLength;
    private final long maxBackgroundTiles;
    private final long maxOpacityGroupPixels;
    private final int maxTriangulatedPoints;
    private final long maxImagePixels;
    private final long maxResourceTime;
    private final int maxDocumentDepth;
    private final int maxLayoutRetries;

    private RenderLimits(int maxPageCount, long maxResourceSize, long maxPageImagePixels,
            int maxLayerNameLength, int maxLeaderLength, long maxBackgroundTiles,
            long maxOpacityGroupPixels, int maxTriangulatedPoints,
            long maxImagePixels, long maxResourceTime, int maxDocumentDepth, int maxLayoutRetries) {
        this.maxPageCount = positive(maxPageCount, "maxPageCount");
        this.maxResourceSize = positive(maxResourceSize, "maxResourceSize");
        this.maxPageImagePixels = positive(maxPageImagePixels, "maxPageImagePixels");
        this.maxLayerNameLength = positive(maxLayerNameLength, "maxLayerNameLength");
        this.maxLeaderLength = positive(maxLeaderLength, "maxLeaderLength");
        this.maxBackgroundTiles = positive(maxBackgroundTiles, "maxBackgroundTiles");
        this.maxOpacityGroupPixels = positive(maxOpacityGroupPixels, "maxOpacityGroupPixels");
        this.maxTriangulatedPoints = positive(maxTriangulatedPoints, "maxTriangulatedPoints");
        this.maxImagePixels = positive(maxImagePixels, "maxImagePixels");
        this.maxResourceTime = positive(maxResourceTime, "maxResourceTime");
        this.maxDocumentDepth = positive(maxDocumentDepth, "maxDocumentDepth");
        this.maxLayoutRetries = positive(maxLayoutRetries, "maxLayoutRetries");
    }

    private static int positive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive, not " + value);
        }
        return value;
    }

    private static long positive(long value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive, not " + value);
        }
        return value;
    }

    /**
     * The most pages a document may lay out, 100,000 by default. Past it, the render
     * throws a {@link com.openhtmltopdf.util.LimitExceededException}, as a tiny
     * <code>@page</code> size or a very tall block would otherwise add pages until the
     * heap is exhausted.
     */
    public int getMaxPageCount() {
        return maxPageCount;
    }

    public RenderLimits withMaxPageCount(int maxPageCount) {
        return new RenderLimits(maxPageCount, maxResourceSize, maxPageImagePixels, maxLayerNameLength,
                maxLeaderLength, maxBackgroundTiles, maxOpacityGroupPixels, maxTriangulatedPoints,
                maxImagePixels, maxResourceTime, maxDocumentDepth, maxLayoutRetries);
    }

    /**
     * The most bytes read from one external resource, such as an image, font, stylesheet
     * or embedded PDF, 128 MiB by default. A longer resource fails to load like a missing
     * one. A resource read as text through a stream factory's reader counts characters.
     */
    public long getMaxResourceSize() {
        return maxResourceSize;
    }

    public RenderLimits withMaxResourceSize(long maxResourceSize) {
        return new RenderLimits(maxPageCount, maxResourceSize, maxPageImagePixels, maxLayerNameLength,
                maxLeaderLength, maxBackgroundTiles, maxOpacityGroupPixels, maxTriangulatedPoints,
                maxImagePixels, maxResourceTime, maxDocumentDepth, maxLayoutRetries);
    }

    /**
     * The most pixels of one page image allocated by the Java2D page processors,
     * 2<sup>27</sup> (512 MB at four bytes a pixel) by default. A larger page throws a
     * {@link com.openhtmltopdf.util.LimitExceededException}.
     */
    public long getMaxPageImagePixels() {
        return maxPageImagePixels;
    }

    public RenderLimits withMaxPageImagePixels(long maxPageImagePixels) {
        return new RenderLimits(maxPageCount, maxResourceSize, maxPageImagePixels, maxLayerNameLength,
                maxLeaderLength, maxBackgroundTiles, maxOpacityGroupPixels, maxTriangulatedPoints,
                maxImagePixels, maxResourceTime, maxDocumentDepth, maxLayoutRetries);
    }

    /**
     * The longest full name of a CSS <code>@layer</code>, with the names of the layers
     * around it, 1024 characters by default. A rule with a longer one is dropped.
     */
    public int getMaxLayerNameLength() {
        return maxLayerNameLength;
    }

    public RenderLimits withMaxLayerNameLength(int maxLayerNameLength) {
        return new RenderLimits(maxPageCount, maxResourceSize, maxPageImagePixels, maxLayerNameLength,
                maxLeaderLength, maxBackgroundTiles, maxOpacityGroupPixels, maxTriangulatedPoints,
                maxImagePixels, maxResourceTime, maxDocumentDepth, maxLayoutRetries);
    }

    /**
     * The most characters a <code>leader()</code> repeats its value to, 10,000 by default.
     */
    public int getMaxLeaderLength() {
        return maxLeaderLength;
    }

    public RenderLimits withMaxLeaderLength(int maxLeaderLength) {
        return new RenderLimits(maxPageCount, maxResourceSize, maxPageImagePixels, maxLayerNameLength,
                maxLeaderLength, maxBackgroundTiles, maxOpacityGroupPixels, maxTriangulatedPoints,
                maxImagePixels, maxResourceTime, maxDocumentDepth, maxLayoutRetries);
    }

    /**
     * The most tiles drawn for one repeated background image, 250,000 by default. A
     * background that needs more is not drawn.
     */
    public long getMaxBackgroundTiles() {
        return maxBackgroundTiles;
    }

    public RenderLimits withMaxBackgroundTiles(long maxBackgroundTiles) {
        return new RenderLimits(maxPageCount, maxResourceSize, maxPageImagePixels, maxLayerNameLength,
                maxLeaderLength, maxBackgroundTiles, maxOpacityGroupPixels, maxTriangulatedPoints,
                maxImagePixels, maxResourceTime, maxDocumentDepth, maxLayoutRetries);
    }

    /**
     * The most pixels that the open <code>opacity</code> groups of the Java2D output hold
     * together, 32M by default. A group past it is painted straight at its opacity.
     */
    public long getMaxOpacityGroupPixels() {
        return maxOpacityGroupPixels;
    }

    public RenderLimits withMaxOpacityGroupPixels(long maxOpacityGroupPixels) {
        return new RenderLimits(maxPageCount, maxResourceSize, maxPageImagePixels, maxLayerNameLength,
                maxLeaderLength, maxBackgroundTiles, maxOpacityGroupPixels, maxTriangulatedPoints,
                maxImagePixels, maxResourceTime, maxDocumentDepth, maxLayoutRetries);
    }

    /**
     * The most points of an image-map polygon that the PDF output splits into triangles
     * for its link, 512 by default. A larger one is linked by its bounding box.
     */
    public int getMaxTriangulatedPoints() {
        return maxTriangulatedPoints;
    }

    public RenderLimits withMaxTriangulatedPoints(int maxTriangulatedPoints) {
        return new RenderLimits(maxPageCount, maxResourceSize, maxPageImagePixels, maxLayerNameLength,
                maxLeaderLength, maxBackgroundTiles, maxOpacityGroupPixels, maxTriangulatedPoints,
                maxImagePixels, maxResourceTime, maxDocumentDepth, maxLayoutRetries);
    }

    /**
     * The most pixels of one image, by its own size, that is decoded, 2<sup>28</sup>
     * (about 268 million, so a 200-megapixel photo still loads) by default. A larger image
     * fails to load like a missing one, as a few bytes of image header can declare a size
     * whose pixels exhaust the heap. The Java2D output also does not scale an image in
     * memory to a size past this limit.
     */
    public long getMaxImagePixels() {
        return maxImagePixels;
    }

    public RenderLimits withMaxImagePixels(long maxImagePixels) {
        return new RenderLimits(maxPageCount, maxResourceSize, maxPageImagePixels, maxLayerNameLength,
                maxLeaderLength, maxBackgroundTiles, maxOpacityGroupPixels, maxTriangulatedPoints,
                maxImagePixels, maxResourceTime, maxDocumentDepth, maxLayoutRetries);
    }

    /**
     * The most milliseconds spent reading one external resource, 60,000 (one minute) by
     * default. A resource that takes longer, such as one sent a byte at a time just
     * within the read timeout, fails to load like a missing one.
     */
    public long getMaxResourceTime() {
        return maxResourceTime;
    }

    public RenderLimits withMaxResourceTime(long maxResourceTime) {
        return new RenderLimits(maxPageCount, maxResourceSize, maxPageImagePixels, maxLayerNameLength,
                maxLeaderLength, maxBackgroundTiles, maxOpacityGroupPixels, maxTriangulatedPoints,
                maxImagePixels, maxResourceTime, maxDocumentDepth, maxLayoutRetries);
    }

    /**
     * How deep the elements of a document may be nested, 256 by default. A deeper
     * document is refused with a {@link com.openhtmltopdf.util.LimitExceededException}, as
     * style and layout recurse with the nesting and would overflow the stack: on a thread
     * with the default stack size that happened from about 1,400 levels of lists, 1,500 of
     * tables and 3,000 of divs. Applies to parsed documents too, as older JDKs' XML parsers
     * have no depth limit (newer ones stop at 100).
     * <br><br>
     * The boxes laid out for the elements may nest a third deeper, past which layout throws
     * the same exception: missing table parts get boxes of their own, so a table cell
     * without a table and row nests four boxes for its one element. On a thread with a
     * stack smaller than the usual 1 MB, such as 512 KB, lower this limit (to about 150).
     */
    public int getMaxDocumentDepth() {
        return maxDocumentDepth;
    }

    public RenderLimits withMaxDocumentDepth(int maxDocumentDepth) {
        return new RenderLimits(maxPageCount, maxResourceSize, maxPageImagePixels, maxLayerNameLength,
                maxLeaderLength, maxBackgroundTiles, maxOpacityGroupPixels, maxTriangulatedPoints,
                maxImagePixels, maxResourceTime, maxDocumentDepth, maxLayoutRetries);
    }

    /**
     * How many box layouts the layout retries of one run may add, 100,000 by default, or
     * ten for each box of the document if that is more. A retry lays a box out again,
     * with everything inside it: to move it to a new page (page clears,
     * page-break-inside: avoid, widows and orphans), to place a float or inline-block
     * that did not fit, to align a table cell or to measure a repeated table header or
     * footer. Retries nested inside each other multiply, so past this budget boxes keep
     * their first layout, which may then break across a page where the document asks to
     * avoid it, and a warning is logged.
     */
    public int getMaxLayoutRetries() {
        return maxLayoutRetries;
    }

    public RenderLimits withMaxLayoutRetries(int maxLayoutRetries) {
        return new RenderLimits(maxPageCount, maxResourceSize, maxPageImagePixels, maxLayerNameLength,
                maxLeaderLength, maxBackgroundTiles, maxOpacityGroupPixels, maxTriangulatedPoints,
                maxImagePixels, maxResourceTime, maxDocumentDepth, maxLayoutRetries);
    }
}
