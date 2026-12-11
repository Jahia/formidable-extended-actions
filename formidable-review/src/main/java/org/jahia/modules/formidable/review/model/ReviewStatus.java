package org.jahia.modules.formidable.review.model;

import java.util.Locale;
import java.util.Optional;

/**
 * The status of a submitted answer in its review. An answer that was never reviewed has no stored status and reads
 * as {@link #NEW}: submitting an answer changes nothing. A decision ({@link #APPROVED}, {@link #REJECTED}) is final.
 *
 * <p>Immutable constants; safe to share between threads.</p>
 */
public enum ReviewStatus {

    /** Nobody has taken the answer yet; also what an answer with no stored status is. */
    NEW("new"),
    /** A reviewer was assigned, no decision yet. */
    IN_REVIEW("inReview"),
    /** Approved: the actions on approval run for it. */
    APPROVED("approved"),
    /** Rejected: no action runs for it. */
    REJECTED("rejected");

    private final String value;

    ReviewStatus(String value) {
        this.value = value;
    }

    /** The value stored in {@code reviewStatus} and used by the GraphQL API. */
    public String value() {
        return value;
    }

    /** Whether the review is over: approved or rejected. */
    public boolean isDecided() {
        return this == APPROVED || this == REJECTED;
    }

    /**
     * Reads a status by its stored value, exactly (case matters: the value is a constraint of the property).
     *
     * @param value the text to read, may be {@code null}
     * @return the status, or empty when the text names none
     */
    public static Optional<ReviewStatus> parse(String value) {
        for (ReviewStatus status : values()) {
            if (status.value.equals(value)) {
                return Optional.of(status);
            }
        }
        return Optional.empty();
    }

    /**
     * The status of an answer from its stored value: an absent or unknown value is {@link #NEW}.
     *
     * @param stored the stored {@code reviewStatus}, may be {@code null}
     * @return never {@code null}
     */
    public static ReviewStatus ofStored(String stored) {
        return parse(stored).orElse(NEW);
    }

    @Override
    public String toString() {
        return value.toUpperCase(Locale.ROOT);
    }
}
