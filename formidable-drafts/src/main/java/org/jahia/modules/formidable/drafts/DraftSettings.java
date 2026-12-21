package org.jahia.modules.formidable.drafts;

/**
 * The module's settings as one immutable snapshot, every value inside its range. Built from the configuration by
 * {@link #from(DraftsConfig)}; the services keep it in one atomic reference and read it once per call, so a change of
 * the {@code .cfg} is seen whole or not at all.
 *
 * @param retentionDays            days a draft is kept, from its last save
 * @param cleanupIntervalMinutes   minutes between two cleanups
 * @param maxDraftBytes            largest draft, in bytes of JSON
 * @param maxValueLength           longest single answer, in characters
 * @param maxFields                most answers in one draft
 * @param maxDraftsPerForm         most drafts one form keeps at once
 * @param savesPerMinute           saves per client address and minute; 0 switches the endpoint off
 * @param loadsPerMinute           loads per client address and minute
 * @param newGuestDraftsPerHour    new guest drafts per client address and hour
 * @param emailsPerHourPerIp       resume-link e-mails per client address and hour
 * @param emailsPerHourPerSession  resume-link e-mails per browser session and hour; 0 switches the e-mail off
 * @param emailsPerDayPerRecipient resume-link e-mails per recipient address and day
 * @param resumeLinkOrigin         the operator's origins for the e-mailed link, validated and joined by commas ({@link ResumeLink#originFor}); empty switches the e-mail off
 * @param maxDraftFiles            most attachments a signed-in visitor's draft keeps; 0 keeps none
 * @param maxFileBytes             largest attachment a draft keeps, in bytes
 */
public record DraftSettings(int retentionDays, int cleanupIntervalMinutes, int maxDraftBytes, int maxValueLength,
                            int maxFields, int maxDraftsPerForm, int savesPerMinute, int loadsPerMinute,
                            int newGuestDraftsPerHour, int emailsPerHourPerIp, int emailsPerHourPerSession,
                            int emailsPerDayPerRecipient, String resumeLinkOrigin, int maxDraftFiles, int maxFileBytes) {

    /** @return whether the resume link may be e-mailed: an origin is configured and the e-mail budgets are not zero */
    public boolean emailEnabled() {
        return !resumeLinkOrigin.isEmpty() && emailsPerHourPerSession > 0 && emailsPerHourPerIp > 0 && emailsPerDayPerRecipient > 0;
    }

    /** @return whether a signed-in visitor's draft keeps the attachments */
    public boolean filesEnabled() {
        return maxDraftFiles > 0;
    }


    static final int DEFAULT_RETENTION_DAYS = 30;
    static final int DEFAULT_CLEANUP_MINUTES = 360;
    static final int DEFAULT_MAX_BYTES = 65536;
    static final int DEFAULT_MAX_VALUE_LENGTH = 10000;
    static final int DEFAULT_MAX_FIELDS = 300;
    static final int DEFAULT_MAX_DRAFTS_PER_FORM = 5000;
    static final int DEFAULT_SAVES_PER_MINUTE = 30;
    static final int DEFAULT_LOADS_PER_MINUTE = 60;
    static final int DEFAULT_NEW_GUEST_PER_HOUR = 20;
    static final int DEFAULT_EMAILS_PER_IP = 5;
    static final int DEFAULT_EMAILS_PER_SESSION = 3;
    static final int DEFAULT_EMAILS_PER_RECIPIENT = 3;
    static final int DEFAULT_MAX_DRAFT_FILES = 10;
    static final int DEFAULT_MAX_FILE_BYTES = 10485760;

    /** The built-in defaults, the settings before the configuration arrives. */
    public static final DraftSettings DEFAULTS = new DraftSettings(DEFAULT_RETENTION_DAYS, DEFAULT_CLEANUP_MINUTES,
            DEFAULT_MAX_BYTES, DEFAULT_MAX_VALUE_LENGTH, DEFAULT_MAX_FIELDS, DEFAULT_MAX_DRAFTS_PER_FORM,
            DEFAULT_SAVES_PER_MINUTE, DEFAULT_LOADS_PER_MINUTE, DEFAULT_NEW_GUEST_PER_HOUR, DEFAULT_EMAILS_PER_IP,
            DEFAULT_EMAILS_PER_SESSION, DEFAULT_EMAILS_PER_RECIPIENT, "", DEFAULT_MAX_DRAFT_FILES, DEFAULT_MAX_FILE_BYTES);

    /**
     * @param config the typed configuration
     * @return the settings, each value moved to the nearest bound of its range
     */
    public static DraftSettings from(DraftsConfig config) {
        return new DraftSettings(
                clamp(config.retentionDays(), 1, 365),
                clamp(config.cleanupIntervalMinutes(), 1, 10080),
                clamp(config.maxDraftBytes(), 1024, 1048576),
                clamp(config.maxValueLength(), 1, 100000),
                clamp(config.maxFields(), 1, 1000),
                clamp(config.maxDraftsPerForm(), 1, 1000000),
                clamp(config.savesPerMinute(), 0, 100000),
                clamp(config.loadsPerMinute(), 0, 100000),
                clamp(config.newGuestDraftsPerHour(), 0, 100000),
                clamp(config.emailsPerHourPerIp(), 0, 100000),
                clamp(config.emailsPerHourPerSession(), 0, 100000),
                clamp(config.emailsPerDayPerRecipient(), 0, 100000),
                String.join(",", ResumeLink.configuredOrigins(config.resumeLinkOrigin())),
                clamp(config.maxDraftFiles(), 0, 50),
                clamp(config.maxFileBytes(), 1024, 104857600));
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
