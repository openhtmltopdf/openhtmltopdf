package com.openhtmltopdf.util;

/**
 * Thrown when a document needs more of a resource than a configured limit allows, such as
 * more pages than the builder's <code>useMaxPageCount</code> or a page image larger than a
 * page processor allocates. The render is abandoned instead of exhausting the heap.
 */
public class LimitExceededException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public LimitExceededException(String message) {
        super(message);
    }
}
