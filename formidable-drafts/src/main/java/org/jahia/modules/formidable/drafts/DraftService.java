package org.jahia.modules.formidable.drafts;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.metatype.annotations.Designate;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The module's settings and its rate limits, shared by the draft endpoint and the cleanup. The settings are one
 * immutable {@link DraftSettings} replaced whole when the {@code .cfg} changes; each limiter counts per key in a
 * fixed window ({@link RateLimiter}). Holds no per-request state beyond those counters.
 *
 * <p>Thread-safe: the snapshot is an atomic reference, the limiters synchronise themselves.</p>
 */
@Component(service = DraftService.class, configurationPid = DraftsConfig.PID, immediate = true)
@Designate(ocd = DraftsConfig.class)
public class DraftService {

    private final AtomicReference<DraftSettings> settings = new AtomicReference<>(DraftSettings.DEFAULTS);
    private final RateLimiter saves;
    private final RateLimiter loads;
    private final RateLimiter newGuestDrafts;
    private final RateLimiter emailsByIp;
    private final RateLimiter emailsBySession;
    private final RateLimiter emailsByRecipient;

    /** The service as DS creates it, on the system clock. */
    public DraftService() {
        this(Clock.systemUTC());
    }

    DraftService(Clock clock) {
        saves = new RateLimiter(clock, Duration.ofMinutes(1));
        loads = new RateLimiter(clock, Duration.ofMinutes(1));
        newGuestDrafts = new RateLimiter(clock, Duration.ofHours(1));
        emailsByIp = new RateLimiter(clock, Duration.ofHours(1));
        emailsBySession = new RateLimiter(clock, Duration.ofHours(1));
        emailsByRecipient = new RateLimiter(clock, Duration.ofDays(1));
    }

    /**
     * Reads the configuration, on activation and on every change of the {@code .cfg}.
     *
     * @param config the typed configuration
     */
    @Activate
    @Modified
    public void apply(DraftsConfig config) {
        settings.set(DraftSettings.from(config));
    }

    /** @return the current settings, to read once per call */
    public DraftSettings settings() {
        return settings.get();
    }

    /**
     * @param address the client address
     * @return whether this save is within the per-minute budget
     */
    public boolean allowSave(String address) {
        return saves.allow(ClientAddress.key(address), settings.get().savesPerMinute());
    }

    /**
     * @param address the client address
     * @return whether this load is within the per-minute budget
     */
    public boolean allowLoad(String address) {
        return loads.allow(ClientAddress.key(address), settings.get().loadsPerMinute());
    }

    /**
     * @param address the client address
     * @return whether this new guest draft is within the per-hour budget
     */
    public boolean allowNewGuestDraft(String address) {
        return newGuestDrafts.allow(ClientAddress.key(address), settings.get().newGuestDraftsPerHour());
    }

    /**
     * Counts one resume-link e-mail against the three budgets in turn (address, session, recipient); the event is allowed
     * only when none is spent. A budget is counted only when the ones before it passed, so a refused sender never uses
     * up the recipient's allowance; those that passed are not given back (a refused request still costs the sender).
     *
     * @param address        the client address
     * @param sessionHash    a hash of the browser session id
     * @param recipientHash  a hash of the normalised recipient address
     * @return whether the e-mail may be sent
     */
    public boolean allowEmail(String address, String sessionHash, String recipientHash) {
        DraftSettings current = settings.get();
        // the recipient's budget is spent only by a request that got past the sender's two: a sender over budget must
        // not use up a victim's mailbox allowance
        return emailsByIp.allow(ClientAddress.key(address), current.emailsPerHourPerIp())
                && emailsBySession.allow(sessionHash, current.emailsPerHourPerSession())
                && emailsByRecipient.allow(recipientHash, current.emailsPerDayPerRecipient());
    }
}
