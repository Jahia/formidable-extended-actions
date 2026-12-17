package org.jahia.modules.formidable.drafts;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DraftSettingsTest {

    /** A configuration answering the given values and the annotation defaults for the rest. */
    private static DraftsConfig config(Map<String, Object> values) {
        return (DraftsConfig) Proxy.newProxyInstance(DraftsConfig.class.getClassLoader(), new Class<?>[]{DraftsConfig.class},
                (proxy, method, args) -> {
                    if (values.containsKey(method.getName())) {
                        return values.get(method.getName());
                    }
                    return method.getDefaultValue();
                });
    }

    @Test
    void theDefaultsAreTheDocumentedOnes() {
        DraftSettings settings = DraftSettings.from(config(Map.of()));
        assertEquals(DraftSettings.DEFAULTS, settings);
        assertEquals(30, settings.retentionDays());
        assertEquals(65536, settings.maxDraftBytes());
    }

    @Test
    void aValueOutsideItsRangeMovesToTheNearestBound() {
        DraftSettings settings = DraftSettings.from(config(Map.of("retentionDays", 0, "maxDraftBytes", 10, "maxFields", 99999,
                "savesPerMinute", -5, "cleanupIntervalMinutes", 99999999)));
        assertEquals(1, settings.retentionDays());
        assertEquals(1024, settings.maxDraftBytes());
        assertEquals(1000, settings.maxFields());
        assertEquals(0, settings.savesPerMinute());
        assertEquals(10080, settings.cleanupIntervalMinutes());
    }

    @Test
    void theRetentionIsWhatTheConfigurationSays() {
        assertEquals(7, DraftSettings.from(config(Map.of("retentionDays", 7))).retentionDays());
        assertEquals(365, DraftSettings.from(config(Map.of("retentionDays", 400))).retentionDays());
    }

    @Test
    void theResumeLinkOriginIsEmptyByDefaultAndTheEmailIsOff() {
        DraftSettings settings = DraftSettings.from(config(Map.of()));
        assertEquals("", settings.resumeLinkOrigin());
        assertFalse(settings.emailEnabled());
    }

    @Test
    void aValidOriginSwitchesTheEmailOn() {
        DraftSettings settings = DraftSettings.from(config(Map.of("resumeLinkOrigin", "https://Site.example/")));
        assertEquals("https://site.example", settings.resumeLinkOrigin());
        assertTrue(settings.emailEnabled());
    }

    @Test
    void anInvalidOriginIsDroppedNotRepaired() {
        for (String bad : new String[]{"site.example", "https://site.example/path", "javascript:alert(1)", "https://u@site.example"}) {
            assertEquals("", DraftSettings.from(config(Map.of("resumeLinkOrigin", bad))).resumeLinkOrigin(), bad);
        }
    }

    @Test
    void aZeroEmailBudgetSwitchesTheEmailOffWhateverTheOrigin() {
        assertFalse(DraftSettings.from(config(Map.of("resumeLinkOrigin", "https://site.example", "emailsPerHourPerSession", 0))).emailEnabled());
    }
}
