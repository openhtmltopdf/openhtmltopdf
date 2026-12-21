package com.openhtmltopdf.util;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.FilterReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

public class OpenUtil {

	private OpenUtil() {}

	/**
	 * Checks if a code point is printable. If false, it can be safely discarded at the 
	 * rendering stage, else it should be replaced with the replacement character,
	 * if a suitable glyph can not be found.
	 * 
	 * NOTE: This should only be called after a character has been shown to be
	 * NOT present in the font. It can not be called beforehand because some fonts
	 * contain private area characters and so on. Issue#588.
	 * 
	 * @param codePoint
	 * @return whether codePoint is printable
	 */
	public static boolean isCodePointPrintable(int codePoint) {
		if (Character.isISOControl(codePoint))
			return false;
		
		int category = Character.getType(codePoint);
		
		return !(category == Character.CONTROL ||
				 category == Character.FORMAT ||
				 category == Character.UNASSIGNED ||
				 category == Character.PRIVATE_USE ||
				 category == Character.SURROGATE);
	}

    /**
     * Whether the code point should be passed through to the font
     * for rendering. It effectively filters out characters that
     * have been shown to be problematic in some (broken) fonts such
     * as visible soft-hyphens.
     */
    public static boolean isSafeFontCodePointToPrint(int codePoint) {
        switch (codePoint) {
        case 0xAD:        // Soft hyphen, PR#550, FALLTHRU
        case 0xFFFC:      // Object replacement character, Issue#564.
            return false;

        default:
            return true;
        }
    }

	/**
	 * Returns <code>true</code>, when all characters of the given string are printable.
	 * @param str a non-null string to test
	 * @return whether all characters are printable
	 */
	public static boolean areAllCharactersPrintable(String str) {
		Objects.requireNonNull(str, "str");
		return str.codePoints().allMatch(OpenUtil::isSafeFontCodePointToPrint);
	}

	public static Integer parseIntegerOrNull(String possibleInteger) {
	        try {
	            return Integer.parseInt(possibleInteger);
	        } catch (NumberFormatException e) {
	            return null;
	        }
	}

    /**
     * First non-zero value or zero if none.
     */
    public static int firstNonZero(int... values) {
        for (int value : values) {
            if (value != 0) {
                return value;
            }
        }
        return 0;
    }

    public static void closeQuietly(Closeable resource) {
        if (resource != null) {
            try {
                resource.close();
            } catch (IOException e) {
            }
        }
    }

    public static void tryQuietly(Runnable r) {
        try {
            r.run();
        } catch (Throwable e) {
            // Swallow.
        }
    }

    /**
     * Wraps a stream so that reading more than <code>maxBytes</code> from it throws an
     * {@link IOException} instead of going on, so that an endless resource can not
     * fill the heap.
     *
     * @param what names the resource in the exception message, such as its URI
     */
    public static InputStream limit(InputStream is, long maxBytes, String what) {
        return limit(is, maxBytes, Long.MAX_VALUE, what);
    }

    /**
     * Like {@link #limit(InputStream, long, String)}, and reading for longer than
     * <code>maxMillis</code> in all throws an {@link InterruptedIOException}, so that a
     * resource sent a byte at a time, each within the read timeout, can not hold the
     * render for long. The time is checked whenever a read returns.
     */
    public static InputStream limit(InputStream is, long maxBytes, long maxMillis, String what) {
        if (is == null) {
            return null;
        }
        Deadline deadline = new Deadline(maxMillis, what);
        return new FilterInputStream(is) {
            private long count;

            private long counted(long n) throws IOException {
                deadline.check();
                if (n > 0) {
                    // Compared before adding, so that the count can not overflow.
                    if (n > maxBytes - count) {
                        throw new IOException(what + " is larger than the limit of " + maxBytes + " bytes");
                    }
                    count += n;
                }
                return n;
            }

            @Override
            public int read() throws IOException {
                int b = super.read();
                if (b != -1) {
                    counted(1);
                }
                return b;
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                return (int) counted(super.read(b, off, len));
            }

            @Override
            public long skip(long n) throws IOException {
                return counted(super.skip(n));
            }

            @Override
            public boolean markSupported() {
                return false;
            }
        };
    }

