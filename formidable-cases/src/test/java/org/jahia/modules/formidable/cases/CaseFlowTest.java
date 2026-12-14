package org.jahia.modules.formidable.cases;

import org.jahia.modules.formidable.cases.CaseFlow.Outcome;
import org.jahia.modules.formidable.cases.CaseFlow.Submission;
import org.jahia.modules.formidable.cases.CaseRecords.CaseRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.jcr.RepositoryException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rules of a step: who may fill it, which case it works on, where the case goes next. */
class CaseFlowTest {

    private static final String SITE = "shop";
    private static final CasesSettings SETTINGS = CasesSettings.DEFAULTS;

    private MemoryRepository repository;
    private CaseFlow flow;

    // step 1: any signed-in user starts; step 2: approval by "managers"; step 3: "operations", the last one
    private final StepConfig first = new StepConfig("loan", "LN", 1, "", "managers", "page-2", true, false, false, false, "", "");
    private final StepConfig approval = new StepConfig("loan", "LN", 2, "managers", "operations", "page-3", false, true, false,
            true, "decision", "why");
    private final StepConfig last = new StepConfig("loan", "LN", 3, "operations", "", "", false, true, true, false, "", "");

    private final Actor alice = new Actor("alice", Set.of("/groups/users"));
    private final Actor boss = new Actor("boss", Set.of("/groups/managers"));
    private final Actor clerk = new Actor("clerk", Set.of("/sites/shop/groups/operations"));
    @Test
    void theApplicantCannotApproveWhenTheApprovalStepForgotItsFlag() throws Exception {
        // step 1 announces an approval, but step 2 was saved without "Approval step"
        StepConfig unflagged = new StepConfig("loan", "LN", 2, "managers", "operations", "page-3", false, true, false,
                false, "", "");
        Actor bossWhoApplies = new Actor("boss", Set.of("/groups/managers"));
        String ref = flow.submit(submission(first, bossWhoApplies, null, Map.of()), SETTINGS).caseRecord().ref();
        Refusal refusal = assertThrows(Refusal.class, () -> flow.submit(submission(unflagged, bossWhoApplies, ref, Map.of()), SETTINGS));
        assertEquals(403, refusal.status());
    }

    private final Actor stranger = new Actor("mallory", Set.of("/groups/users", "/groups/marketing"));

