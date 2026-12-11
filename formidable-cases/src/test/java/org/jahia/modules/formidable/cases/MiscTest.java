package org.jahia.modules.formidable.cases;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The small pure classes: reference, actor, links, status, settings, texts. */
class MiscTest {

    @Test
    void aReferenceIsReadStrictly() {
        assertEquals(Optional.of("SR-2026-000012"), CaseRef.parse(" SR-2026-000012 "));
        for (String bad : new String[]{null, "", "sr-2026-000012", "SR-26-000012", "SR-2026-12", "SR-2026-000012/../x",
                "../SR-2026-000012", "TOOLONGPREFIX-2026-000012", "SR-2026-0000012345678"}) {
            assertTrue(CaseRef.parse(bad).isEmpty(), String.valueOf(bad));
        }
        assertEquals("2026", CaseRef.yearOf("SR-2026-000012"));
        assertEquals("SR-2026-000007", CaseRef.format("SR", 2026, 7));
        assertThrows(IllegalArgumentException.class, () -> CaseRef.format("sr", 2026, 7));
        assertThrows(IllegalArgumentException.class, () -> CaseRef.yearOf("nope"));
        assertTrue(CaseRef.validPrefix("CASE"));
        assertFalse(CaseRef.validPrefix("CASE1"));
    }

    @Test
    void anActorIsMemberOfGlobalAndSiteGroupsOnly() {
        Actor actor = new Actor("u", Set.of("/groups/managers", "/sites/shop/groups/ops", "/sites/other/groups/ops2"));
        assertTrue(actor.isMember("shop", "managers"));
        assertTrue(actor.isMember("shop", "ops"));
        assertFalse(actor.isMember("shop", "ops2"), "a group of another site is not the site's");
        assertFalse(actor.isMember("shop", ""));
        assertEquals(Set.of("managers", "ops"), actor.groupNames("shop"));
        assertFalse(new Actor(null, Set.of("/groups/managers")).isMember("shop", "managers"), "a guest is nobody");
        assertFalse(new Actor("guest", Set.of("/groups/managers")).signedIn());
    }

    @Test
    void theLinkOriginIsOnlyAPlainOrigin() {
        assertEquals(Optional.of("https://www.example.com"), Links.configuredOrigin("https://WWW.example.com/"));
        assertEquals(Optional.of("http://localhost:8090"), Links.configuredOrigin("http://localhost:8090"));
        for (String bad : new String[]{null, "", "  ", "ftp://x.com", "https://x.com/path", "https://u@x.com", "https://x.com?a=b",
                "javascript:alert(1)", "//x.com", "https://x.com#f"}) {
            assertTrue(Links.configuredOrigin(bad).isEmpty(), String.valueOf(bad));
        }
        assertEquals(Optional.of("/en/sites/shop/home/step2.html"), Links.pathOf("/en/sites/shop/home/step2.html"));
        for (String bad : new String[]{null, "", "//evil.com/x", "http://evil.com", "/a\\b", "/a?b=c", "/a#b", "/a b", "/a<b", "/a\"b", "/a'b"}) {
            assertTrue(Links.pathOf(bad).isEmpty(), String.valueOf(bad));
        }
        assertEquals("https://x.com/p.html?case=SR-2026-000001", Links.caseLink("https://x.com", "/p.html", "SR-2026-000001"));
    }

    @Test
    void statusCodesRoundTrip() {
        for (CaseStatus status : CaseStatus.values()) {
            assertEquals(Optional.of(status), CaseStatus.fromCode(status.code()));
        }
        assertTrue(CaseStatus.fromCode("nope").isEmpty());
        assertFalse(CaseStatus.IN_PROGRESS.terminal());
        assertFalse(CaseStatus.WAITING_APPROVAL.terminal());
        assertTrue(CaseStatus.APPROVED.terminal() && CaseStatus.REJECTED.terminal() && CaseStatus.COMPLETED.terminal());
    }

