package org.jahia.modules.formidable.cases;

/**
 * A submission or a read the module refuses, with the HTTP status the browser gets. The message is for the log, never
 * for the visitor: the engine answers an opaque code.
 */
public final class Refusal extends Exception {

    private static final long serialVersionUID = 1L;

    private final int status;

    /**
     * @param status  the HTTP status (an error status)
     * @param message what the log says: no answer of the visitor, no secret
     */
    public Refusal(int status, String message) {
        super(message);
        this.status = status;
    }

    /** @return the HTTP status */
    public int status() {
        return status;
    }

    /** 403: the user is a guest, or not in the step's group. */
    static Refusal forbidden(String message) {
        return new Refusal(403, message);
    }

    /** 404: no such case, or one this step does not work on. */
    static Refusal notFound(String message) {
        return new Refusal(404, message);
    }

    /** 409: the case is not at this step any more, or another user filled it first. */
    static Refusal conflict(String message) {
        return new Refusal(409, message);
    }

    /** 400: the submission lacks what the step needs. */
    static Refusal invalid(String message) {
        return new Refusal(400, message);
    }

    /** 413: an answer or the answers are larger than the limits. */
    static Refusal tooLarge(String message) {
        return new Refusal(413, message);
    }

    /** 429: too many cases started by this user. */
    static Refusal tooMany(String message) {
        return new Refusal(429, message);
    }

    /** 500: the step is configured in a way that cannot work. */
    static Refusal misconfigured(String message) {
        return new Refusal(500, message);
    }
}
