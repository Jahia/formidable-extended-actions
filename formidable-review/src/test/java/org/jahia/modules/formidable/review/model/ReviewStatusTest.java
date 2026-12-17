package org.jahia.modules.formidable.review.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReviewStatusTest {

    @Test
    void anAnswerWithNoStoredStatusIsNew() {
        assertEquals(ReviewStatus.NEW, ReviewStatus.ofStored(null));
        assertEquals(ReviewStatus.NEW, ReviewStatus.ofStored(""));
        assertEquals(ReviewStatus.NEW, ReviewStatus.ofStored("garbage"));
    }

    @Test
    void theStoredValuesRoundTrip() {
        for (ReviewStatus status : ReviewStatus.values()) {
            assertEquals(status, ReviewStatus.ofStored(status.value()));
        }
        assertEquals("inReview", ReviewStatus.IN_REVIEW.value());
    }

    @Test
    void parseIsExactAndCaseSensitive() {
        assertTrue(ReviewStatus.parse("approved").isPresent());
        assertFalse(ReviewStatus.parse("APPROVED").isPresent());
        assertFalse(ReviewStatus.parse(null).isPresent());
    }

    @Test
    void onlyApprovedAndRejectedAreDecisions() {
        assertTrue(ReviewStatus.APPROVED.isDecided());
        assertTrue(ReviewStatus.REJECTED.isDecided());
        assertFalse(ReviewStatus.NEW.isDecided());
        assertFalse(ReviewStatus.IN_REVIEW.isDecided());
    }

    @Test
    void anOutcomeIsReadByItsStoredValue() {
        assertEquals(ActionOutcome.SUCCESS, ActionOutcome.parse("success").orElseThrow());
        assertFalse(ActionOutcome.parse("done").isPresent());
    }
}
