package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.ActionOutcome;
import org.jahia.modules.formidable.review.model.ActionRun;
import org.jahia.modules.formidable.review.model.ReviewNodes;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;

import javax.jcr.NodeIterator;
import javax.jcr.RepositoryException;
import java.time.Instant;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The records of what the actions on approval did for an answer: one child node per action, named
 * {@code run-<action identifier>}, written on the live workspace through the session of the call. A record is saved
 * as {@code running} before the action starts, so a second reviewer who retries at the same moment is stopped by the
 * repository (the same name created twice, or the same node saved from a stale state) and the action never runs
 * twice at once. Holds no state.
 */
class RunLog {

    /** The recorded runs of an answer by action identifier. */
    Map<String, ActionRun> read(JCRNodeWrapper answer) throws RepositoryException {
        Map<String, ActionRun> runs = new LinkedHashMap<>();
        NodeIterator children = answer.getNodes();
        while (children.hasNext()) {
            javax.jcr.Node child = children.nextNode();
            if (child.getName().startsWith(ReviewNodes.RUN_PREFIX) && child.isNodeType(ReviewNodes.ACTION_RUN)) {
                ActionRun run = toRun(child);
                runs.put(run.actionId(), run);
            }
        }
        return runs;
    }

    /**
     * Marks an action as running for the answer and saves it. The record is created, or, after a failure, rewritten
     * with one more attempt.
     *
     * @return {@code true} when this call took the run; {@code false} when the repository refused the save because
     *         another call took it first (the session is refreshed, nothing is left half-written)
     */
    boolean begin(JCRSessionWrapper session, JCRNodeWrapper answer, String actionId, String type, String name,
                  String reviewer, Instant now) throws RepositoryException {
        String nodeName = ReviewNodes.RUN_PREFIX + actionId;
        try {
            JCRNodeWrapper node;
            long attempts = 1;
            if (answer.hasNode(nodeName)) {
                node = answer.getNode(nodeName);
                attempts = (node.hasProperty(ReviewNodes.RUN_ATTEMPTS) ? node.getProperty(ReviewNodes.RUN_ATTEMPTS).getLong() : 0) + 1;
            } else {
                node = answer.addNode(nodeName, ReviewNodes.ACTION_RUN);
                node.setProperty(ReviewNodes.RUN_ACTION_ID, actionId);
            }
            node.setProperty(ReviewNodes.RUN_ACTION_TYPE, type);
            node.setProperty(ReviewNodes.RUN_ACTION_NAME, name);
            node.setProperty(ReviewNodes.RUN_OUTCOME, ActionOutcome.RUNNING.value());
            node.setProperty(ReviewNodes.RUN_ATTEMPTS, attempts);
            node.setProperty(ReviewNodes.RUN_AT, calendar(now));
            node.setProperty(ReviewNodes.RUN_BY, reviewer);
            for (String stale : new String[] {ReviewNodes.RUN_MESSAGE, ReviewNodes.RUN_MESSAGE_KEY}) {
                if (node.hasProperty(stale)) {
                    node.getProperty(stale).remove();
                }
            }
            session.save();
            return true;
        } catch (javax.jcr.ItemExistsException | javax.jcr.InvalidItemStateException e) {
            session.refresh(false);
            return false;
        }
    }

    /**
     * Records how a run that {@link #begin} took ended, and saves it. A failed run first drops whatever the session
     * still holds unsaved, so that the writes of a failed action are never committed with its record.
     *
     * @param messageKey the code of a refusal of this module, or {@code null}
     */
    void finish(JCRSessionWrapper session, JCRNodeWrapper answer, String actionId, ActionOutcome outcome,
                String messageKey, String message) throws RepositoryException {
        if (outcome == ActionOutcome.ERROR) {
            session.refresh(false);
        }
        JCRNodeWrapper node = answer.getNode(ReviewNodes.RUN_PREFIX + actionId);
        node.setProperty(ReviewNodes.RUN_OUTCOME, outcome.value());
        if (messageKey != null && !messageKey.isEmpty()) {
            node.setProperty(ReviewNodes.RUN_MESSAGE_KEY, messageKey);
        }
        if (message != null && !message.isEmpty()) {
            node.setProperty(ReviewNodes.RUN_MESSAGE, message);
        }
        session.save();
    }

    private static ActionRun toRun(javax.jcr.Node node) throws RepositoryException {
        return new ActionRun(
                Answers.string(node, ReviewNodes.RUN_ACTION_ID),
                Answers.string(node, ReviewNodes.RUN_ACTION_TYPE),
                Answers.string(node, ReviewNodes.RUN_ACTION_NAME),
                ActionOutcome.parse(Answers.string(node, ReviewNodes.RUN_OUTCOME)).orElse(ActionOutcome.ERROR),
                Answers.string(node, ReviewNodes.RUN_MESSAGE),
                Answers.string(node, ReviewNodes.RUN_MESSAGE_KEY),
                node.hasProperty(ReviewNodes.RUN_ATTEMPTS) ? node.getProperty(ReviewNodes.RUN_ATTEMPTS).getLong() : 1,
                Answers.instant(node, ReviewNodes.RUN_AT),
                Answers.string(node, ReviewNodes.RUN_BY));
    }

    private static Calendar calendar(Instant at) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(at.toEpochMilli());
        return calendar;
    }
}
