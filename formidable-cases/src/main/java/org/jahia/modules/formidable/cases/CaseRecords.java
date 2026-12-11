package org.jahia.modules.formidable.cases;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** The data shapes the store hands around: a case, one of its steps, and what is written for a step. */
public final class CaseRecords {

    private CaseRecords() {
    }

    /**
     * A case to create.
     *
     * @param prefix    a valid reference prefix
     * @param caseType  the process
     * @param applicant the user name of whoever starts it
     * @param formTitle the title of the step 1 form
     * @param language  the language tag of the submission, kept for the applicant's later mails (may be empty)
     */
    public record NewCase(String prefix, String caseType, String applicant, String formTitle, String language) {
    }

    /**
     * A stored case.
     *
     * @param ref           the reference, the node name
     * @param caseType      the process
     * @param applicant     the user name of whoever started it
     * @param formTitle     the title of the form of step 1, as it was when the case started
     * @param status        the state
     * @param currentStep   the step that is next to be filled, the last step's when the case is over
     * @param waitingGroup  the group the case waits for, empty when it is over
     * @param waitingPageId the identifier of the page of the step it waits for, or empty
     * @param createdAt     when it started
     * @param updatedAt     when it last moved
     * @param language      the language tag of the submission that started the case, empty when unknown (the applicant's mails use it)
     */
    public record CaseRecord(String ref, String caseType, String applicant, String formTitle, CaseStatus status,
                             int currentStep, String waitingGroup, String waitingPageId, Instant createdAt,
                             Instant updatedAt, String language) {
    }

    /**
     * A step to write.
     *
     * @param index            the step's position
     * @param filledBy         the user name of who filled it
     * @param filledAt         when
     * @param formId           the identifier of the form
     * @param values           the answers, by field name
     * @param decision         {@code approve} or {@code reject} for an approval, empty otherwise
     * @param comment          the approver's reason, may be empty
     * @param applicantVisible whether the applicant may read the answers
     */
    public record StepEntry(int index, String filledBy, Instant filledAt, String formId,
                            Map<String, List<String>> values, String decision, String comment, boolean applicantVisible) {
    }

    /**
     * What a submission does to a case: its state afterwards.
     *
     * @param status       the new state
     * @param currentStep  the step that is next to be filled, the last step's when the case is over
     * @param waitingGroup the group it waits for, empty when it is over
     * @param waitingPage  the identifier of the page of that step, or empty
     */
    public record Transition(CaseStatus status, int currentStep, String waitingGroup, String waitingPage) {
    }
}