    /**
     * Wraps a reader so that reading more than <code>maxChars</code> from it throws an
     * {@link IOException}, see {@link #limit(InputStream, long, String)}.
     */
    public static Reader limit(Reader reader, long maxChars, String what) {
        return limit(reader, maxChars, Long.MAX_VALUE, what);
    }

    /**
     * Wraps a reader with a size and a time limit, see
     * {@link #limit(InputStream, long, long, String)}.
     */
    public static Reader limit(Reader reader, long maxChars, long maxMillis, String what) {
        if (reader == null) {
            return null;
        }
        Deadline deadline = new Deadline(maxMillis, what);
        return new FilterReader(reader) {
            private long count;

            private long counted(long n) throws IOException {
                deadline.check();
                if (n > 0) {
                    // Compared before adding, so that the count can not overflow.
                    if (n > maxChars - count) {
                        throw new IOException(what + " is larger than the limit of " + maxChars + " characters");
                    }
                    count += n;
                }
                return n;
            }

            @Override
            public int read() throws IOException {
                int c = super.read();
                if (c != -1) {
                    counted(1);
                }
                return c;
            }

            @Override
            public int read(char[] cbuf, int off, int len) throws IOException {
                return (int) counted(super.read(cbuf, off, len));
            }

            @Override
            public long skip(long n) throws IOException {
                return counted(super.skip(n));
            }

            @Override
            public boolean markSupported() {
                return false;
            }
        };
    }

    private static final class Deadline {
        private final long start = System.nanoTime();
        private final long maxNanos;
        private final long maxMillis;
        private final String what;

        Deadline(long maxMillis, String what) {
            this.maxMillis = maxMillis;
            // Capped, so that a huge limit can not overflow.
            this.maxNanos = maxMillis >= Long.MAX_VALUE / 1_000_000 ? Long.MAX_VALUE : maxMillis * 1_000_000;
            this.what = what;
        }

        void check() throws InterruptedIOException {
            if (System.nanoTime() - start > maxNanos) {
                throw new InterruptedIOException(what + " took longer than the limit of " + maxMillis + " ms to read");
            }
        }
    }

    public static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream(512);

        byte[] buf = new byte[10240];
        int i;

        while ((i = is.read(buf)) != -1) {
            result.write(buf, 0, i);
        }

        return result.toByteArray();
    }

    public static String readAll(Reader reader) throws IOException {
        StringBuilder buffer = new StringBuilder(256);

        char[] arr = new char[10240];
        int numCharsRead;

        while ((numCharsRead = reader.read(arr, 0, arr.length)) != -1) {
            buffer.append(arr, 0, numCharsRead);
        }

        return buffer.toString();
    }

    /**
     * Reads a stream to a string using UTF-8 encoding.
     */
    public static String readString(InputStream is) throws IOException {
        byte[] bytes = readAll(is);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /**
     * Reads a resource to a string using UTF-8.
     */
    public static String readString(Class<?> clazz, String resource) throws IOException {
        try (InputStream is = clazz.getResourceAsStream(resource)) {
            return readString(is);
        }
    }

    @FunctionalInterface
    public interface ThrowableFunction<T, R> {
        R apply(T arg) throws Exception;
    }

    @FunctionalInterface
    public interface ThrowableConsumer<T> {
        void accept(T arg) throws Exception;
    }

    /**
     * Given a {@link ThrowableFunction} (which can throw checked exceptions) returns
     * a standard {@link Function} (which can't throw checked exceptions).
     * <br><br>
     * In the returned function, checked exceptions are wrapped in {@link RuntimeException}
     * and rethrown.
     */
    public static <T, R> Function<T, R> rethrowingFunction(ThrowableFunction<T, R> func) {
        return arg -> {
            try {
                return func.apply(arg);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
    }

    /**
     * Same as {@link #rethrowingFunction(ThrowableFunction)} for consumers.
     */
    public static <T> Consumer<T> rethrowingConsumer(ThrowableConsumer<T> consumer) {
        return arg -> {
            try {
                consumer.accept(arg);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
    }

}
