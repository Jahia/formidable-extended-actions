package org.jahia.modules.formidable.drafts;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DraftStoreTest {

    @Test
    void theCountQueryFiltersOnTheFormAndTheSiteFolderWithoutBoundVariables() {
        String query = DraftStore.countQuery("skylantern-forms", "836bafa7-2433-473e-8d54-4f1d9617054e");
        assertEquals("SELECT [jcr:uuid] FROM [fmdbdr:draft] WHERE ISDESCENDANTNODE('/sites/skylantern-forms/formidable-drafts')"
                + " AND [formId] = '836bafa7-2433-473e-8d54-4f1d9617054e'", query);
        assertFalse(query.contains("$"), "the live workspace refuses bound variables");
    }

    @Test
    void aQuoteInAValueCannotLeaveItsLiteral() {
        assertTrue(DraftStore.countQuery("site", "x' OR [formId] <> '").contains("= 'x'' OR [formId] <> '''"));
    }

    @Test
    void aSiteKeyCannotCarryAQueryOrAPath() {
        assertThrows(IllegalArgumentException.class, () -> DraftStore.countQuery("a') OR (1=1", "x"));
        assertThrows(IllegalArgumentException.class, () -> DraftStore.countQuery("../other", "x"));
    }

    /** The count is a query on formId: a property declared indexed=no is invisible to it, so the cap would never fire. */
    @Test
    void theFormIdIsIndexedInTheCnd() throws IOException {
        String cnd;
        try (InputStream in = DraftStoreTest.class.getResourceAsStream("/META-INF/definitions.cnd")) {
            cnd = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Matcher line = Pattern.compile("(?m)^\\s*- formId\\b.*$").matcher(cnd);
        assertTrue(line.find(), "formId is declared");
        assertFalse(line.group().contains("indexed=no"), line.group());
    }

    @Test
    void theCleanupDateKeepsItsMilliseconds() {
        assertEquals("2026-12-07T13:11:01.000Z", DraftStore.isoMillis(java.time.Instant.parse("2026-12-07T13:11:01Z")));
        assertEquals("2026-12-07T13:11:01.543Z", DraftStore.isoMillis(java.time.Instant.parse("2026-12-07T13:11:01.543346967Z")));
    }
}
