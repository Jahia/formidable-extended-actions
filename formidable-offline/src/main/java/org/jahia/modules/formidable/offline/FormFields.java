package org.jahia.modules.formidable.offline;

import org.jahia.services.content.JCRNodeIteratorWrapper;
import org.jahia.services.content.JCRNodeWrapper;

import javax.jcr.RepositoryException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The fields of a form whose answer must never be kept in a browser, read from the form's own definition, the same for
 * every visitor: a sensitive field ({@code fmdbmix:sensitiveField}: a password, and any type that declares the marker).
 * The page script leaves a control of that name, and every password input, out of what it stores, so the person types
 * them again when the answer is sent.
 *
 * <p>A walk over the given node; thread-safe.</p>
 */
public final class FormFields {

    static final String SENSITIVE = "fmdbmix:sensitiveField";
    static final String CONTAINER = "fmdbmix:formContainer";

    private FormFields() {
    }

    /**
     * @param form a form node (any node whose {@code fields} child holds the form's elements)
     * @return the names of the sensitive fields of that form, in form order; empty when it has none
     * @throws RepositoryException when the form cannot be read
     */
    public static Set<String> sensitive(JCRNodeWrapper form) throws RepositoryException {
        if (!form.hasNode("fields")) {
            return Collections.emptySet();
        }
        Set<String> names = new LinkedHashSet<>();
        collect(form.getNode("fields"), names);
        return names;
    }

    private static void collect(JCRNodeWrapper parent, Set<String> names) throws RepositoryException {
        JCRNodeIteratorWrapper children = parent.getNodes();
        while (children.hasNext()) {
            JCRNodeWrapper child = (JCRNodeWrapper) children.nextNode();
            if (child.isNodeType(SENSITIVE)) {
                names.add(child.getName());
            }
            // steps and fieldsets hold fields; the other children (the field-action list of a field) hold none
            if (child.isNodeType(CONTAINER)) {
                collect(child, names);
            }
        }
    }
}
