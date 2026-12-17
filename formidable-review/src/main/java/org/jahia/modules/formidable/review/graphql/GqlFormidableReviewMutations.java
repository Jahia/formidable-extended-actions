package org.jahia.modules.formidable.review.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import graphql.schema.DataFetchingEnvironment;
import org.jahia.modules.formidable.review.service.ReviewService;
import org.jahia.modules.graphql.provider.dxm.osgi.annotations.GraphQLOsgiService;
import org.jahia.modules.graphql.provider.dxm.util.ContextUtil;

import javax.inject.Inject;
import javax.servlet.http.HttpServletRequest;

/**
 * The writes of the review.
 *
 * <p>Authorization: every field requires the {@code formidableReviewResults} permission on the site node, checked in
 * {@link ReviewService} with the calling user, and records that user as the reviewer. CSRF decision: these are
 * mutations of the {@code Mutation} root, which the GraphQL endpoint takes by {@code POST} only, behind the
 * platform's same-origin check on the {@code Origin} header and the session cookie; nothing is whitelisted and the
 * module adds no endpoint outside GraphQL.</p>
 */
@GraphQLName("FormidableReviewMutations")
@GraphQLDescription("Writes of the review of Formidable answers")
public class GqlFormidableReviewMutations {

    // The platform fills this field when it builds the type (graphql-dxm-provider has no constructor injection).
    @SuppressWarnings("java:S6813")
    @Inject
    @GraphQLOsgiService
    private ReviewService review;

    /**
     * Assigns an answer to a reviewer or releases it.
     *
     * @param siteKey  the site key
     * @param answerId the answer's identifier
     * @param assignee the username, or empty to release
     * @return the answer after the change
     */
    @GraphQLField
    @GraphQLName("assign")
    @GraphQLDescription("Assigns the answer to a user who may review on the site, or releases it when the user is empty")
    public GqlAnswer assign(
            @GraphQLName("siteKey") @GraphQLNonNull String siteKey,
            @GraphQLName("answerId") @GraphQLNonNull String answerId,
            @GraphQLName("assignee") String assignee) {
        return Refusals.call(() -> new GqlAnswer(review.assign(siteKey, answerId, assignee)));
    }

    /**
     * Approves or rejects an answer.
     *
     * @param siteKey  the site key
     * @param answerId the answer's identifier
     * @param decision approved or rejected
     * @param notes    the reviewer's notes
     * @param env      the call, for the request the actions may read
     * @return the answer after the decision
     */
    @GraphQLField
    @GraphQLName("decide")
    @GraphQLDescription("Approves or rejects the answer. An approval runs the actions on approval once; deciding again changes nothing")
    public GqlAnswer decide(
            @GraphQLName("siteKey") @GraphQLNonNull String siteKey,
            @GraphQLName("answerId") @GraphQLNonNull String answerId,
            @GraphQLName("decision") @GraphQLNonNull @GraphQLDescription("approved or rejected") String decision,
            @GraphQLName("notes") @GraphQLDescription("What the reviewer writes with the decision, 4000 characters at most") String notes,
            DataFetchingEnvironment env) {
        return Refusals.call(() -> new GqlAnswer(review.decide(siteKey, answerId, decision, notes,
                requestOf(env))));
    }

    /**
     * Runs again the actions of an approved answer that have not succeeded.
     *
     * @param siteKey  the site key
     * @param answerId the answer's identifier
     * @param env      the call
     * @return the answer after the run
     */
    @GraphQLField
    @GraphQLName("retryActions")
    @GraphQLDescription("Runs again the actions on approval that failed or did not run; one that succeeded is never run again")
    public GqlAnswer retryActions(
            @GraphQLName("siteKey") @GraphQLNonNull String siteKey,
            @GraphQLName("answerId") @GraphQLNonNull String answerId,
            DataFetchingEnvironment env) {
        return Refusals.call(() -> new GqlAnswer(review.retry(siteKey, answerId,
                requestOf(env))));
    }

    /** The servlet request of the call: Jahia's helper takes the context object the environment hands out. */
    @SuppressWarnings("java:S1874")
    private static HttpServletRequest requestOf(DataFetchingEnvironment env) {
        return ContextUtil.getHttpServletRequest(env.getContext());
    }
}
