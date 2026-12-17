package org.jahia.modules.formidable.review.model;

/**
 * The rules of the review state machine, with no repository in them: what a decision or an assignment does to the
 * status of an answer. Stateless; safe to share between threads.
 */
public final class ReviewRules {

    /** What a request to decide does to an answer in its current status. */
    public enum Move {
        /** Record the decision (and, for an approval, run the actions). */
        APPLY,
        /** The answer already carries this very decision: nothing is written and nothing runs again. */
        ALREADY_DECIDED,
        /** The answer carries the other decision: a decision is final. */
        REFUSE
    }

    private ReviewRules() {
    }

    /**
     * Decides what to do with a request to approve or reject.
     *
     * @param current   the status of the answer now
     * @param requested {@link ReviewStatus#APPROVED} or {@link ReviewStatus#REJECTED}
     * @return the move
     * @throws IllegalArgumentException when {@code requested} is not a decision
     */
    public static Move decide(ReviewStatus current, ReviewStatus requested) {
        if (!requested.isDecided()) {
            throw new IllegalArgumentException("not a decision: " + requested);
        }
        if (!current.isDecided()) {
            return Move.APPLY;
        }
        return current == requested ? Move.ALREADY_DECIDED : Move.REFUSE;
    }

    /**
     * The status an answer takes when it is assigned to somebody, or released.
     *
     * @param current     the status now; a decided answer cannot be assigned
     * @param hasAssignee whether somebody is assigned afterwards
     * @return the new status: {@link ReviewStatus#IN_REVIEW} with an assignee, {@link ReviewStatus#NEW} without
     * @throws IllegalStateException when the answer is decided
     */
    public static ReviewStatus afterAssignment(ReviewStatus current, boolean hasAssignee) {
        if (current.isDecided()) {
            throw new IllegalStateException("a decided answer cannot be assigned");
        }
        return hasAssignee ? ReviewStatus.IN_REVIEW : ReviewStatus.NEW;
    }
}
