package org.jahia.modules.formidable.review.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import org.jahia.modules.formidable.review.model.AnswerDetail;
import org.jahia.modules.formidable.review.model.AnswerSummary;

import java.util.List;

/**
 * A submitted answer with its review. In a list the values are cut and the notes, files and actions are empty; the
 * single answer carries everything.
 */
@GraphQLName("FormidableReviewAnswer")
@GraphQLDescription("A submitted answer and its review")
public class GqlAnswer {

    private final AnswerSummary summary;
    private final AnswerDetail detail;

    GqlAnswer(AnswerSummary summary) {
        this.summary = summary;
        this.detail = null;
    }

    GqlAnswer(AnswerDetail detail) {
        this.summary = detail.summary();
        this.detail = detail;
    }

    /** @return the identifier of the answer node */
    @GraphQLField
    @GraphQLNonNull
    public String getId() {
        return summary.id();
    }

    /** @return when the answer was submitted, ISO 8601 */
    @GraphQLField
    @GraphQLDescription("When the answer was submitted, ISO 8601")
    public String getSubmittedAt() {
        return summary.submittedAt() == null ? null : summary.submittedAt().toString();
    }

    /** @return new, inReview, approved or rejected */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("new, inReview, approved or rejected")
    public String getStatus() {
        return summary.status().value();
    }

    /** @return the username of the reviewer in charge */
    @GraphQLField
    public String getAssignee() {
        return summary.assignee();
    }

    /** @return the username of the reviewer who decided */
    @GraphQLField
    public String getDecidedBy() {
        return summary.decidedBy();
    }

    /** @return when the decision was taken, ISO 8601 */
    @GraphQLField
    public String getDecidedAt() {
        return summary.decidedAt() == null ? null : summary.decidedAt().toString();
    }

    /** @return the reviewer's notes (plain text) */
    @GraphQLField
    @GraphQLDescription("The reviewer's notes, plain text")
    public String getNotes() {
        return detail == null ? null : detail.notes();
    }

    /** @return the submitted values, cut, of a row of a list (empty on a single answer) */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The submitted values of a row of a list, long values cut; empty on a single answer. "
            + "It has its own name so that a client cache never replaces the full values with the cut ones")
    public List<GqlFieldValue> getPreview() {
        return detail == null ? fieldValues() : List.of();
    }

    /** @return the submitted values in full, on a single answer (empty in a list) */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The submitted values by field, in full; empty in a list, where preview carries them cut")
    public List<GqlFieldValue> getValues() {
        return detail == null ? List.of() : fieldValues();
    }

    private List<GqlFieldValue> fieldValues() {
        return summary.values().entrySet().stream().map(e -> new GqlFieldValue(e.getKey(), e.getValue())).toList();
    }

    /** @return a code for something the reviewer should know about the call, or null */
    @GraphQLField
    @GraphQLDescription("A code for something the reviewer should know about the call (busy: another reviewer's call "
            + "holds an action, so the run stopped there), or null")
    public String getNotice() {
        return detail == null ? null : detail.notice();
    }

    /** @return the names of the uploaded files */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The names of the uploaded files, never their content")
    public List<String> getFiles() {
        return detail == null ? List.of() : detail.files();
    }

    /** @return the actions on approval and their runs for this answer */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The actions on approval of the form with what each did for this answer")
    public List<GqlAction> getActions() {
        return detail == null ? List.of() : detail.actions().stream().map(GqlAction::new).toList();
    }

    /** @return a code for why the actions cannot be listed or run, or null */
    @GraphQLField
    @GraphQLDescription("A code for why the actions on approval cannot be listed or run (formNotPublished), or null")
    public String getActionsProblem() {
        return detail == null ? null : detail.actionsProblem();
    }
}
