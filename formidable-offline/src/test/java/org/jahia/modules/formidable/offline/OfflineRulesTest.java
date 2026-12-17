package org.jahia.modules.formidable.offline;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OfflineRulesTest {

    @Test
    void aSignedInOnlyFormWithoutCaptchaCanBeOffline() {
        assertTrue(OfflineRules.verdict(false, true).isOk());
        assertEquals("ok", OfflineRules.verdict(false, true).code());
    }

    @Test
    void aFormWithACaptchaNeverCanBe() {
        assertFalse(OfflineRules.verdict(true, true).isOk());
        assertEquals("captcha", OfflineRules.verdict(true, true).code());
    }

    @Test
    void aFormThatAcceptsGuestsNeverCanBe() {
        assertFalse(OfflineRules.verdict(false, false).isOk());
        assertEquals("guests", OfflineRules.verdict(false, false).code());
    }

    @Test
    void theCaptchaIsReportedFirstWhenBothApply() {
        assertEquals("captcha", OfflineRules.verdict(true, false).code());
    }
}
