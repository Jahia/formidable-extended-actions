package org.jahia.modules.formidable.offline;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OfflineServiceTest {

    private static OfflineConfig config(int requestsPerMinute) {
        return (OfflineConfig) Proxy.newProxyInstance(OfflineConfig.class.getClassLoader(), new Class<?>[]{OfflineConfig.class},
                (proxy, method, args) -> Map.of("requestsPerMinute", requestsPerMinute).containsKey(method.getName())
                        ? requestsPerMinute : method.getDefaultValue());
    }

    @Test
    void theSettingsAreTheDefaultsBeforeTheConfigurationArrives() {
        assertEquals(OfflineSettings.DEFAULTS, new OfflineService(Clock.systemUTC()).settings());
    }

    @Test
    void allowsTheBudgetThenRefusesPerAddress() {
        OfflineService service = new OfflineService(Clock.systemUTC());
        service.apply(config(2));
        assertTrue(service.allowCall("203.0.113.7"));
        assertTrue(service.allowCall("203.0.113.7"));
        assertFalse(service.allowCall("203.0.113.7"));
        assertTrue(service.allowCall("203.0.113.8"));
    }

    @Test
    void aBudgetOfZeroSwitchesTheEndpointOff() {
        OfflineService service = new OfflineService(Clock.systemUTC());
        service.apply(config(0));
        assertFalse(service.allowCall("203.0.113.7"));
        assertEquals(0, service.settings().requestsPerMinute());
    }
}
