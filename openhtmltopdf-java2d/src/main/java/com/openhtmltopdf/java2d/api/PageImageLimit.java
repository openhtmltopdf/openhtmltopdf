package com.openhtmltopdf.java2d.api;

import com.openhtmltopdf.util.LimitExceededException;
import com.openhtmltopdf.util.ThreadCtx;

/**
 * Checks the size of a page image against
 * {@link com.openhtmltopdf.outputdevice.helper.RenderLimits#getMaxPageImagePixels()}. An
 * <code>@page</code> size, or a tall document rendered as one image, is set by the
 * document, so it could otherwise ask for an image of many gigabytes.
 */
final class PageImageLimit {
    private PageImageLimit() {
    }

    /**
     * Throws a {@link LimitExceededException} when a page image of this size, in pixels,
     * is larger than the limit of the render running on this thread.
     */
    static void check(double width, double height) {
        long max = ThreadCtx.limits().getMaxPageImagePixels();
        if (!(width >= 0 && height >= 0) || width * height > max) {
            throw new LimitExceededException(
                "A page image of " + (long) width + " x " + (long) height +
                " pixels is larger than the limit of " + max + " pixels");
        }
    }
}
