package org.jahia.modules.formidable.cases;

/**
 * The module's settings as one immutable snapshot, every value inside its range, built from the configuration by
 * {@link #from(CasesConfig)}.
 *
 * @param linkOrigin        the operator's origin for the links of the e-mails, validated; empty means no link
 * @param maxMailRecipients most recipients of the e-mail of one step
 * @param casesPerUserPerHour most cases one user may start per hour; 0 refuses every new case
 * @param maxValueLength    longest single answer kept on a step, in characters
 * @param maxFields         most answers kept on one step
 */
public record CasesSettings(String linkOrigin, int maxMailRecipients, int casesPerUserPerHour, int maxValueLength,
                            int maxFields) {

    static final int DEFAULT_MAX_RECIPIENTS = 50;
    static final int DEFAULT_CASES_PER_HOUR = 20;
    static final int DEFAULT_MAX_VALUE_LENGTH = 10000;
    static final int DEFAULT_MAX_FIELDS = 300;

    /** The built-in defaults, the settings before the configuration arrives. */
    public static final CasesSettings DEFAULTS = new CasesSettings("", DEFAULT_MAX_RECIPIENTS, DEFAULT_CASES_PER_HOUR,
            DEFAULT_MAX_VALUE_LENGTH, DEFAULT_MAX_FIELDS);

    /**
     * @param config the typed configuration
     * @return the settings, each value moved to the nearest bound of its range
     */
    public static CasesSettings from(CasesConfig config) {
        return new CasesSettings(
                Links.configuredOrigin(config.linkOrigin()).orElse(""),
                clamp(config.maxMailRecipients(), 1, 500),
                clamp(config.casesPerUserPerHour(), 0, 1000),
                clamp(config.maxValueLength(), 1, 100000),
                clamp(config.maxFields(), 1, 1000));
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
