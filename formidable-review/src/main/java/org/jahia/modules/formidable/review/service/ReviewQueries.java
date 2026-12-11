package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.ReviewNodes;
import org.jahia.modules.formidable.review.model.ReviewStatus;

/**
 * The JCR-SQL2 statements of the review. Every value in them is one the code produced (a status constant) or took from
 * a node path of the repository, with single quotes doubled: no request value is ever concatenated. The statements are
 * literals because {@code bindValue} throws on a query run in a live system session (Jahia 8.2.3.7).
 * Stateless.
 */
final class ReviewQueries {

    private ReviewQueries() {
    }

    /**
     * The answers under a results entry, optionally of one status, newest first.
     *
     * @param resultsPath the path of the {@code fmdb:formResults} node
     * @param status      the status to keep, or {@code null} for every status
     */
    static String answers(String resultsPath, ReviewStatus status) {
        StringBuilder sql = new StringBuilder("SELECT * FROM [" + ReviewNodes.SUBMISSION + "] AS s WHERE ISDESCENDANTNODE(s, '")
                .append(Inputs.sqlLiteral(resultsPath)).append("')");
        if (status != null) {
            sql.append(" AND ").append(statusClause(status));
        }
        return sql.append(" ORDER BY s.[jcr:created] DESC").toString();
    }

    /**
     * The constraint of one status. An answer never reviewed has no {@code reviewStatus}, so {@code new} also matches
     * the absence of the property.
     */
    static String statusClause(ReviewStatus status) {
        String column = "s.[" + ReviewNodes.STATUS + "]";
        if (status == ReviewStatus.NEW) {
            return "(" + column + " IS NULL OR " + column + " = 'new')";
        }
        return column + " = '" + status.value() + "'";
    }
}
