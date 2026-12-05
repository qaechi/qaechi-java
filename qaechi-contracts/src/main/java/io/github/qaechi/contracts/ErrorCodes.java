package io.github.qaechi.contracts;

import java.util.Set;

/**
 * Known values of {@link ResultEvent#errorCode()}. It is a string, not an enum: new codes may be
 * added within contract v1, and a reader must treat a code it does not know as {@link #INTERNAL}
 * (see {@link #normalize(String)}).
 */
public final class ErrorCodes {

    /** The source path does not exist. */
    public static final String SOURCE_NOT_FOUND = "source_not_found";
    /** The source is over the parser's size limit. */
    public static final String SOURCE_TOO_LARGE = "source_too_large";
    /** A file type the parser cannot read. */
    public static final String UNSUPPORTED_FORMAT = "unsupported_format";
    /** The job request failed validation. */
    public static final String INVALID_REQUEST = "invalid_request";
    /** The job ran past its time limit. */
    public static final String TIMEOUT = "timeout";
    /** An upstream model API refused for rate limits. */
    public static final String RATE_LIMITED = "rate_limited";
    /** An upstream model API failed. */
    public static final String UPSTREAM_ERROR = "upstream_error";
    /** The worker gave up after its delivery attempts. */
    public static final String MAX_ATTEMPTS = "max_attempts";
    /** Anything else. */
    public static final String INTERNAL = "internal";

    /** Every code this version knows. */
    public static final Set<String> KNOWN = Set.of(SOURCE_NOT_FOUND, SOURCE_TOO_LARGE, UNSUPPORTED_FORMAT,
            INVALID_REQUEST, TIMEOUT, RATE_LIMITED, UPSTREAM_ERROR, MAX_ATTEMPTS, INTERNAL);

    private ErrorCodes() {
    }

    /**
     * The code to act on.
     *
     * @param code an error code as received, or null
     * @return null for null, the code itself when known, else {@link #INTERNAL}
     */
    public static String normalize(String code) {
        if (code == null) {
            return null;
        }
        return KNOWN.contains(code) ? code : INTERNAL;
    }

    /**
     * Whether sending the same job again may succeed: false for problems with the document or the
     * request, true for time-outs, rate limits, upstream and internal errors.
     *
     * @param code an error code as received
     * @return whether a retry makes sense
     */
    public static boolean retryable(String code) {
        String c = normalize(code);
        return c == null || !Set.of(SOURCE_NOT_FOUND, SOURCE_TOO_LARGE, UNSUPPORTED_FORMAT, INVALID_REQUEST,
                MAX_ATTEMPTS).contains(c);
    }
}
