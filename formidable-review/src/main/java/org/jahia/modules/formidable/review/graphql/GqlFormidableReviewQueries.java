package org.jahia.modules.formidable.review.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import org.jahia.modules.formidable.review.service.ReviewService;
import org.jahia.modules.graphql.provider.dxm.osgi.annotations.GraphQLOsgiService;

import javax.inject.Inject;
import java.util.List;

/**
 * The reads of the review.
 *
 * <p>Authorization: every field requires the {@code formidableReviewResults} permission on the site node, checked in
 * {@link ReviewService} with the calling user ({@code @GraphQLRequiresPermission} would check the root node). A guest,
 * a missing site, a missing form or answer and a missing permission are refused with the same message. The CSRF
 * decision: these fields only read.</p>
 */
@GraphQLName("FormidableReviewQueries")
@GraphQLDescription("Reads of the review of Formidable answers")
public class GqlFormidableReviewQueries {

    // The platform fills this field when it builds the type (graphql-dxm-provider has no constructor injection).
    @SuppressWarnings("java:S6813")
    @Inject
    @GraphQLOsgiService
    private ReviewService review;

    /**
     * Whether the calling user may review on the site (never an error).
     *
     * @param siteKey the site key
     * @return the answer
     */
    @GraphQLField
    @GraphQLName("canReview")
    @GraphQLDescription("Whether the calling user holds the permission to review results on the site")
    public boolean canReview(@GraphQLName("siteKey") @GraphQLNonNull String siteKey) {
        return review.canReview(siteKey);
    }

    /**
     * One page of the answers of a form.
     *
     * @param siteKey the site key
     * @param formId  the form's identifier
     * @param status  the status to keep, or null
     * @param offset  the first answer of the page
     * @param limit   the page size
     * @return the page
     */
    @GraphQLField
    @GraphQLName("answers")
    @GraphQLDescription("The answers of a form, newest first, with the count of each status")
    public GqlAnswerPage answers(
            @GraphQLName("siteKey") @GraphQLNonNull String siteKey,
            @GraphQLName("formId") @GraphQLNonNull @GraphQLDescription("Identifier of the form") String formId,
            @GraphQLName("status") @GraphQLDescription("new, inReview, approved or rejected; all when absent") String status,
            @GraphQLName("offset") @GraphQLDescription("First answer of the page, 0 by default") Integer offset,
            @GraphQLName("limit") @GraphQLDescription("Page size, 25 by default, 100 at most") Integer limit) {
        return Refusals.call(() -> new GqlAnswerPage(review.answers(siteKey, formId, status, offset, limit)));
    }

    /**
     * One answer in full.
     *
     * @param siteKey  the site key
     * @param answerId the answer's identifier
     * @return the answer
     */
    @GraphQLField
    @GraphQLName("answer")
    @GraphQLDescription("One answer with its values, its review and what the actions on approval did for it")
    public GqlAnswer answer(
            @GraphQLName("siteKey") @GraphQLNonNull String siteKey,
            @GraphQLName("answerId") @GraphQLNonNull String answerId) {
        return Refusals.call(() -> new GqlAnswer(review.answer(siteKey, answerId)));
    }

    /**
     * The actions on approval of a form.
     *
     * @param siteKey the site key
     * @param formId  the form's identifier
     * @return the actions in order
     */
    @GraphQLField
    @GraphQLName("approvalActions")
    @GraphQLDescription("The actions run when an answer of the form is approved, in order")
    public List<GqlAction> approvalActions(
            @GraphQLName("siteKey") @GraphQLNonNull String siteKey,
            @GraphQLName("formId") @GraphQLNonNull String formId) {
        return Refusals.call(() -> review.approvalActions(siteKey, formId).stream().map(GqlAction::new).toList());
    }
}
