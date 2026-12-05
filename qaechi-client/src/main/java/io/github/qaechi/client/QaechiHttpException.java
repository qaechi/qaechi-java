package io.github.qaechi.client;

/** The parser answered with an HTTP error status. */
public class QaechiHttpException extends QaechiException {

    private static final long serialVersionUID = 1L;

    private final int status;
    private final String detail;

    /**
     * An HTTP error.
     *
     * @param method the request method
     * @param path   the request path
     * @param status the response status
     * @param detail the {@code detail} of the response body, or the body itself
     */
    public QaechiHttpException(String method, String path, int status, String detail) {
        super(method + " " + path + ": HTTP " + status + (detail == null || detail.isEmpty() ? "" : ": " + detail));
        this.status = status;
        this.detail = detail;
    }

    /**
     * The HTTP status.
     *
     * @return the status code
     */
    public int status() {
        return status;
    }

    /**
     * What the parser said.
     *
     * @return the error detail, possibly empty
     */
    public String detail() {
        return detail;
    }

    /**
     * Whether the job or result does not exist (HTTP 404).
     *
     * @return status is 404
     */
    public boolean notFound() {
        return status == 404;
    }

    /**
     * Whether the token was refused (HTTP 401).
     *
     * @return status is 401
     */
    public boolean unauthorized() {
        return status == 401;
    }

    /**
     * Whether trying again later may work: 429, 502, 503 and 504.
     *
     * @return the status is one of a busy or restarting server
     */
    public boolean retryable() {
        return status == 429 || status == 502 || status == 503 || status == 504;
    }
}
