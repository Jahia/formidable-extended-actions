package org.jahia.modules.formidable.review.model;

import java.util.Map;

/**
 * A request the review refuses: the caller may not review, the answer does not exist, the decision is final, an
 * argument is invalid. The message is written for the reviewer and carries no stored value; the API shows it as is.
 */
public class ReviewRefusal extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** The refusal that stands for a missing site, a missing answer and a missing permission alike. */
    public static final String DENIED = "Permission denied";

    /** The code of the refusal that stands for a missing site, a missing answer and a missing permission. */
    public static final String CODE_DENIED = "denied";
    /** The code of a refusal that has no text of its own in the reviewer's language. */
    public static final String CODE_INVALID = "invalid";

    private final String code;
    private final Map<String, String> params;

    /**
     * A refusal with the code {@value #CODE_INVALID}.
     *
     * @param message the text the reviewer reads when the screen has none for the code
     */
    public ReviewRefusal(String message) {
        this(CODE_INVALID, message, Map.of());
    }

    /**
     * @param code    the code the screen translates into the reviewer's language
     * @param message the English text, for a client that does not translate
     */
    public ReviewRefusal(String code, String message) {
        this(code, message, Map.of());
    }

    /**
     * @param code    the code the screen translates into the reviewer's language
     * @param message the English text, for a client that does not translate
     * @param params  the values the translated text names (never a stored answer)
     */
    public ReviewRefusal(String code, String message, Map<String, String> params) {
        super(message);
        this.code = code;
        this.params = Map.copyOf(params);
    }

    /** @return the code the screen translates */
    public String code() {
        return code;
    }

    /** @return the values the translated text names */
    public Map<String, String> params() {
        return params;
    }

    /** The refusal of a caller who may not know whether the thing exists. */
    public static ReviewRefusal permissionDenied() {
        return new ReviewRefusal(CODE_DENIED, DENIED);
    }
}
