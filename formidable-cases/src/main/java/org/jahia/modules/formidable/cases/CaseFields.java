package org.jahia.modules.formidable.cases;

import org.jahia.services.content.JCRNodeWrapper;

import javax.jcr.NodeIterator;
import javax.jcr.RepositoryException;
import java.util.Optional;

/** Finds what the module needs in a form's tree: its Case step action and its Case summary field. */
final class CaseFields {

    static final String SUMMARY_TYPE = "fmdbcs:caseSummary";
    private static final int MAX_NODES = 2000;

    private CaseFields() {
    }

    /**
     * @param form a form root
     * @return the node name of the first Case summary field in the form's fields, or empty when it has none
     * @throws RepositoryException when the tree cannot be read
     */
    static Optional<String> summaryFieldName(JCRNodeWrapper form) throws RepositoryException {
        if (!form.hasNode("fields")) {
            return Optional.empty();
        }
        int[] budget = {MAX_NODES};
        return find(form.getNode("fields"), budget);
    }

    private static Optional<String> find(JCRNodeWrapper node, int[] budget) throws RepositoryException {
        NodeIterator children = node.getNodes();
        while (children.hasNext() && budget[0] > 0) {
            JCRNodeWrapper child = (JCRNodeWrapper) children.nextNode();
            budget[0]--;
            if (child.isNodeType(SUMMARY_TYPE)) {
                return Optional.of(child.getName());
            }
            Optional<String> inside = find(child, budget);
            if (inside.isPresent()) {
                return inside;
            }
        }
        return Optional.empty();
    }

    /**
     * @param form a form root
     * @return its first Case step action, or empty when it has none
     * @throws RepositoryException when the tree cannot be read
     */
    static Optional<JCRNodeWrapper> stepAction(JCRNodeWrapper form) throws RepositoryException {
        if (!form.hasNode("actions")) {
            return Optional.empty();
        }
        NodeIterator actions = form.getNode("actions").getNodes();
        while (actions.hasNext()) {
            JCRNodeWrapper action = (JCRNodeWrapper) actions.nextNode();
            if (action.isNodeType(StepConfig.NODE_TYPE)) {
                return Optional.of(action);
            }
        }
        return Optional.empty();
    }

    /**
     * @param action an action node
     * @return whether it is the first action of its list: the Case step must run before any action that writes, so a
     *         refusal leaves nothing behind
     * @throws RepositoryException when the list cannot be read
     */
    static boolean isFirstAction(JCRNodeWrapper action) throws RepositoryException {
        NodeIterator siblings = action.getParent().getNodes();
        return siblings.hasNext() && siblings.nextNode().getIdentifier().equals(action.getIdentifier());
    }
}
