package org.jahia.modules.formidable.review.model;

import java.util.List;
import java.util.Map;

/**
 * A page of the answers of a form.
 *
 * @param totalCount how many answers match the filter
 * @param counts     how many answers there are in each status, whatever the filter
 * @param answers    the answers of the page, newest first
 */
public record AnswerPage(long totalCount, Map<ReviewStatus, Long> counts, List<AnswerSummary> answers) {
}
