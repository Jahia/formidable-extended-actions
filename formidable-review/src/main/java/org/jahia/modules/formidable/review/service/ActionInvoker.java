package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.engine.api.ContextualFormAction;
import org.jahia.modules.formidable.engine.api.FormAction;
import org.jahia.modules.formidable.engine.api.FormActionContext;
import org.jahia.modules.formidable.engine.api.FormActionException;
import org.jahia.modules.formidable.engine.api.SubmittedFile;
import org.jahia.modules.formidable.review.model.ReviewNodes;
import org.jahia.modules.formidable.review.model.ReviewRefusal;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;

import javax.jcr.NodeIterator;
import javax.jcr.RepositoryException;
import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Runs one Formidable action the way the submission pipeline does, but for an answer that was stored earlier: the
 * values come from the stored answer instead of a request. A {@link ContextualFormAction} gets a
 * {@link FormActionContext}, a plain {@link FormAction} its five arguments. Sensitive values are never stored, so an
 * action that asks for them is refused here rather than run without them.
 *
 * <p>Threading: stateless; the session and the nodes belong to the caller's call.</p>
 */
class ActionInvoker {

    private static final String CONTENT = "jcr:content";

    /** The text of the refusal of an action that acts on the visitor or the browser response. */
    static final String DEPENDS_ON_SUBMITTER = "This action needs the visitor who submitted (an account, a redirect, a content created as the visitor or a second stored answer): it cannot run on approval.";

    /** The text of the refusal of an action that asks for sensitive values. */
    static final String NEEDS_SENSITIVE = "This action needs a sensitive value, which is never stored: it cannot run on approval.";

    /**
     * The node types of the actions that cannot run on approval because they act on the visitor or on the browser
     * response of the submission: an account created or signed in, a redirect, a content created as the visitor, and
     * the engine's Save to JCR, which would store a second answer.
     */
    static final Set<String> SUBMITTER_TYPES = Set.of("fmdbcnt:createContentAction", "fmdbacc:createAccountAction",
            "fmdbacc:signInAction", "fmdbred:redirectAction", "fmdb:redirectAction", "fmdb:save2jcrAction",
            "fmdbcs:caseStepAction");

    /** Whether an action of this node type needs the visitor who submitted, so cannot run on approval. */
    static boolean dependsOnSubmitter(String nodeType) {
        return nodeType != null && SUBMITTER_TYPES.contains(nodeType);
    }

    /** Whether the action asks for sensitive values (it then cannot wait for an approval). */
    static boolean needsSensitiveValue(FormAction handler, JCRNodeWrapper actionNode) {
        return handler instanceof ContextualFormAction contextual
                && contextual.sensitiveFieldsConsumed(actionNode).selectsAll();
    }

    /**
     * What one run of an action needs from the caller.
     *
     * @param handler    the registered action of the node's type
     * @param actionNode the action node, in the same session as {@code formNode} and {@code session}
     * @param formNode   the form
     * @param session    a live session of the guest user, never a system session: an action reads it as the visitor's
     *                   and the submitter is not recorded
     * @param request    the request of the reviewer's call
     * @param locale     the locale of the stored answer
     * @param siteKey    the key of the form's site
     */
    record Call(FormAction handler, JCRNodeWrapper actionNode, JCRNodeWrapper formNode, JCRSessionWrapper session,
                HttpServletRequest request, Locale locale, String siteKey) {
    }

    /**
     * Runs the action.
     *
     * @param call   the action and the context it runs in
     * @param values the stored values
     * @param files  the stored files
     * @throws FormActionException when the action fails
     * @throws RepositoryException when the node type of the action cannot be read
     * @throws ReviewRefusal       when the action cannot run on approval (the visitor, the browser response or a
     *                             sensitive value is needed)
     */
    void invoke(Call call, Map<String, List<String>> values, List<SubmittedFile> files)
            throws FormActionException, RepositoryException {
        String type = call.actionNode().getPrimaryNodeTypeName();
        if (dependsOnSubmitter(type)) {
            throw new ReviewRefusal("dependsOnSubmitter", DEPENDS_ON_SUBMITTER);
        }
        if (needsSensitiveValue(call.handler(), call.actionNode())) {
            throw new ReviewRefusal("needsSensitive", NEEDS_SENSITIVE);
        }
        if (call.handler() instanceof ContextualFormAction contextual) {
            contextual.execute(new FormActionContext(call.actionNode(), call.formNode(), call.request(), null,
                    call.session(), call.locale(), call.siteKey(), values, Map.of(), files));
            return;
        }
        call.handler().execute(call.actionNode(), call.request(), call.session(), values, files);
    }

    /** The stored files of an answer, read back as the pipeline would have handed them. */
    List<SubmittedFile> files(JCRNodeWrapper answer) throws RepositoryException, IOException {
        List<SubmittedFile> files = new ArrayList<>();
        if (!answer.hasNode(ReviewNodes.FILES)) {
            return files;
        }
        NodeIterator fields = answer.getNode(ReviewNodes.FILES).getNodes();
        while (fields.hasNext()) {
            javax.jcr.Node field = fields.nextNode();
            NodeIterator nodes = field.getNodes();
            while (nodes.hasNext()) {
                javax.jcr.Node file = nodes.nextNode();
                if (file.hasNode(CONTENT) && file.getNode(CONTENT).hasProperty("jcr:data")) {
                    javax.jcr.Node content = file.getNode(CONTENT);
                    try (InputStream in = content.getProperty("jcr:data").getBinary().getStream()) {
                        files.add(new SubmittedFile(field.getName(), file.getName(),
                                Answers.string(content, "jcr:mimeType"), in.readAllBytes()));
                    }
                }
            }
        }
        return files;
    }

}
