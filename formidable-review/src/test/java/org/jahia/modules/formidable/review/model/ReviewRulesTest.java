package org.jahia.modules.formidable.review.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ReviewRulesTest {

    @Test
    void aNewOrAssignedAnswerTakesAnyDecision() {
        for (ReviewStatus current : new ReviewStatus[] {ReviewStatus.NEW, ReviewStatus.IN_REVIEW}) {
            assertEquals(ReviewRules.Move.APPLY, ReviewRules.decide(current, ReviewStatus.APPROVED));
            assertEquals(ReviewRules.Move.APPLY, ReviewRules.decide(current, ReviewStatus.REJECTED));
        }
    }

    @Test
    void theSameDecisionTwiceChangesNothing() {
        assertEquals(ReviewRules.Move.ALREADY_DECIDED, ReviewRules.decide(ReviewStatus.APPROVED, ReviewStatus.APPROVED));
        assertEquals(ReviewRules.Move.ALREADY_DECIDED, ReviewRules.decide(ReviewStatus.REJECTED, ReviewStatus.REJECTED));
    }

    @Test
    void theOtherDecisionIsRefusedBecauseADecisionIsFinal() {
        assertEquals(ReviewRules.Move.REFUSE, ReviewRules.decide(ReviewStatus.APPROVED, ReviewStatus.REJECTED));
        assertEquals(ReviewRules.Move.REFUSE, ReviewRules.decide(ReviewStatus.REJECTED, ReviewStatus.APPROVED));
    }

    @Test
    void aStatusThatIsNotADecisionCannotBeRequested() {
        assertThrows(IllegalArgumentException.class, () -> ReviewRules.decide(ReviewStatus.NEW, ReviewStatus.IN_REVIEW));
    }

    @Test
    void assigningTakesAnAnswerIntoReviewAndReleasingPutsItBack() {
        assertEquals(ReviewStatus.IN_REVIEW, ReviewRules.afterAssignment(ReviewStatus.NEW, true));
        assertEquals(ReviewStatus.IN_REVIEW, ReviewRules.afterAssignment(ReviewStatus.IN_REVIEW, true));
        assertEquals(ReviewStatus.NEW, ReviewRules.afterAssignment(ReviewStatus.IN_REVIEW, false));
    }

    @Test
    void aDecidedAnswerCannotBeAssigned() {
        assertThrows(IllegalStateException.class, () -> ReviewRules.afterAssignment(ReviewStatus.APPROVED, true));
    }
}
