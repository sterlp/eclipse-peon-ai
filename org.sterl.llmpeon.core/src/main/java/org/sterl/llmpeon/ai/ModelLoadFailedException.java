package org.sterl.llmpeon.ai;

/**
 * Thrown when an AI model list fetch fails — because the HTTP request itself failed,
 * the server responded with a non-2xx status, or the response body could not be parsed.
 *
 * <p>The existing 2-arg constructor (message, cause) keeps its {@code REQUEST_FAILED} default
 * so upstream callers stay compatible. The 3-arg constructor produces HTTP_ERROR (with status)
 * or INVALID_RESPONSE (without status) — the caller never embeds a foreign cause.</p>
 */
public class ModelLoadFailedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public enum FailureKind { REQUEST_FAILED, HTTP_ERROR, INVALID_RESPONSE }

    private final FailureKind kind;
    private final Integer httpStatus;

    /** Kept for compatibility: kind = REQUEST_FAILED, no HTTP status. */
    public ModelLoadFailedException(String message, Throwable cause) {
        super(message, cause);
        this.kind = FailureKind.REQUEST_FAILED;
        this.httpStatus = null;
    }

    /**
     * A structured failure. {@code kind} is HTTP_ERROR (with status) or INVALID_RESPONSE
     * (without status). {@code httpStatus} is null for INVALID_RESPONSE.
     */
    public ModelLoadFailedException(String message, FailureKind kind, Integer httpStatus) {
        super(message);
        this.kind = kind;
        this.httpStatus = httpStatus;
    }

    public FailureKind getKind() { return kind; }

    /** The HTTP status code that caused the failure, or null. */
    public Integer getHttpStatus() { return httpStatus; }
}
