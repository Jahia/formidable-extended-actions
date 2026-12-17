package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.ActionOutcome;
import org.jahia.modules.formidable.review.model.ActionRun;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RunPlanTest {

    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    private static ActionRun run(String id, ActionOutcome outcome, Instant at) {
        return new ActionRun(id, "t", "n", outcome, null, null, 1, at, "reviewer");
    }

    private static List<RunPlan.Step> steps(List<String> ids, Map<String, ActionRun> recorded) {
        return RunPlan.plan(ids, recorded, NOW).stream().map(RunPlan.Planned::step).toList();
    }

    @Test
    void anActionNeverRunIsRun() {
        assertEquals(List.of(RunPlan.Step.RUN, RunPlan.Step.RUN), steps(List.of("a", "b"), Map.of()));
    }

    @Test
    void anActionThatSucceededIsNeverRunAgain() {
        assertEquals(List.of(RunPlan.Step.DONE, RunPlan.Step.RUN),
                steps(List.of("a", "b"), Map.of("a", run("a", ActionOutcome.SUCCESS, NOW.minusSeconds(5)))));
    }

    @Test
    void anActionThatFailedIsRunAgainOnARetry() {
        assertEquals(List.of(RunPlan.Step.RUN), steps(List.of("a"), Map.of("a", run("a", ActionOutcome.ERROR, NOW.minusSeconds(5)))));
    }

    @Test
    void anActionBeingRunIsLeftAloneUntilItsMarkIsStale() {
        assertEquals(List.of(RunPlan.Step.BUSY), steps(List.of("a"), Map.of("a", run("a", ActionOutcome.RUNNING, NOW.minusSeconds(30)))));
        assertEquals(List.of(RunPlan.Step.RUN),
                steps(List.of("a"), Map.of("a", run("a", ActionOutcome.RUNNING, NOW.minus(RunPlan.STALE_AFTER).minusSeconds(1)))));
        assertEquals(List.of(RunPlan.Step.RUN), steps(List.of("a"), Map.of("a", run("a", ActionOutcome.RUNNING, null))));
    }

    @Test
    void thePlanKeepsTheOrderOfTheList() {
        List<RunPlan.Planned> plan = RunPlan.plan(List.of("c", "a", "b"), Map.of(), NOW);
        assertEquals(List.of("c", "a", "b"), plan.stream().map(RunPlan.Planned::actionId).toList());
    }
}
