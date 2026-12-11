package org.jahia.modules.formidable.review.graphql;

import org.jahia.modules.formidable.review.model.ReviewRefusal;
import org.jahia.modules.graphql.provider.dxm.BaseGqlClientException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Turns the refusals of the review into errors a client reads. graphql-dxm-provider answers any other runtime
 * exception with a generic "Internal Server Error", so a refusal is thrown as a {@link BaseGqlClientException} of the
 * shape of the platform's own access-denied error (no error type: the bundle then imports no graphql-java class that
 * changes between Jahia releases).
 */
final class Refusals {

    private Refusals() {
    }

    /** Runs the call and shows its refusal as a client error. */
    static <T> T call(Supplier<T> call) {
        try {
            return call.get();
        } catch (ReviewRefusal e) {
            Map<String, Object> extensions = new LinkedHashMap<>();
            extensions.put("code", e.code());
            if (!e.params().isEmpty()) {
                extensions.put("params", new LinkedHashMap<>(e.params()));
            }
            throw new BaseGqlClientException(e.getMessage(), null, extensions);
        }
    }
}
