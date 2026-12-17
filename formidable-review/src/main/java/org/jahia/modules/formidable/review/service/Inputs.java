package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.ReviewRefusal;
import org.jahia.modules.formidable.review.model.ReviewStatus;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Checks and cleans every value a caller sends before the module uses it. Each check refuses with a
 * {@link ReviewRefusal} the reviewer can read. Stateless.
 */
final class Inputs {

    /** The longest note a reviewer may write. */
    static final int MAX_NOTES = 4000;
    /** The most answers one page returns. */
    static final int MAX_PAGE = 100;
    /** The longest message shown for a failed action, in characters. */
    static final int MAX_MESSAGE = 400;

    private static final Pattern SITE_KEY = Pattern.compile("[A-Za-z0-9_-]{1,100}");
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_.@+-]{1,100}");

    private Inputs() {
    }

    /** A site key, or the refusal that stands for a missing site. */
    static String siteKey(String value) {
        if (value == null || !SITE_KEY.matcher(value).matches()) {
            throw ReviewRefusal.permissionDenied();
        }
        return value;
    }

    /** A node identifier in canonical form (the caller cannot pass a path), or the refusal of a missing node. */
    static String identifier(String value) {
        if (value == null || value.length() != 36) {
            throw ReviewRefusal.permissionDenied();
        }
        try {
            return UUID.fromString(value).toString();
        } catch (IllegalArgumentException e) {
            throw ReviewRefusal.permissionDenied();
        }
    }

    /** A username, or a refusal that says what is wrong. */
    static String username(String value) {
        if (value == null || !USERNAME.matcher(value).matches()) {
            throw new ReviewRefusal("invalidUsername", "Invalid username");
        }
        return value;
    }

    /** The status filter: absent means every status. */
    static Optional<ReviewStatus> statusFilter(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(ReviewStatus.parse(value)
                .orElseThrow(() -> new ReviewRefusal("invalidStatus", "Unknown status: use new, inReview, approved or rejected")));
    }

    /** A decision: approved or rejected. */
    static ReviewStatus decision(String value) {
        ReviewStatus status = ReviewStatus.parse(value).orElse(null);
        if (status == null || !status.isDecided()) {
            throw new ReviewRefusal("invalidDecision", "A decision is approved or rejected");
        }
        return status;
    }

    /** The offset of a page: absent or negative is the first page. */
    static int offset(Integer value) {
        return value == null || value < 0 ? 0 : value;
    }

    /** The size of a page: absent is 25, never more than {@value #MAX_PAGE}, never less than 1. */
    static int limit(Integer value) {
        if (value == null) {
            return 25;
        }
        return Math.max(1, Math.min(MAX_PAGE, value));
    }

    /**
     * The notes of a decision, without control characters other than line breaks and tabs, trimmed; empty is
     * {@code null}.
     */
    static String notes(String value) {
        if (value == null) {
            return null;
        }
        if (value.length() > MAX_NOTES) {
            throw new ReviewRefusal("notesTooLong", "The notes are limited to " + MAX_NOTES + " characters",
                    java.util.Map.of("max", String.valueOf(MAX_NOTES)));
        }
        String clean = stripControls(value).trim();
        return clean.isEmpty() ? null : clean;
    }

    /**
     * The message of a failed action as the reviewer reads it: one line, no control character, shortened. An action
     * writes it for an operator and never puts a submitted value in it; the cut is a safety net.
     */
    static String message(Throwable failure) {
        String text = failure.getMessage();
        if (text == null || text.isBlank()) {
            return failure.getClass().getSimpleName();
        }
        String line = stripControls(text).replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim();
        return line.length() > MAX_MESSAGE ? line.substring(0, MAX_MESSAGE - 3) + "..." : line;
    }

    private static String stripControls(String value) {
        StringBuilder out = new StringBuilder(value.length());
        value.codePoints().forEach(cp -> {
            if (cp == '\n' || cp == '\t' || cp == '\r' || !Character.isISOControl(cp)) {
                out.appendCodePoint(cp);
            }
        });
        return out.toString();
    }

    /** A single quote doubled, for a value of the JCR-SQL2 statement that the code produced or validated itself. */
    static String sqlLiteral(String value) {
        return value.replace("'", "''");
    }
}
