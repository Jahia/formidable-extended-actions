package org.jahia.modules.formidable.cases;

import org.jahia.services.content.JCRNodeWrapper;

import javax.jcr.RepositoryException;
import java.util.regex.Pattern;

/**
 * What a contributor set on a Case step action, read once from the published action node. The configuration is the
 * authority: nothing of it comes from a request.
 *
 * @param caseType        the key of the process, the same on every step form of one process
 * @param refPrefix       the reference prefix, used by step 1
 * @param stepIndex       the position of the form in the chain; 1 creates the case
 * @param group           the group allowed to fill the step; empty only on step 1
 * @param nextGroup       the group of the next step, to e-mail and to list; empty when this is the last step
 * @param nextPageId      the identifier of the page of the next step's form, or empty
 * @param nextIsApproval  whether the next step is an approval
 * @param mayReadEarlier  whether the group of this step reads the earlier steps in the Case summary
 * @param shownToApplicant whether the applicant reads this step's answers
 * @param approval        whether this step is an approval
 * @param decisionField   the field holding {@code approve} or {@code reject}, for an approval
 * @param commentField    the field holding the reason, or empty
 */
public record StepConfig(String caseType, String refPrefix, int stepIndex, String group, String nextGroup,
                         String nextPageId, boolean nextIsApproval, boolean mayReadEarlier, boolean shownToApplicant,
                         boolean approval, String decisionField, String commentField) {

    /** The node type of the action. */
    public static final String NODE_TYPE = "fmdbcs:caseStepAction";
    static final String APPROVE = "approve";
    static final String REJECT = "reject";

    private static final Pattern TYPE = Pattern.compile("[a-z0-9-]{1,40}");
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.-]{1,100}");
    private static final int MAX_STEP = 50;

    /**
     * @param action the action node, read in the live workspace
     * @return its configuration, trimmed, with an unset text as an empty string
     * @throws RepositoryException when the node cannot be read
     */
    public static StepConfig read(JCRNodeWrapper action) throws RepositoryException {
        String nextPage = "";
        if (action.hasProperty("nextStepPage")) {
            try {
                nextPage = action.getProperty("nextStepPage").getNode().getIdentifier();
            } catch (RepositoryException e) {
                // a deleted page: no link, the case still moves
                nextPage = "";
            }
        }
        return new StepConfig(
                text(action, "caseType"),
                action.hasProperty("refPrefix") ? text(action, "refPrefix") : "CASE",
                action.hasProperty("stepIndex") ? (int) action.getProperty("stepIndex").getLong() : 1,
                text(action, "stepGroup"),
                text(action, "nextStepGroup"),
                nextPage,
                flag(action, "nextStepIsApproval"),
                flag(action, "mayReadEarlierSteps"),
                flag(action, "shownToApplicant"),
                flag(action, "approvalStep"),
                text(action, "decisionField"),
                text(action, "commentField"));
    }

    private static String text(JCRNodeWrapper node, String property) throws RepositoryException {
        return node.hasProperty(property) ? node.getProperty(property).getString().trim() : "";
    }

    private static boolean flag(JCRNodeWrapper node, String property) throws RepositoryException {
        return node.hasProperty(property) && node.getProperty(property).getBoolean();
    }

    /** @return whether this step creates the case */
    public boolean first() {
        return stepIndex == 1;
    }

    /** @return whether no step follows */
    public boolean last() {
        return nextGroup.isEmpty();
    }

    /**
     * @return what makes the step unusable, for the log; {@code null} when it can run. The step then refuses every
     *         submission (fail closed) rather than run with a hole: a later step with no group would let any signed-in
     *         user fill it
     */
    public String problem() {
        if (!TYPE.matcher(caseType).matches()) {
            return "the case type is not set";
        }
        if (stepIndex < 1 || stepIndex > MAX_STEP) {
            return "the step position is outside 1 to " + MAX_STEP;
        }
        if (!group.isEmpty() && !NAME.matcher(group).matches()) {
            return "the group name is not a plain name";
        }
        if (!first() && group.isEmpty()) {
            return "a step after the first has no group: any signed-in user could fill it";
        }
        return problemOfRouting();
    }

    private String problemOfRouting() {
        if (!nextGroup.isEmpty() && !NAME.matcher(nextGroup).matches()) {
            return "the next step's group name is not a plain name";
        }
        if (first() && !CaseRef.validPrefix(refPrefix)) {
            return "the reference prefix is not one to eight capital letters";
        }
        if (approval && !NAME.matcher(decisionField).matches()) {
            return "an approval step names no decision field";
        }
        if (approval && first()) {
            return "step 1 cannot be an approval: it creates the case";
        }
        if (!commentField.isEmpty() && !NAME.matcher(commentField).matches()) {
            return "the comment field name is not a plain name";
        }
        return null;
    }
}
