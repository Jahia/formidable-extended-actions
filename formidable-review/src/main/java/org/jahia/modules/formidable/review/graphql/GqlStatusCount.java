package org.jahia.modules.formidable.review.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;

/** The number of answers in one status. */
@GraphQLName("FormidableReviewStatusCount")
@GraphQLDescription("The number of answers in one status")
public class GqlStatusCount {

    private final String status;
    private final long count;

    GqlStatusCount(String status, long count) {
        this.status = status;
        this.count = count;
    }

    /** @return new, inReview, approved or rejected */
    @GraphQLField
    @GraphQLNonNull
    public String getStatus() {
        return status;
    }

    /** @return the number of answers */
    @GraphQLField
    @GraphQLNonNull
    public int getCount() {
        return (int) Math.min(Integer.MAX_VALUE, count);
    }
}
