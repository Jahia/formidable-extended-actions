package org.jahia.modules.formidable.offline;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OfflineSettingsTest {

    private static OfflineConfig config(Map<String, Object> values) {
        return (OfflineConfig) Proxy.newProxyInstance(OfflineConfig.class.getClassLoader(), new Class<?>[]{OfflineConfig.class},
                (proxy, method, args) -> values.containsKey(method.getName()) ? values.get(method.getName()) : method.getDefaultValue());
    }

    @Test
    void anEmptyConfigurationGivesTheDocumentedDefaults() {
        assertEquals(OfflineSettings.DEFAULTS, OfflineSettings.from(config(Map.of())));
        assertEquals(14, OfflineSettings.DEFAULTS.retentionDays());
        assertEquals(20, OfflineSettings.DEFAULTS.maxQueuedAnswers());
        assertEquals(50, OfflineSettings.DEFAULTS.maxAnswerMegabytes());
        assertEquals(50, OfflineSettings.DEFAULTS.maxCacheMegabytes());
        assertEquals(60, OfflineSettings.DEFAULTS.requestsPerMinute());
        assertEquals("/cms/login", OfflineSettings.DEFAULTS.loginPath());
        assertEquals("/cms/logout", OfflineSettings.DEFAULTS.logoutPath());
    }

    @Test
    void theSessionPathsAreKeptWhenPlainAndFallBackToTheDefaultsOtherwise() {
        OfflineSettings custom = OfflineSettings.from(config(Map.of("loginPath", "/portal/sign-in", "logoutPath", "/portal/sign-out")));
        assertEquals("/portal/sign-in", custom.loginPath());
        assertEquals("/portal/sign-out", custom.logoutPath());
        for (String bad : new String[]{"", "/", "login", "//evil.example/x", "https://evil.example/x", "/a b", "/a?x=1", "/a\"><script>",
                "/a//b", "/trailing/", "/" + "a".repeat(250)}) {
            assertEquals("/cms/login", OfflineSettings.path(bad, "/cms/login"), bad);
        }
        assertEquals("/cms/logout", OfflineSettings.path(null, "/cms/logout"));
    }

    @Test
    void aValueOutsideItsRangeMovesToTheNearestBound() {
        OfflineSettings low = OfflineSettings.from(config(Map.of("retentionDays", -5, "maxQueuedAnswers", 0, "maxAnswerMegabytes", 0,
                "maxCacheMegabytes", 0, "requestsPerMinute", -1)));
        assertEquals(1, low.retentionDays());
        assertEquals(1, low.maxQueuedAnswers());
        assertEquals(1, low.maxAnswerMegabytes());
        assertEquals(1, low.maxCacheMegabytes());
        assertEquals(0, low.requestsPerMinute());
        OfflineSettings high = OfflineSettings.from(config(Map.of("retentionDays", 100000, "maxQueuedAnswers", 100000,
                "maxAnswerMegabytes", 100000, "maxCacheMegabytes", 100000, "requestsPerMinute", 100000000)));
        assertEquals(365, high.retentionDays());
        assertEquals(100, high.maxQueuedAnswers());
        assertEquals(500, high.maxAnswerMegabytes());
        assertEquals(500, high.maxCacheMegabytes());
        assertEquals(100000, high.requestsPerMinute());
    }
}
