package org.jahia.modules.formidable.review.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLTypeExtension;
import org.jahia.modules.graphql.provider.dxm.DXGraphQLProvider;

/**
 * Adds {@code formidableReview { ... }} to the root Query: the reads of the review (the answers of a form with their
 * status, one answer, the actions on approval). Reads only; the writes are on the Mutation root, in another class, so
 * that nothing that treats a query as safe can carry one.
 */
@GraphQLTypeExtension(DXGraphQLProvider.Query.class)
public final class FormidableReviewQueryExtension {

    private FormidableReviewQueryExtension() {
    }

    /**
     * The entry point of the review reads.
     *
     * @return the queries object
     */
    @GraphQLField
    @GraphQLName("formidableReview")
    @GraphQLDescription("Review of the answers submitted to Formidable forms: reads")
    public static GqlFormidableReviewQueries formidableReview() {
        return new GqlFormidableReviewQueries();
    }
}
