package org.jahia.modules.formidable.review.model;

import java.time.Instant;

/**
 * The record of what one action on approval did for one answer.
 *
 * @param actionId   the identifier of the action node
 * @param actionType the node type of the action
 * @param actionName the title of the action when it ran
 * @param outcome    how the last attempt ended
 * @param message    the shortened error of a failed attempt, empty otherwise
 * @param messageKey the code of a refusal of this module (the screen translates it), or {@code null}
 * @param attempts   how many times the action was run for the answer
 * @param ranAt      when the last attempt started
 * @param ranBy      the reviewer who started the last attempt
 */
public record ActionRun(String actionId, String actionType, String actionName, ActionOutcome outcome, String message,
                        String messageKey, long attempts, Instant ranAt, String ranBy) {
}
