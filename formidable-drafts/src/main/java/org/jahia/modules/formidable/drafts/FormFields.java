package org.jahia.modules.formidable.drafts;

import org.jahia.services.content.JCRNodeIteratorWrapper;
import org.jahia.services.content.JCRNodeWrapper;

import javax.jcr.RepositoryException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The fields of a form a draft may hold, read from the form's own definition, the same for every visitor: the
 * elements that submit a value ({@code fmdbmix:formElement}, not {@code fmdbmix:nonSubmittable}: the rule the
 * submission pipeline applies), minus those a draft must never keep. A name in the result is the node name of the
 * field, which is the control's {@code name} in the page and the key of the submission.
 *
 * <p>Never kept among the answers: a sensitive field ({@code fmdbmix:sensitiveField}: a password, and any type that
 * declares the marker), a file field ({@code fmdbmix:fileField}) and a hidden input ({@code fmdb:inputHidden}: written
 * by the author or a script, not typed by the visitor, and a stale value restored into it could do harm). The files of a
 * file field are kept apart, as attachments of a signed-in visitor's draft ({@link #files}), unless the field is also
 * sensitive. Pure functions and a walk over the given node; thread-safe.</p>
 */
public final class FormFields {

    static final String FORM_ELEMENT = "fmdbmix:formElement";
    static final String NON_SUBMITTABLE = "fmdbmix:nonSubmittable";
    static final String SENSITIVE = "fmdbmix:sensitiveField";
    static final String FILE = "fmdbmix:fileField";
    static final String HIDDEN = "fmdb:inputHidden";
    static final String CONTAINER = "fmdbmix:formContainer";
    private static final String FIELDS = "fields";

    private FormFields() {
    }

    /**
     * The rule, on the type facts of one node.
     *
     * @param formElement   the node is a form element
     * @param nonSubmittable it is a button or a fieldset
     * @param sensitive     it is a sensitive field
     * @param file          it is a file field
     * @param hidden        it is a hidden input
     * @return whether a draft may keep its value
     */
    static boolean isDraftable(boolean formElement, boolean nonSubmittable, boolean sensitive, boolean file, boolean hidden) {
        return formElement && !nonSubmittable && !sensitive && !file && !hidden;
    }

    /**
     * The rule for attachments, on the type facts of one node.
     *
     * @param formElement    the node is a form element
     * @param nonSubmittable it is a button or a fieldset
     * @param sensitive      it is a sensitive field
     * @param file           it is a file field
     * @return whether a draft may keep the files of that field
     */
    static boolean keepsFiles(boolean formElement, boolean nonSubmittable, boolean sensitive, boolean file) {
        return formElement && !nonSubmittable && !sensitive && file;
    }

    /**
     * @param form a form node (any node whose {@code fields} child holds the form's elements)
     * @return the names of the file fields whose files a signed-in visitor's draft may keep, in form order
     * @throws RepositoryException when the form cannot be read
     */
    public static Set<String> files(JCRNodeWrapper form) throws RepositoryException {
        if (!form.hasNode(FIELDS)) {
            return Collections.emptySet();
        }
        Set<String> names = new LinkedHashSet<>();
        collectFiles(form.getNode(FIELDS), names);
        return names;
    }

    private static void collectFiles(JCRNodeWrapper parent, Set<String> names) throws RepositoryException {
        JCRNodeIteratorWrapper children = parent.getNodes();
        while (children.hasNext()) {
            JCRNodeWrapper child = (JCRNodeWrapper) children.nextNode();
            if (keepsFiles(child.isNodeType(FORM_ELEMENT), child.isNodeType(NON_SUBMITTABLE), child.isNodeType(SENSITIVE),
                    child.isNodeType(FILE))) {
                names.add(child.getName());
            }
            if (child.isNodeType(CONTAINER)) {
                collectFiles(child, names);
            }
        }
    }

    /**
     * @param form a form node (any node whose {@code fields} child holds the form's elements)
     * @return the names of the fields a draft of that form may hold, in form order; empty when the form has none
     * @throws RepositoryException when the form cannot be read
     */
    public static Set<String> draftable(JCRNodeWrapper form) throws RepositoryException {
        if (!form.hasNode(FIELDS)) {
            return Collections.emptySet();
        }
        Set<String> names = new LinkedHashSet<>();
        collect(form.getNode(FIELDS), names);
        return names;
    }

    private static void collect(JCRNodeWrapper parent, Set<String> names) throws RepositoryException {
        JCRNodeIteratorWrapper children = parent.getNodes();
        while (children.hasNext()) {
            JCRNodeWrapper child = (JCRNodeWrapper) children.nextNode();
            if (isDraftable(child.isNodeType(FORM_ELEMENT), child.isNodeType(NON_SUBMITTABLE), child.isNodeType(SENSITIVE),
                    child.isNodeType(FILE), child.isNodeType(HIDDEN))) {
                names.add(child.getName());
            }
            // steps and fieldsets hold fields; the other children (the field-action list of a field) hold none
            if (child.isNodeType(CONTAINER)) {
                collect(child, names);
            }
        }
    }
}
