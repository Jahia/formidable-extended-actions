package org.jahia.modules.formidable.cases;

import org.jahia.modules.formidable.cases.CaseRecords.CaseRecord;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The guards the two views apply before they show anything: the same conditions the submission checks. */
class CaseViewsGuardsTest {

    private final StepConfig approval = new StepConfig("loan", "LN", 2, "managers", "operations", "p", false, true, false,
            true, "decision", "why");
    private final Actor manager = new Actor("boss", Set.of("/groups/managers"));

    private static CaseRecord caseAt(String type, CaseStatus status, int step, String group, String applicant) {
        return new CaseRecord("LN-2026-000001", type, applicant, "Loan", status, step, group, "", Instant.EPOCH, Instant.EPOCH, "en");
    }

    @Test
    void aMemberOfTheGroupMayOpenTheStep() {
        assertTrue(CaseViews.mayOpenStep(approval, manager, "shop"));
    }

    @Test
    void anOutsiderAGuestAndABrokenConfigurationOpenNothing() {
        assertFalse(CaseViews.mayOpenStep(approval, new Actor("mallory", Set.of("/groups/users")), "shop"));
        assertFalse(CaseViews.mayOpenStep(approval, new Actor(null, Set.of("/groups/managers")), "shop"), "a guest is nobody");
        StepConfig noGroup = new StepConfig("loan", "LN", 2, "", "", "", false, false, false, false, "", "");
        assertFalse(CaseViews.mayOpenStep(noGroup, manager, "shop"), "a later step with no group is a misconfiguration");
    }

    @Test
    void theApplicantDoesNotSeeTheirCaseWaitingForAnApprovalWhateverTheStepFlag() {
        StepConfig unflagged = new StepConfig("loan", "LN", 2, "managers", "operations", "p", false, true, false, false, "", "");
        assertFalse(CaseViews.caseIsOpenFor(caseAt("loan", CaseStatus.WAITING_APPROVAL, 2, "managers", "boss"), unflagged, manager));
    }

    @Test
    void theCaseMustBeOpenAtThisStepForThisGroup() {
        assertTrue(CaseViews.caseIsOpenFor(caseAt("loan", CaseStatus.WAITING_APPROVAL, 2, "managers", "alice"), approval, manager));
        assertFalse(CaseViews.caseIsOpenFor(null, approval, manager), "no such case");
        assertFalse(CaseViews.caseIsOpenFor(caseAt("other", CaseStatus.WAITING_APPROVAL, 2, "managers", "alice"), approval, manager),
                "a case of another process");
        assertFalse(CaseViews.caseIsOpenFor(caseAt("loan", CaseStatus.APPROVED, 2, "managers", "alice"), approval, manager),
                "a finished case");
        assertFalse(CaseViews.caseIsOpenFor(caseAt("loan", CaseStatus.IN_PROGRESS, 3, "managers", "alice"), approval, manager),
                "a case at another step");
        assertFalse(CaseViews.caseIsOpenFor(caseAt("loan", CaseStatus.WAITING_APPROVAL, 2, "operations", "alice"), approval, manager),
                "a case waiting for another group");
    }

    @Test
    void anApplicantDoesNotSeeTheirOwnCaseOnTheApprovalPage() {
        CaseRecord own = caseAt("loan", CaseStatus.WAITING_APPROVAL, 2, "managers", "boss");
        assertFalse(CaseViews.caseIsOpenFor(own, approval, manager));
        StepConfig plain = new StepConfig("loan", "LN", 2, "managers", "operations", "p", false, true, false, false, "", "");
        assertFalse(CaseViews.caseIsOpenFor(own, plain, manager), "a case waiting for an approval excludes its applicant");
        CaseRecord working = caseAt("loan", CaseStatus.IN_PROGRESS, 2, "managers", "boss");
        assertTrue(CaseViews.caseIsOpenFor(working, plain, manager), "a plain step does not exclude the applicant");
    }

    @Test
    void theDetailOpensOnlyForTheApplicant() {
        CaseRecord theCase = caseAt("loan", CaseStatus.COMPLETED, 3, "", "alice");
        assertTrue(CaseViews.isOwnCase(theCase, new Actor("alice", Set.of())));
        assertFalse(CaseViews.isOwnCase(theCase, new Actor("alice2", Set.of())));
        assertFalse(CaseViews.isOwnCase(theCase, manager));
        assertFalse(CaseViews.isOwnCase(theCase, new Actor(null, Set.of())), "a guest");
        assertFalse(CaseViews.isOwnCase(null, new Actor("alice", Set.of())));
    }
}
