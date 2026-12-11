package org.jahia.modules.formidable.review.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLTypeExtension;
import org.jahia.modules.graphql.provider.dxm.DXGraphQLProvider;

/** Adds {@code formidableReview { ... }} to the root Mutation: assign, approve or reject, retry the actions. */
@GraphQLTypeExtension(DXGraphQLProvider.Mutation.class)
public final class FormidableReviewMutationExtension {

    private FormidableReviewMutationExtension() {
    }

    /**
     * The entry point of the review writes.
     *
     * @return the mutations object
     */
    @GraphQLField
    @GraphQLName("formidableReview")
    @GraphQLDescription("Review of the answers submitted to Formidable forms: assign, approve, reject, retry")
    public static GqlFormidableReviewMutations formidableReview() {
        return new GqlFormidableReviewMutations();
    }
}