    @BeforeEach
    void setUp() {
        repository = new MemoryRepository();
        flow = new CaseFlow(repository, Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneOffset.UTC));
    }

    private Submission submission(StepConfig step, Actor actor, String ref, Map<String, List<String>> values) {
        return new Submission(SITE, step, actor, ref, "caseRef", values, "form-" + step.stepIndex(), "Loan request", "fr");
    }

    private String start() throws Exception {
        return flow.submit(submission(first, alice, null, Map.of("amount", List.of("1000"))), SETTINGS).caseRecord().ref();
    }

    @Test
    void stepOneCreatesTheCaseWaitingForTheApproval() throws Exception {
        Outcome outcome = flow.submit(submission(first, alice, null, Map.of("amount", List.of("1000"), "iban", List.of(" "))), SETTINGS);
        assertTrue(outcome.created());
        CaseRecord theCase = outcome.caseRecord();
        assertEquals("LN-2026-000001", theCase.ref());
        assertEquals("alice", theCase.applicant());
        assertEquals(CaseStatus.WAITING_APPROVAL, theCase.status());
        assertEquals(2, theCase.currentStep());
        assertEquals("managers", theCase.waitingGroup());
        assertEquals(Map.of("amount", List.of("1000")), outcome.entry().values(), "a blank answer is dropped");
        assertTrue(outcome.entry().applicantVisible(), "step 1 is always shown to the applicant");
    }

    @Test
    void aGuestIsRefusedBeforeAnythingElse() {
        Refusal refusal = assertThrows(Refusal.class,
                () -> flow.submit(submission(first, new Actor(null, Set.of()), null, Map.of()), SETTINGS));
        assertEquals(403, refusal.status());
        assertTrue(repository.cases.isEmpty());
    }

    @Test
    void theApproverApprovesAndTheCaseMovesToTheDepartment() throws Exception {
        String ref = start();
        Outcome outcome = flow.submit(submission(approval, boss, ref,
                Map.of("decision", List.of("approve"), "why", List.of("fine"), "caseRef", List.of(ref), "note", List.of("ok"))), SETTINGS);
        assertEquals(CaseStatus.IN_PROGRESS, outcome.caseRecord().status());
        assertEquals(3, outcome.caseRecord().currentStep());
        assertEquals("operations", outcome.caseRecord().waitingGroup());
        assertEquals("approve", outcome.entry().decision());
        assertEquals("fine", outcome.entry().comment());
        assertEquals(Map.of("note", List.of("ok")), outcome.entry().values(),
                "the case field, the decision and the comment are not kept among the answers");
        assertFalse(outcome.entry().applicantVisible());
    }

    @Test
    void aRejectionEndsTheCase() throws Exception {
        String ref = start();
        Outcome outcome = flow.submit(submission(approval, boss, ref, Map.of("decision", List.of("reject"))), SETTINGS);
        assertEquals(CaseStatus.REJECTED, outcome.caseRecord().status());
        assertEquals("", outcome.caseRecord().waitingGroup());
        Refusal again = assertThrows(Refusal.class, () -> flow.submit(submission(last, clerk, ref, Map.of()), SETTINGS));
        assertEquals(409, again.status(), "a finished case takes no more steps");
    }

    @Test
    void theLastStepCompletesTheCase() throws Exception {
        String ref = start();
        flow.submit(submission(approval, boss, ref, Map.of("decision", List.of("approve"))), SETTINGS);
        Outcome outcome = flow.submit(submission(last, clerk, ref, Map.of("done", List.of("yes"))), SETTINGS);
        assertEquals(CaseStatus.COMPLETED, outcome.caseRecord().status());
        assertTrue(outcome.caseRecord().status().terminal());
        assertEquals(3, repository.steps(SITE, ref).size());
    }

    @Test
    void anApprovalAsTheLastStepEndsApproved() {
        StepConfig onlyApproval = new StepConfig("loan", "LN", 2, "managers", "", "", false, false, false, true, "decision", "");
        assertEquals(CaseStatus.APPROVED, CaseFlow.transition(onlyApproval, "approve").status());
        assertEquals(CaseStatus.REJECTED, CaseFlow.transition(onlyApproval, "reject").status());
    }

    @Test
    void aUserOutsideTheGroupIsRefusedWhateverTheCase() throws Exception {
        String ref = start();
        Refusal real = assertThrows(Refusal.class, () -> flow.submit(submission(approval, stranger, ref,
                Map.of("decision", List.of("approve"))), SETTINGS));
        Refusal unknown = assertThrows(Refusal.class, () -> flow.submit(submission(approval, stranger, "LN-2026-999999",
                Map.of("decision", List.of("approve"))), SETTINGS));
        assertEquals(403, real.status());
        assertEquals(403, unknown.status(), "the answer does not tell whether the reference exists");
        assertEquals(CaseStatus.WAITING_APPROVAL, repository.cases.get(ref).status());
    }

    @Test
    void theApplicantCannotApproveTheirOwnCase() throws Exception {
        Actor bossWhoApplies = new Actor("boss", Set.of("/groups/managers"));
        String ref = flow.submit(submission(first, bossWhoApplies, null, Map.of()), SETTINGS).caseRecord().ref();
        Refusal refusal = assertThrows(Refusal.class, () -> flow.submit(submission(approval, boss, ref,
                Map.of("decision", List.of("approve"))), SETTINGS));
        assertEquals(403, refusal.status());
    }

    @Test
    void aStepRefusesACaseThatIsNotAtThatStep() throws Exception {
        String ref = start();
        Refusal early = assertThrows(Refusal.class, () -> flow.submit(submission(last, clerk, ref, Map.of()), SETTINGS));
        assertEquals(409, early.status(), "the department cannot jump ahead of the approval");
    }

    @Test
    void aStepRefusesACaseOfAnotherProcess() throws Exception {
        String ref = start();
        StepConfig otherProcess = new StepConfig("holiday", "LN", 2, "managers", "", "", false, false, false, true, "decision", "");
        Refusal refusal = assertThrows(Refusal.class, () -> flow.submit(submission(otherProcess, boss, ref,
                Map.of("decision", List.of("approve"))), SETTINGS));
        assertEquals(404, refusal.status());
    }

    @Test
    void aMissingOrMalformedReferenceIsABadRequest() {
        assertEquals(400, assertThrows(Refusal.class, () -> flow.submit(submission(approval, boss, null,
                Map.of("decision", List.of("approve"))), SETTINGS)).status());
        assertEquals(400, assertThrows(Refusal.class, () -> flow.submit(submission(approval, boss, "../../x",
                Map.of("decision", List.of("approve"))), SETTINGS)).status());
    }

    @Test
    void theDecisionMustBeApproveOrReject() throws Exception {
        String ref = start();
        Refusal refusal = assertThrows(Refusal.class, () -> flow.submit(submission(approval, boss, ref,
                Map.of("decision", List.of("maybe"))), SETTINGS));
        assertEquals(400, refusal.status());
        assertEquals(CaseStatus.WAITING_APPROVAL, repository.cases.get(ref).status());
    }

    /**
     * Two approvers submit the same step at the same time. A barrier in the repository's {@code find} holds both of them
     * after the flow's own checks, so each has seen the case at step 2 before either writes; the repository's
     * check-and-write (under its lock) must then let exactly one through and refuse the other with 409.
     */
    @Test
    void ofTwoApproversAtTheSameTimeExactlyOneWins() throws Exception {
        String ref = start();
        repository.afterFind = new java.util.concurrent.CyclicBarrier(2);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> approve = () -> {
                try {
                    flow.submit(submission(approval, boss, ref, Map.of("decision", List.of("approve"))), SETTINGS);
                    return 200;
                } catch (Refusal refusal) {
                    return refusal.status();
                }
            };
            List<java.util.concurrent.Future<Integer>> results = pool.invokeAll(List.of(approve, approve));
            List<Integer> statuses = new java.util.ArrayList<>();
            for (java.util.concurrent.Future<Integer> result : results) {
                statuses.add(result.get(10, java.util.concurrent.TimeUnit.SECONDS));
            }
            java.util.Collections.sort(statuses);
            assertEquals(List.of(200, 409), statuses);
            assertEquals(2, repository.steps.get(ref).size(), "step 1 and one step 2 only");
            assertEquals(3, repository.cases.get(ref).currentStep());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aCaseWaitingForAnotherGroupIsNotFilledByThisStep() throws Exception {
        String ref = start();
        StepConfig otherGroup = new StepConfig("loan", "LN", 2, "auditors", "", "", false, false, false, true, "decision", "");
        Actor auditor = new Actor("aud", Set.of("/groups/auditors"));
        assertEquals(409, assertThrows(Refusal.class, () -> flow.submit(submission(otherGroup, auditor, ref,
                Map.of("decision", List.of("approve"))), SETTINGS)).status());
    }

    @Test
    void aMisconfiguredStepRefusesEverything() {
        StepConfig noGroup = new StepConfig("loan", "LN", 2, "", "", "", false, false, false, false, "", "");
        assertEquals(500, assertThrows(Refusal.class, () -> flow.submit(submission(noGroup, boss, "LN-2026-000001", Map.of()),
                SETTINGS)).status(), "a later step with no group would let any signed-in user fill it");
        StepConfig noType = new StepConfig("", "LN", 1, "", "", "", false, false, false, false, "", "");
        assertEquals(500, assertThrows(Refusal.class, () -> flow.submit(submission(noType, alice, null, Map.of()), SETTINGS)).status());
    }

    @Test
    void limitsOnTheAnswersAreEnforced() {
        CasesSettings tight = new CasesSettings("", 50, 20, 5, 2);
        assertEquals(413, assertThrows(Refusal.class, () -> flow.submit(submission(first, alice, null,
                Map.of("a", List.of("123456"))), tight)).status());
        assertEquals(413, assertThrows(Refusal.class, () -> flow.submit(submission(first, alice, null,
                Map.of("a", List.of("1"), "b", List.of("2"), "c", List.of("3"))), tight)).status());
    }

    @Test
    void aUserCannotStartMoreCasesThanTheHourlyLimit() throws Exception {
        CasesSettings one = new CasesSettings("", 50, 1, 100, 10);
        flow.submit(submission(first, alice, null, Map.of()), one);
        assertEquals(429, assertThrows(Refusal.class, () -> flow.submit(submission(first, alice, null, Map.of()), one)).status());
        flow.submit(submission(first, new Actor("bob", Set.of()), null, Map.of()), one);
    }

    @Test
    void aStepWithNoNextGroupCompletesAtOnce() throws Exception {
        StepConfig single = new StepConfig("note", "NT", 1, "", "", "", false, false, false, false, "", "");
        Outcome outcome = flow.submit(submission(single, alice, null, Map.of()), SETTINGS);
        assertEquals(CaseStatus.COMPLETED, outcome.caseRecord().status());
        assertEquals(1, outcome.caseRecord().currentStep());
    }

    @Test
    void repositoryFailuresPropagate() {
        CaseRepository broken = new MemoryRepository() {
            @Override
            public CaseRecord create(String siteKey, CaseRecords.NewCase request,
                                     CaseRecords.StepEntry first, CaseRecords.Transition after) throws RepositoryException {
                throw new RepositoryException("down");
            }
        };
        CaseFlow failing = new CaseFlow(broken, Clock.systemUTC());
        assertThrows(RepositoryException.class, () -> failing.submit(submission(first, alice, null, Map.of()), SETTINGS));
    }

    @Test
    void aFailedCreationDoesNotUseUpTheQuota() {
        CasesSettings one = new CasesSettings("", 50, 1, 10_000, 300);
        CaseRepository broken = new MemoryRepository() {
            @Override
            public CaseRecord create(String siteKey, CaseRecords.NewCase request,
                                     CaseRecords.StepEntry first, CaseRecords.Transition after) throws RepositoryException {
                throw new RepositoryException("down");
            }
        };
        CaseFlow failing = new CaseFlow(broken, Clock.systemUTC());
        for (int i = 0; i < 3; i++) {
            assertThrows(RepositoryException.class, () -> failing.submit(submission(first, alice, null, Map.of()), one));
        }
        // the same user, same limit of one: the first success is still allowed, the second is not
        CaseFlow working = new CaseFlow(new MemoryRepository(), Clock.systemUTC());
        assertTrue(assertDoesNotThrowOutcome(working, one).created());
        assertEquals(429, assertThrows(Refusal.class, () -> working.submit(submission(first, alice, null, Map.of()), one)).status());
    }

    private Outcome assertDoesNotThrowOutcome(CaseFlow target, CasesSettings settings) {
        try {
            return target.submit(submission(first, alice, null, Map.of()), settings);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void theCaseKeepsTheLanguageOfTheSubmission() throws Exception {
        assertEquals("fr", repository.cases.get(start()).language());
    }
}
