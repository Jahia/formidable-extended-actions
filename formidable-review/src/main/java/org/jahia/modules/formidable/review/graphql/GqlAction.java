package org.jahia.modules.formidable.review.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import org.jahia.modules.formidable.review.model.ActionRun;
import org.jahia.modules.formidable.review.model.ActionState;

/** An action on approval and what it did for an answer. */
@GraphQLName("FormidableReviewAction")
@GraphQLDescription("An action run on approval, and what it did for an answer")
public class GqlAction {

    private static final String PENDING = "pending";

    private final ActionState state;

    GqlAction(ActionState state) {
        this.state = state;
    }

    /** @return the action node identifier */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The action node identifier. It is not named id: the same action belongs to every answer, and a "
            + "client cache would merge the runs of two answers into one object")
    public String getActionId() {
        return state.actionId();
    }

    /** @return the action's title */
    @GraphQLField
    @GraphQLNonNull
    public String getName() {
        return state.name();
    }

    /** @return the action's node type */
    @GraphQLField
    @GraphQLNonNull
    public String getType() {
        return state.type();
    }

    /** @return whether the action asks for a sensitive value, which is never stored */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("True when the action needs a sensitive value: it cannot run on approval")
    public boolean isNeedsSensitiveValue() {
        return state.needsSensitiveValue();
    }

    /** @return whether the action needs the visitor who submitted */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("True when the action needs the visitor or the browser response of the submission: "
            + "it cannot run on approval")
    public boolean isDependsOnSubmitter() {
        return state.dependsOnSubmitter();
    }

    /** @return whether an installed module runs this type of action */
    @GraphQLField
    @GraphQLNonNull
    public boolean isHandlerAvailable() {
        return state.handlerAvailable();
    }

    /** @return pending, running, success or error */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("pending (not run for this answer), running, success or error")
    public String getState() {
        ActionRun run = state.run();
        return run == null ? PENDING : run.outcome().value();
    }

    /** @return the error of a failed run */
    @GraphQLField
    @GraphQLDescription("The error of a failed run, shortened")
    public String getMessage() {
        return state.run() == null ? null : state.run().message();
    }

    /** @return the code of a refusal of this module that ended the run */
    @GraphQLField
    @GraphQLDescription("The code of a refusal of this module that ended the run, which the screen translates")
    public String getMessageKey() {
        return state.run() == null ? null : state.run().messageKey();
    }

    /** @return how many times the action ran */
    @GraphQLField
    @GraphQLNonNull
    public int getAttempts() {
        return state.run() == null ? 0 : (int) state.run().attempts();
    }

    /** @return when the last attempt started */
    @GraphQLField
    @GraphQLDescription("When the last attempt started, ISO 8601")
    public String getRanAt() {
        return state.run() == null || state.run().ranAt() == null ? null : state.run().ranAt().toString();
    }

    /** @return the reviewer who started the last attempt */
    @GraphQLField
    public String getRanBy() {
        return state.run() == null ? null : state.run().ranBy();
    }
}
