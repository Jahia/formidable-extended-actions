package org.jahia.modules.formidable.offline;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.metatype.annotations.Designate;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The module's settings and the rate limit of its endpoint, shared by the filter and the servlet. The settings are one
 * immutable {@link OfflineSettings} replaced whole when the {@code .cfg} changes. Holds no per-request state beyond the
 * limiter's counters.
 *
 * <p>Thread-safe: the snapshot is an atomic reference, the limiter synchronises itself.</p>
 */
@Component(service = OfflineService.class, configurationPid = OfflineConfig.PID, immediate = true)
@Designate(ocd = OfflineConfig.class)
public class OfflineService {

    private final AtomicReference<OfflineSettings> settings = new AtomicReference<>(OfflineSettings.DEFAULTS);
    private final RateLimiter calls;

    /** The service as DS creates it, on the system clock. */
    public OfflineService() {
        this(Clock.systemUTC());
    }

    OfflineService(Clock clock) {
        calls = new RateLimiter(clock, Duration.ofMinutes(1));
    }

    /**
     * Reads the configuration, on activation and on every change of the {@code .cfg}.
     *
     * @param config the typed configuration
     */
    @Activate
    @Modified
    public void apply(OfflineConfig config) {
        settings.set(OfflineSettings.from(config));
    }

    /** @return the current settings, to read once per call */
    public OfflineSettings settings() {
        return settings.get();
    }

    /**
     * @param address the client address
     * @return whether this call is within the per-minute budget
     */
    public boolean allowCall(String address) {
        return calls.allow(ClientAddress.key(address), settings.get().requestsPerMinute());
    }
}
