package org.jahia.modules.formidable.cases;

import org.osgi.service.metatype.annotations.AttributeDefinition;
import org.osgi.service.metatype.annotations.ObjectClassDefinition;

/** The settings of {@code org.jahia.modules.formidable.cases.cfg}; the ranges are applied by {@link CasesSettings#from}. */
@ObjectClassDefinition(name = "Formidable Cases", description = "Mail links and limits of the multi-party cases")
public @interface CasesConfig {

    /** The configuration PID. */
    String PID = "org.jahia.modules.formidable.cases";

    @AttributeDefinition(description = "The origin (scheme://host[:port], no path) the links in the e-mails are built on. Empty (the default): no link; it is never built from the request.")
    String linkOrigin() default "";

    @AttributeDefinition(description = "Most e-mail recipients for one step. 1 to 500.")
    int maxMailRecipients() default CasesSettings.DEFAULT_MAX_RECIPIENTS;

    @AttributeDefinition(description = "Most cases one user may start per hour. 0 to 1000.")
    int casesPerUserPerHour() default CasesSettings.DEFAULT_CASES_PER_HOUR;

    @AttributeDefinition(description = "Largest single answer kept on a step, in characters. 1 to 100000.")
    int maxValueLength() default CasesSettings.DEFAULT_MAX_VALUE_LENGTH;

    @AttributeDefinition(description = "Most answers kept on one step. 1 to 1000.")
    int maxFields() default CasesSettings.DEFAULT_MAX_FIELDS;
}
