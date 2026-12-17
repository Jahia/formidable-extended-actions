package org.jahia.modules.formidable.offline;

/**
 * The module's settings as one immutable snapshot, every value inside its range. Built from the configuration by
 * {@link #from(OfflineConfig)}; the services keep it in one atomic reference and read it once per call, so a change of
 * the {@code .cfg} is seen whole or not at all.
 *
 * @param retentionDays      days answers and cached pages stay on a device
 * @param maxQueuedAnswers   most answers waiting per form, person and device
 * @param maxAnswerMegabytes largest single answer on a device, files included
 * @param maxCacheMegabytes  most megabytes of cached pages per person and device
 * @param requestsPerMinute  endpoint calls per client address and minute; 0 switches the endpoint off
 * @param loginPath          the path of the sign-in page under the web context, never cached and linked from a waiting answer
 * @param logoutPath         the path of the sign-out address under the web context: a click on a link to it purges the device
 */
public record OfflineSettings(int retentionDays, int maxQueuedAnswers, int maxAnswerMegabytes, int maxCacheMegabytes,
                              int requestsPerMinute, String loginPath, String logoutPath) {

    static final int DEFAULT_RETENTION_DAYS = 14;
    static final int DEFAULT_MAX_QUEUED = 20;
    static final int DEFAULT_MAX_ANSWER_MB = 50;
    static final int DEFAULT_MAX_CACHE_MB = 50;
    static final int DEFAULT_REQUESTS_PER_MINUTE = 60;
    static final String DEFAULT_LOGIN_PATH = "/cms/login";
    static final String DEFAULT_LOGOUT_PATH = "/cms/logout";

    /** The built-in defaults, the settings before the configuration arrives. */
    public static final OfflineSettings DEFAULTS = new OfflineSettings(DEFAULT_RETENTION_DAYS, DEFAULT_MAX_QUEUED,
            DEFAULT_MAX_ANSWER_MB, DEFAULT_MAX_CACHE_MB, DEFAULT_REQUESTS_PER_MINUTE, DEFAULT_LOGIN_PATH, DEFAULT_LOGOUT_PATH);

    /**
     * @param config the typed configuration
     * @return the settings, each value moved to the nearest bound of its range
     */
    public static OfflineSettings from(OfflineConfig config) {
        return new OfflineSettings(
                clamp(config.retentionDays(), 1, 365),
                clamp(config.maxQueuedAnswers(), 1, 100),
                clamp(config.maxAnswerMegabytes(), 1, 500),
                clamp(config.maxCacheMegabytes(), 1, 500),
                clamp(config.requestsPerMinute(), 0, 100000),
                path(config.loginPath(), DEFAULT_LOGIN_PATH),
                path(config.logoutPath(), DEFAULT_LOGOUT_PATH));
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * A path of plain segments that starts with one slash ({@code /cms/login}); anything else (empty, a full address, a
     * double slash, a space, a control character, a query) falls back to the default: the value ends up in a page and in
     * a worker's list of addresses never to keep, and must not be able to carry markup or another site.
     */
    static String path(String value, String fallback) {
        if (value == null || value.length() < 2 || value.charAt(0) != '/' || value.length() > 200) {
            return fallback;
        }
        char previous = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean plain = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || "._~-".indexOf(c) > -1;
            if (c == '/' ? previous == '/' : !plain) {
                return fallback;
            }
            previous = c;
        }
        return value.endsWith("/") ? fallback : value;
    }
}
