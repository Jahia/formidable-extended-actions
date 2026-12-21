package org.jahia.modules.formidable.drafts;

import org.osgi.service.metatype.annotations.AttributeDefinition;
import org.osgi.service.metatype.annotations.ObjectClassDefinition;

/** The settings of {@code org.jahia.modules.formidable.drafts.cfg}; the ranges are applied by {@link DraftSettings#from}. */
@ObjectClassDefinition(name = "Formidable Drafts", description = "Retention, size and rate limits of the form drafts")
public @interface DraftsConfig {

    String PID = "org.jahia.modules.formidable.drafts";

    @AttributeDefinition(description = "Days a server draft is kept from its last save. 1 to 365.")
    int retentionDays() default DraftSettings.DEFAULT_RETENTION_DAYS;

    @AttributeDefinition(description = "Minutes between two cleanups. 1 to 10080.")
    int cleanupIntervalMinutes() default DraftSettings.DEFAULT_CLEANUP_MINUTES;

    @AttributeDefinition(description = "Largest draft, in bytes of JSON. 1024 to 1048576.")
    int maxDraftBytes() default DraftSettings.DEFAULT_MAX_BYTES;

    @AttributeDefinition(description = "Longest single answer, in characters. 1 to 100000.")
    int maxValueLength() default DraftSettings.DEFAULT_MAX_VALUE_LENGTH;

    @AttributeDefinition(description = "Most answers in one draft. 1 to 1000.")
    int maxFields() default DraftSettings.DEFAULT_MAX_FIELDS;

    @AttributeDefinition(description = "Most drafts one form keeps at once. 1 to 1000000.")
    int maxDraftsPerForm() default DraftSettings.DEFAULT_MAX_DRAFTS_PER_FORM;

    @AttributeDefinition(description = "Saves per client address and minute; 0 switches the endpoint off.")
    int savesPerMinute() default DraftSettings.DEFAULT_SAVES_PER_MINUTE;

    @AttributeDefinition(description = "Loads per client address and minute.")
    int loadsPerMinute() default DraftSettings.DEFAULT_LOADS_PER_MINUTE;

    @AttributeDefinition(description = "New guest drafts per client address and hour.")
    int newGuestDraftsPerHour() default DraftSettings.DEFAULT_NEW_GUEST_PER_HOUR;

    @AttributeDefinition(description = "E-mails of a resume link per client address and hour.")
    int emailsPerHourPerIp() default DraftSettings.DEFAULT_EMAILS_PER_IP;

    @AttributeDefinition(description = "E-mails of a resume link per browser session and hour; 0 switches the e-mail off.")
    int emailsPerHourPerSession() default DraftSettings.DEFAULT_EMAILS_PER_SESSION;

    @AttributeDefinition(description = "E-mails of a resume link per recipient address and day.")
    int emailsPerDayPerRecipient() default DraftSettings.DEFAULT_EMAILS_PER_RECIPIENT;

    @AttributeDefinition(description = "The origin (scheme://host[:port], no path) the e-mailed resume link is built on, e.g. the public address of the site; several, separated by commas, when the module is enabled on sites with different hosts (the one whose host is the request's server name is used). Empty (the default) switches the e-mail of the link off: the link is never built from the request.")
    String resumeLinkOrigin() default "";

    @AttributeDefinition(description = "Most attachments a signed-in visitor's draft keeps; 0 keeps none (the visitor attaches the files again before sending). 0 to 50.")
    int maxDraftFiles() default DraftSettings.DEFAULT_MAX_DRAFT_FILES;

    @AttributeDefinition(description = "Largest attachment a draft keeps, in bytes; a bigger file is not kept. 1024 to 104857600.")
    int maxFileBytes() default DraftSettings.DEFAULT_MAX_FILE_BYTES;
}
