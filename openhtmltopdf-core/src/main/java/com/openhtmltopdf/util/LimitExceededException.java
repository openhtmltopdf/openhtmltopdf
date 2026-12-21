package com.openhtmltopdf.util;

/**
 * Thrown when a document needs more than a limit of
 * {@link com.openhtmltopdf.outputdevice.helper.RenderLimits} allows, such as more pages or
 * a larger Java2D page image. The render is abandoned instead of exhausting the heap.
 */
public class LimitExceededException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public LimitExceededException(String message) {
        super(message);
    }
}
