package io.github.qaechi.client;

/** Anything the client could not do: the parser was unreachable, refused, or answered nonsense. */
public class QaechiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * An error with a message.
     *
     * @param message what went wrong
     */
    public QaechiException(String message) {
        super(message);
    }

    /**
     * An error with a cause.
     *
     * @param message what went wrong
     * @param cause   the underlying error
     */
    public QaechiException(String message, Throwable cause) {
        super(message, cause);
    }
}
