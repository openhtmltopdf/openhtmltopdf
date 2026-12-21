package com.openhtmltopdf.util;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.FilterReader;
import java.io.IOException;
import java.io.InputStream;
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
        if (is == null) {
            return null;
        }
        return new FilterInputStream(is) {
            private long count;

            private int counted(int n) throws IOException {
                if (n > 0) {
                    count += n;
                    if (count > maxBytes) {
                        throw new IOException(what + " is larger than the limit of " + maxBytes + " bytes");
                    }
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
                return counted(super.read(b, off, len));
            }

            @Override
            public long skip(long n) throws IOException {
                long skipped = super.skip(n);
                counted((int) Math.min(skipped, Integer.MAX_VALUE));
                return skipped;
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
        if (reader == null) {
            return null;
        }
        return new FilterReader(reader) {
            private long count;

            private int counted(int n) throws IOException {
                if (n > 0) {
                    count += n;
                    if (count > maxChars) {
                        throw new IOException(what + " is larger than the limit of " + maxChars + " characters");
                    }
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
                return counted(super.read(cbuf, off, len));
            }

            @Override
            public long skip(long n) throws IOException {
                long skipped = super.skip(n);
                counted((int) Math.min(skipped, Integer.MAX_VALUE));
                return skipped;
            }

            @Override
            public boolean markSupported() {
                return false;
            }
        };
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
