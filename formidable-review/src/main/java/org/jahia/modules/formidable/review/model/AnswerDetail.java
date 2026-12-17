package org.jahia.modules.formidable.review.model;

import java.util.List;

/**
 * One answer in full, with what its approval did.
 *
 * @param summary        the answer, its values in full
 * @param notes          the reviewer's notes, or {@code null}
 * @param files          the names of the uploaded files (their content is never returned)
 * @param actions        the actions on approval of the form, in order, with their runs for this answer
 * @param actionsProblem why the actions cannot run (the form is not in live), or {@code null}
 */
public record AnswerDetail(AnswerSummary summary, String notes, List<String> files, List<ActionState> actions,
                           String actionsProblem, String notice) {
}
