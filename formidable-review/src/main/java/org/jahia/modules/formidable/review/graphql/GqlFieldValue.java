package org.jahia.modules.formidable.review.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;

import java.util.List;

/** The submitted value or values of one field. */
@GraphQLName("FormidableReviewFieldValue")
@GraphQLDescription("The submitted values of one field")
public class GqlFieldValue {

    private final String name;
    private final List<String> values;

    GqlFieldValue(String name, List<String> values) {
        this.name = name;
        this.values = values;
    }

    /** @return the name of the field */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The name of the field")
    public String getName() {
        return name;
    }

    /** @return the values */
    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The values, one for most fields")
    public List<String> getValues() {
        return values;
    }
}
