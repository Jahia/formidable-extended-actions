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

    private static final java.time.Instant CUTOFF = java.time.Instant.parse("2026-01-02T03:04:05Z");

    @Test
    void theCountQueryFiltersOnTheFormAndTheSiteFolderWithoutBoundVariables() {
        String query = DraftStore.countQuery("skylantern-forms", "836bafa7-2433-473e-8d54-4f1d9617054e", CUTOFF);
        assertEquals("SELECT [jcr:uuid] FROM [fmdbdr:draft] WHERE ISDESCENDANTNODE('/sites/skylantern-forms/formidable-drafts')"
                + " AND [formId] = '836bafa7-2433-473e-8d54-4f1d9617054e' AND [savedAt] >= CAST('2026-01-02T03:04:05.000Z' AS DATE)", query);
        assertFalse(query.contains("$"), "the live workspace refuses bound variables");
    }

    @Test
    void aQuoteInAValueCannotLeaveItsLiteral() {
        assertTrue(DraftStore.countQuery("site", "x' OR [formId] <> '", CUTOFF).contains("= 'x'' OR [formId] <> '''"));
    }

    @Test
    void aSiteKeyCannotCarryAQueryOrAPath() {
        assertThrows(IllegalArgumentException.class, () -> DraftStore.countQuery("a') OR (1=1", "x", CUTOFF));
        assertThrows(IllegalArgumentException.class, () -> DraftStore.countQuery("../other", "x", CUTOFF));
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

    /** A session whose save fails as another cluster node's delete makes it fail; records the calls. */
    private static final class Session {
        final java.util.List<String> calls = new java.util.ArrayList<>();
        final java.util.Set<String> existing;
        final boolean failSave;

        Session(java.util.Set<String> existing, boolean failSave) {
            this.existing = existing;
            this.failSave = failSave;
        }

        javax.jcr.Session proxy() {
            return (javax.jcr.Session) java.lang.reflect.Proxy.newProxyInstance(
                    javax.jcr.Session.class.getClassLoader(),
                    new Class<?>[]{javax.jcr.Session.class}, (proxy, method, args) -> {
                        calls.add(method.getName());
                        switch (method.getName()) {
                            case "nodeExists":
                                return existing.contains((String) args[0]);
                            case "getNode":
                                return java.lang.reflect.Proxy.newProxyInstance(
                                        javax.jcr.Node.class.getClassLoader(),
                                        new Class<?>[]{javax.jcr.Node.class}, (n, m, a) -> null);
                            case "save":
                                if (failSave) {
                                    throw new javax.jcr.InvalidItemStateException("deleted by another node");
                                }
                                return null;
                            default:
                                return null;
                        }
                    });
        }
    }

    @Test
    void aBatchAnotherNodeDeletedFromUnderUsIsDroppedAndTheSessionRefreshed() throws Exception {
        Session session = new Session(java.util.Set.of("/a", "/b"), true);
        assertEquals(0, DraftStore.purgeBatch(session.proxy(), java.util.List.of("/a", "/b")));
        assertTrue(session.calls.contains("refresh"));
    }

    @Test
    void aBatchThatSavesCountsItsDeletes() throws Exception {
        Session session = new Session(java.util.Set.of("/a"), false);
        assertEquals(1, DraftStore.purgeBatch(session.proxy(), java.util.List.of("/a", "/gone")));
        assertFalse(session.calls.contains("refresh"));
    }
}
