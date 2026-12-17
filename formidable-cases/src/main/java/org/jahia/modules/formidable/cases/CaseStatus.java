package org.jahia.modules.formidable.cases;

import java.util.Optional;

/**
 * The five states of a case. The code is what the repository stores and what the resource bundle names
 * ({@code fmdbcs.status.<code>}).
 */
public enum CaseStatus {

    /** The next step is waiting to be filled by its group. */
    IN_PROGRESS("inProgress"),
    /** The next step is an approval, waiting for its group. */
    WAITING_APPROVAL("waitingApproval"),
    /** An approval step approved and there is no later step. */
    APPROVED("approved"),
    /** An approval step rejected: the case is over. */
    REJECTED("rejected"),
    /** The last step was filled and it was not an approval. */
    COMPLETED("completed");

    private final String code;

    CaseStatus(String code) {
        this.code = code;
    }

    /** @return the stored code */
    public String code() {
        return code;
    }

    /** @return whether nothing more happens to a case in this state */
    public boolean terminal() {
        return this == APPROVED || this == REJECTED || this == COMPLETED;
    }

    /**
     * @param code a stored code
     * @return the state, or empty for an unknown code
     */
    public static Optional<CaseStatus> fromCode(String code) {
        for (CaseStatus status : values()) {
            if (status.code.equals(code)) {
                return Optional.of(status);
            }
        }
        return Optional.empty();
    }
}
