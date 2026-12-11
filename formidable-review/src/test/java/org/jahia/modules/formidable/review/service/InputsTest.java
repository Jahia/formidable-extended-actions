package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.ReviewRefusal;
import org.jahia.modules.formidable.review.model.ReviewStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InputsTest {

    @Test
    void aSiteKeyCannotCarryAPathOrAQuery() {
        assertEquals("skylantern-forms", Inputs.siteKey("skylantern-forms"));
        for (String bad : new String[] {null, "", "../other", "a/b", "a') OR (1=1", "a b", "x".repeat(101)}) {
            ReviewRefusal refusal = assertThrows(ReviewRefusal.class, () -> Inputs.siteKey(bad));
            assertEquals(ReviewRefusal.DENIED, refusal.getMessage());
        }
    }

    @Test
    void anIdentifierIsAUuidAndNeverAPath() {
        assertEquals("836bafa7-2433-473e-8d54-4f1d9617054e", Inputs.identifier("836bafa7-2433-473e-8d54-4f1d9617054E".toLowerCase()));
        for (String bad : new String[] {null, "", "/sites/x", "../../x", "836bafa7-2433-473e-8d54-4f1d9617054e/x", "not-a-uuid"}) {
            assertThrows(ReviewRefusal.class, () -> Inputs.identifier(bad));
        }
    }

    @Test
    void aUsernameHoldsNoQuoteOrSpace() {
        assertEquals("jane.doe@x.org", Inputs.username("jane.doe@x.org"));
        for (String bad : new String[] {null, "", "a b", "o'brien", "<b>", "x".repeat(101)}) {
            assertThrows(ReviewRefusal.class, () -> Inputs.username(bad));
        }
    }

    @Test
    void theStatusFilterIsOptionalAndStrict() {
        assertFalse(Inputs.statusFilter(null).isPresent());
        assertFalse(Inputs.statusFilter(" ").isPresent());
        assertEquals(ReviewStatus.IN_REVIEW, Inputs.statusFilter("inReview").orElseThrow());
        assertThrows(ReviewRefusal.class, () -> Inputs.statusFilter("pending"));
        assertThrows(ReviewRefusal.class, () -> Inputs.statusFilter("approved' OR 1=1"));
    }

    @Test
    void onlyApprovedAndRejectedAreDecisions() {
        assertEquals(ReviewStatus.APPROVED, Inputs.decision("approved"));
        assertEquals(ReviewStatus.REJECTED, Inputs.decision("rejected"));
        assertThrows(ReviewRefusal.class, () -> Inputs.decision("new"));
        assertThrows(ReviewRefusal.class, () -> Inputs.decision(null));
    }

    @Test
    void aPageIsBounded() {
        assertEquals(0, Inputs.offset(null));
        assertEquals(0, Inputs.offset(-5));
        assertEquals(50, Inputs.offset(50));
        assertEquals(25, Inputs.limit(null));
        assertEquals(1, Inputs.limit(0));
        assertEquals(Inputs.MAX_PAGE, Inputs.limit(100000));
    }

    @Test
    void notesAreCleanedAndBounded() {
        assertNull(Inputs.notes(null));
        assertNull(Inputs.notes("  \u0007 "));
        assertEquals("line one\nline two", Inputs.notes(" line one\nline\u0000 two "));
        String tooLong = "x".repeat(Inputs.MAX_NOTES + 1);
        assertThrows(ReviewRefusal.class, () -> Inputs.notes(tooLong));
        assertEquals("<b>kept as text</b>", Inputs.notes("<b>kept as text</b>"));
    }

    @Test
    void aFailureMessageIsOneShortLine() {
        assertEquals("Salesforce refused the lead", Inputs.message(new IllegalStateException("Salesforce refused\nthe\rlead")));
        assertEquals("a b c", Inputs.message(new IllegalStateException("a\nb\tc")));
        String longText = "e".repeat(1000);
        assertTrue(Inputs.message(new RuntimeException(longText)).length() <= Inputs.MAX_MESSAGE);
        assertEquals("IllegalStateException", Inputs.message(new IllegalStateException()));
        assertFalse(Inputs.message(new RuntimeException("one\ntwo\u0001")).contains("\n"));
    }

    @Test
    void aQuoteInASqlLiteralIsDoubled() {
        assertEquals("it''s", Inputs.sqlLiteral("it's"));
    }
}
