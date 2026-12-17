package org.jahia.modules.formidable.review.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import org.jahia.modules.formidable.review.model.AnswerPage;

import java.util.List;

/** A page of answers. */
@GraphQLName("FormidableReviewAnswerPage")
@GraphQLDescription("A page of the answers of a form")
public class GqlAnswerPage {

    private final AnswerPage page;

    GqlAnswerPage(AnswerPage page) {
        this.page = page;
    }

    /** @return how many answers match the filter */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("How many answers match the filter")
    public int getTotalCount() {
        return (int) Math.min(Integer.MAX_VALUE, page.totalCount());
    }

    /** @return the count of each status, whatever the filter */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("How many answers there are in each status")
    public List<GqlStatusCount> getCounts() {
        return page.counts().entrySet().stream()
                .map(e -> new GqlStatusCount(e.getKey().value(), e.getValue()))
                .toList();
    }

    /** @return the answers of the page */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The answers of the page, newest first")
    public List<GqlAnswer> getAnswers() {
        return page.answers().stream().map(GqlAnswer::new).toList();
    }
}
