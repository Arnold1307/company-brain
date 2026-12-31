package dev.openbrain.review.application;

/** The review was refused before a gate result exists: missing token or an unusable diff. */
public final class ReviewRequestException extends RuntimeException {

    private final int status;
    private final String code;

    public ReviewRequestException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }
}