    @Test
    void settingsAreMovedIntoTheirRange() {
        CasesConfig wild = new CasesConfig() {
            @Override public Class<? extends java.lang.annotation.Annotation> annotationType() { return CasesConfig.class; }
            @Override public String linkOrigin() { return "https://www.example.com/not-an-origin"; }
            @Override public int maxMailRecipients() { return 100000; }
            @Override public int casesPerUserPerHour() { return -4; }
            @Override public int maxValueLength() { return 0; }
            @Override public int maxFields() { return 99999; }
        };
        CasesSettings settings = CasesSettings.from(wild);
        assertEquals("", settings.linkOrigin(), "an origin with a path counts as empty");
        assertEquals(500, settings.maxMailRecipients());
        assertEquals(0, settings.casesPerUserPerHour());
        assertEquals(1, settings.maxValueLength());
        assertEquals(1000, settings.maxFields());
        assertEquals("", CasesSettings.DEFAULTS.linkOrigin(), "no link by default");
    }

    @Test
    void textsFallBackToEnglishAndFillPlaceholders() {
        assertEquals("Approved", Texts.of(java.util.Locale.GERMAN, "status.approved"), "a language with no file gets English");
        assertEquals("Approuvé", Texts.of(java.util.Locale.FRENCH, "status.approved"));
        assertEquals("", Texts.of(null, "no.such.key"));
        assertEquals("a-b", Texts.fill("{x}-{y}", Map.of("x", "a", "y", "b")));
        assertEquals("a  b c", Texts.oneLine("a\r\nb\tc"));
        assertEquals(Optional.of("SR-2026-000012"), CaseRef.parse("SR-2026-000012\n"), "a trailing line break is trimmed, never kept");
        assertEquals("", Texts.oneLine(null));
    }

    @Test
    void anAddressIsReadNarrowly() {
        assertEquals(Optional.of("boss@example.com"), EmailAddress.parse("boss@example.com"));
        assertTrue(EmailAddress.parse("a@b.com\r\nBcc: x@y.com").isEmpty());
        assertTrue(EmailAddress.parse("a@b.com, c@d.com").isEmpty());
        assertNotNull(JcrCaseRepository.valuesToJson(Map.of("a", List.of("1"))));
    }

    @Test
    void storedAnswersRoundTripThroughJson() {
        Map<String, List<String>> values = new java.util.LinkedHashMap<>();
        values.put("name", List.of("Ana \"the\" Silva"));
        values.put("choices", List.of("a", "b"));
        String json = JcrCaseRepository.valuesToJson(values).toString();
        assertEquals(values, JcrCaseRepository.valuesFromJson(json));
        assertTrue(JcrCaseRepository.valuesFromJson("not json").isEmpty());
        assertTrue(JcrCaseRepository.valuesFromJson(null).isEmpty());
        assertEquals("it''s", JcrCaseRepository.literal("it's"));
        assertEquals("step-3", JcrCaseRepository.stepName(3));
    }

    @Test
    void aStepConfigurationIsJudgedOnItsOwn() {
        assertNull(new StepConfig("loan", "LN", 1, "", "g", "", false, false, false, false, "", "").problem());
        assertNotNull(new StepConfig("Loan", "LN", 1, "", "", "", false, false, false, false, "", "").problem());
        assertNotNull(new StepConfig("loan", "ln", 1, "", "", "", false, false, false, false, "", "").problem());
        assertNotNull(new StepConfig("loan", "LN", 2, "g", "", "", false, false, false, true, "", "").problem(),
                "an approval needs a decision field");
        assertNotNull(new StepConfig("loan", "LN", 1, "", "", "", false, false, false, true, "d", "").problem(),
                "step 1 cannot be an approval");
        assertNotNull(new StepConfig("loan", "LN", 2, "a/b", "", "", false, false, false, false, "", "").problem());
        assertNotNull(new StepConfig("loan", "LN", 0, "g", "", "", false, false, false, false, "", "").problem());
    }
}
