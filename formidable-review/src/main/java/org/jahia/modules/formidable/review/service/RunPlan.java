package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.ActionOutcome;
import org.jahia.modules.formidable.review.model.ActionRun;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Decides which actions on approval have still to run for an answer, from the runs already recorded: the rule that
 * makes an approval idempotent. An action with a success is never run again; one that failed is run again only when
 * the reviewer retries; one still marked running is left alone until the mark is older than {@link #STALE_AFTER}
 * (a server that stopped in the middle of it). Stateless.
 */
final class RunPlan {

    /** How long a run may stay marked running before it counts as failed. */
    static final Duration STALE_AFTER = Duration.ofMinutes(10);

    /** What to do with one action. */
    enum Step { RUN, DONE, BUSY }

    /**
     * One action of the plan.
     *
     * @param actionId the action node identifier
     * @param step     what to do with it
     */
    record Planned(String actionId, Step step) {
    }

    private RunPlan() {
    }

    /**
     * Plans the actions in their list order.
     *
     * @param actionIds the identifiers of the actions of the list, in order
     * @param recorded  the recorded runs of the answer by action identifier
     * @param now       the time to measure a running mark against
     * @return one entry per action, in the same order
     */
    static List<Planned> plan(List<String> actionIds, Map<String, ActionRun> recorded, Instant now) {
        List<Planned> plan = new ArrayList<>(actionIds.size());
        for (String id : actionIds) {
            ActionRun run = recorded.get(id);
            plan.add(new Planned(id, stepFor(run, now)));
        }
        return plan;
    }

    private static Step stepFor(ActionRun run, Instant now) {
        if (run == null) {
            return Step.RUN;
        }
        if (run.outcome() == ActionOutcome.SUCCESS) {
            return Step.DONE;
        }
        if (run.outcome() == ActionOutcome.RUNNING && run.ranAt() != null
                && Duration.between(run.ranAt(), now).compareTo(STALE_AFTER) < 0) {
            return Step.BUSY;
        }
        return Step.RUN;
    }
}
