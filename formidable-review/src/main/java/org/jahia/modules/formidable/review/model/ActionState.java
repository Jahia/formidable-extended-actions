package org.jahia.modules.formidable.review.model;

/**
 * One action of a form's list of actions on approval, and what it did for an answer.
 *
 * @param actionId             the identifier of the action node
 * @param name                 the title of the action
 * @param type                 the node type of the action
 * @param needsSensitiveValue  whether the action asks for sensitive values, which are never stored: it cannot run
 *                             after the submission
 * @param dependsOnSubmitter  whether the action needs the visitor who submitted (an account, a sign in, a redirect, a
 *                            stored answer): it cannot run on approval
 * @param handlerAvailable     whether a module is installed that runs this type of action
 * @param run                  the last run for the answer, or {@code null} when it has not run (pending)
 */
public record ActionState(String actionId, String name, String type, boolean needsSensitiveValue,
                          boolean dependsOnSubmitter, boolean handlerAvailable, ActionRun run) {

    /** The same action with the run recorded for an answer. */
    public ActionState withRun(ActionRun recorded) {
        return new ActionState(actionId, name, type, needsSensitiveValue, dependsOnSubmitter, handlerAvailable, recorded);
    }
}
