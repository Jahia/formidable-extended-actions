package org.jahia.modules.formidable.review.model;

import java.util.Optional;

/** What a recorded run of an action on approval came to. Immutable constants. */
public enum ActionOutcome {

    /** The run started and has not finished (or the server stopped in the middle of it). */
    RUNNING("running"),
    /** The action finished without error: it is never run again for the answer. */
    SUCCESS("success"),
    /** The action failed: the reviewer can retry it. */
    ERROR("error");

    private final String value;

    ActionOutcome(String value) {
        this.value = value;
    }

    /** The value stored in the run record and used by the GraphQL API. */
    public String value() {
        return value;
    }

    /**
     * Reads an outcome by its stored value.
     *
     * @param value the stored text, may be {@code null}
     * @return the outcome, or empty when the text names none
     */
    public static Optional<ActionOutcome> parse(String value) {
        for (ActionOutcome outcome : values()) {
            if (outcome.value.equals(value)) {
                return Optional.of(outcome);
            }
        }
        return Optional.empty();
    }
}
