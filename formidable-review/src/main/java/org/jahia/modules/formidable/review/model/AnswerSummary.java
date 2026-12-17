package org.jahia.modules.formidable.review.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * One submitted answer as a list shows it.
 *
 * @param id          the identifier of the answer node
 * @param submittedAt when the answer was submitted
 * @param status      its review status
 * @param assignee    the username of the reviewer in charge, or {@code null}
 * @param decidedBy   the username of the reviewer who decided, or {@code null}
 * @param decidedAt   when the decision was taken, or {@code null}
 * @param values      the submitted values by field name, long values cut
 */
public record AnswerSummary(String id, Instant submittedAt, ReviewStatus status, String assignee, String decidedBy,
                            Instant decidedAt, Map<String, List<String>> values) {
}
