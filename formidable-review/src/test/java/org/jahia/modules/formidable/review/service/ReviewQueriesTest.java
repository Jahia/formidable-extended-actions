package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.ReviewStatus;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReviewQueriesTest {

    private static final String PATH = "/sites/skylantern-forms/formidable-results/contact";

    @Test
    void theListOfAFormIsNewestFirstAndBindsNothing() {
        String query = ReviewQueries.answers(PATH, null);
        assertEquals("SELECT * FROM [fmdb:formSubmission] AS s WHERE ISDESCENDANTNODE(s, '" + PATH + "')"
                + " ORDER BY s.[jcr:created] DESC", query);
        assertFalse(query.contains("$"), "the live workspace refuses bound variables");
    }

    @Test
    void aStatusFilterIsALiteralOfTheEnum() {
        assertTrue(ReviewQueries.answers(PATH, ReviewStatus.APPROVED).contains("AND s.[reviewStatus] = 'approved'"));
        assertTrue(ReviewQueries.answers(PATH, ReviewStatus.IN_REVIEW).contains("s.[reviewStatus] = 'inReview'"));
    }

    @Test
    void newAlsoMatchesAnAnswerNeverReviewed() {
        assertEquals("(s.[reviewStatus] IS NULL OR s.[reviewStatus] = 'new')", ReviewQueries.statusClause(ReviewStatus.NEW));
    }

    @Test
    void aQuoteInThePathCannotLeaveItsLiteral() {
        assertTrue(ReviewQueries.answers("/sites/x'/y", null).contains("'/sites/x''/y'"));
    }

    /** A constraint on a property declared indexed=no matches nothing and raises no error: the review would never find an answer. */
    @Test
    void everyPropertyAQueryFiltersOnIsIndexedInTheCnd() throws IOException {
        String cnd;
        try (InputStream in = ReviewQueriesTest.class.getResourceAsStream("/META-INF/definitions.cnd")) {
            cnd = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        for (String property : new String[] {"reviewStatus", "reviewAssignee"}) {
            Matcher line = Pattern.compile("(?m)^\\s*- " + property + "\\b.*$").matcher(cnd);
            assertTrue(line.find(), property + " is declared");
            assertFalse(line.group().contains("indexed=no"), line.group());
        }
    }
}
