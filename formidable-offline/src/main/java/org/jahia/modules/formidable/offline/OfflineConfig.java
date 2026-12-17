package org.jahia.modules.formidable.offline;

import org.osgi.service.metatype.annotations.AttributeDefinition;
import org.osgi.service.metatype.annotations.ObjectClassDefinition;

/** The settings of {@code org.jahia.modules.formidable.offline.cfg}; the ranges are applied by {@link OfflineSettings#from}. */
@ObjectClassDefinition(name = "Formidable Offline", description = "Retention, size and rate limits of the offline forms")
public @interface OfflineConfig {

    String PID = "org.jahia.modules.formidable.offline";

    @AttributeDefinition(description = "Days the answers and the cached pages stay on a device, from the moment they were stored. 1 to 365.")
    int retentionDays() default OfflineSettings.DEFAULT_RETENTION_DAYS;

    @AttributeDefinition(description = "Most answers one person may keep waiting for one form on one device. 1 to 100.")
    int maxQueuedAnswers() default OfflineSettings.DEFAULT_MAX_QUEUED;

    @AttributeDefinition(description = "Largest answer kept on a device, files included, in megabytes. 1 to 500.")
    int maxAnswerMegabytes() default OfflineSettings.DEFAULT_MAX_ANSWER_MB;

    @AttributeDefinition(description = "Most megabytes of cached pages and assets per person on a device. 1 to 500.")
    int maxCacheMegabytes() default OfflineSettings.DEFAULT_MAX_CACHE_MB;

    @AttributeDefinition(description = "Calls to the module endpoint per client address and minute; 0 switches the endpoint off.")
    int requestsPerMinute() default OfflineSettings.DEFAULT_REQUESTS_PER_MINUTE;

    @AttributeDefinition(description = "Path of the sign-in page under the web context: never cached, linked from an answer waiting for a session.")
    String loginPath() default OfflineSettings.DEFAULT_LOGIN_PATH;

    @AttributeDefinition(description = "Path of the sign-out address under the web context: a click on a link to it on the form's page purges the device.")
    String logoutPath() default OfflineSettings.DEFAULT_LOGOUT_PATH;
}
