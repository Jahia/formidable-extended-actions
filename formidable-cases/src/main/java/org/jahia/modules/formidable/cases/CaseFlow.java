package org.jahia.modules.formidable.cases;

import org.jahia.modules.formidable.cases.CaseRecords.CaseRecord;
import org.jahia.modules.formidable.cases.CaseRecords.NewCase;
import org.jahia.modules.formidable.cases.CaseRecords.StepEntry;
import org.jahia.modules.formidable.cases.CaseRecords.Transition;

import javax.jcr.RepositoryException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The rules of a step, with no platform class in them: who may fill it, which case it works on, where the case goes next.
 * The Case step action calls it with the facts it read from the platform (the user and the groups, the step's published
 * configuration, the values the engine accepted) and a {@link CaseRepository}.
 *
 * <p>The order of the checks is part of the security model: the user and the group are checked before any case is looked
 * up, so a user outside the group learns nothing about whether a reference exists (403 either way); a user inside it is
 * told 404 for a reference that is not there or belongs to another process, and 409 for a case that is not at this step.
 * The repository is trusted with what this class decided: it checks nothing about users.</p>
 *
 * <p>Threading: stateless apart from the per-user limiter, which synchronises itself.</p>
 */
public final class CaseFlow {

    private final CaseRepository repository;
    private final Clock clock;
    private final RateLimiter creations;

    /**
     * @param repository where the cases live
     * @param clock      the time source
     */
    public CaseFlow(CaseRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
        this.creations = new RateLimiter(clock, Duration.ofHours(1));
    }

    /**
     * One submission of a step.
     *
     * @param siteKey       the key of the form's site
     * @param step          the step's published configuration
     * @param actor         the user
     * @param caseRef       the reference the browser sent in the Case summary field, {@code null} when absent; ignored on step 1
     * @param caseField     the name of the Case summary field, dropped from the stored answers; may be empty on step 1
     * @param values        the accepted values of the fields that are not sensitive, by field name
     * @param formId        the identifier of the form
     * @param formTitle     the form's title
     * @param language      the language tag of the submission, may be empty
     */
    public record Submission(String siteKey, StepConfig step, Actor actor, String caseRef, String caseField,
                             Map<String, List<String>> values, String formId, String formTitle, String language) {
    }

    /**
     * What a submission did.
     *
     * @param caseRecord the case after the step
     * @param entry      the step written
     * @param created    whether the step started the case
     */
    public record Outcome(CaseRecord caseRecord, StepEntry entry, boolean created) {
    }

    /**
     * Checks the submission and writes the step.
     *
     * @param submission what the engine accepted
     * @param settings   the limits
     * @return what was done
     * @throws Refusal             when the submission must be refused: the status says why (403, 404, 409, 400, 413, 429, 500)
     * @throws RepositoryException when the repository fails
     */
    public Outcome submit(Submission submission, CasesSettings settings) throws Refusal, RepositoryException {
        StepConfig step = submission.step();
        String problem = step.problem();
        if (problem != null) {
            throw Refusal.misconfigured("the Case step action cannot run: " + problem);
        }
        Actor actor = submission.actor();
        if (!actor.signedIn()) {
            throw Refusal.forbidden("a guest cannot fill a case step");
        }
        if (!step.group().isEmpty() && !actor.isMember(submission.siteKey(), step.group())) {
            throw Refusal.forbidden("the user is not in the group of the step");
        }
        String decision = decisionOf(step, submission.values());
        String comment = commentOf(step, submission.values(), settings);
        Map<String, List<String>> kept = keptValues(submission, settings);
        Instant now = clock.instant();
        StepEntry entry = new StepEntry(step.stepIndex(), actor.username(), now, submission.formId(), kept, decision,
                comment, step.first() || step.shownToApplicant());
        Transition after = transition(step, decision);
        if (step.first()) {
            if (!creations.hasRoom(actor.username(), settings.casesPerUserPerHour())) {
                throw Refusal.tooMany("the user started too many cases this hour");
            }
            String formTitle = submission.formTitle() == null ? "" : submission.formTitle();
            CaseRecord created = repository.create(submission.siteKey(), new NewCase(step.refPrefix(), step.caseType(),
                    actor.username(), formTitle, submission.language()), entry, after);
            creations.count(actor.username());
            return new Outcome(created, entry, true);
        }
        return later(submission, entry, after);
    }

    private Outcome later(Submission submission, StepEntry entry, Transition after) throws Refusal, RepositoryException {
        StepConfig step = submission.step();
        Optional<String> ref = CaseRef.parse(submission.caseRef());
        if (ref.isEmpty()) {
            throw Refusal.invalid("the submission names no case");
        }
        Optional<CaseRecord> found = repository.find(submission.siteKey(), ref.get());
        if (found.isEmpty() || !found.get().caseType().equals(step.caseType())) {
            throw Refusal.notFound("no such case for this process");
        }
        CaseRecord current = found.get();
        if (current.status().terminal() || current.currentStep() != step.stepIndex()) {
            throw Refusal.conflict("the case is not at this step");
        }
        if (!current.waitingGroup().equals(step.group())) {
            throw Refusal.conflict("the case waits for another group");
        }
        if ((step.approval() || current.status() == CaseStatus.WAITING_APPROVAL)
                && current.applicant().equals(submission.actor().username())) {
            throw Refusal.forbidden("an applicant cannot approve their own case");
        }
        if (!repository.advance(submission.siteKey(), ref.get(), step.stepIndex(), entry, after)) {
            throw Refusal.conflict("another user filled the step first");
        }
        CaseRecord moved = new CaseRecord(current.ref(), current.caseType(), current.applicant(), current.formTitle(),
                after.status(), after.currentStep(), after.waitingGroup(), after.waitingPage(), current.createdAt(),
                entry.filledAt(), current.language());
        return new Outcome(moved, entry, false);
    }

    /**
     * Where the case goes once this step is filled.
     *
     * @param step     the step
     * @param decision {@code approve} or {@code reject} for an approval, empty otherwise
     * @return the state after the step
     */
    static Transition transition(StepConfig step, String decision) {
        if (step.approval() && StepConfig.REJECT.equals(decision)) {
            return new Transition(CaseStatus.REJECTED, step.stepIndex(), "", "");
        }
        if (step.last()) {
            return new Transition(step.approval() ? CaseStatus.APPROVED : CaseStatus.COMPLETED, step.stepIndex(), "", "");
        }
        return new Transition(step.nextIsApproval() ? CaseStatus.WAITING_APPROVAL : CaseStatus.IN_PROGRESS,
                step.stepIndex() + 1, step.nextGroup(), step.nextPageId());
    }

    private static String decisionOf(StepConfig step, Map<String, List<String>> values) throws Refusal {
        if (!step.approval()) {
            return "";
        }
        String decision = firstAnswer(values.get(step.decisionField()));
        if (!StepConfig.APPROVE.equals(decision) && !StepConfig.REJECT.equals(decision)) {
            throw Refusal.invalid("the decision is neither approve nor reject");
        }
        return decision;
    }

    private static String commentOf(StepConfig step, Map<String, List<String>> values, CasesSettings settings) throws Refusal {
        if (!step.approval() || step.commentField().isEmpty()) {
            return "";
        }
        String comment = firstAnswer(values.get(step.commentField()));
        if (comment.length() > settings.maxValueLength()) {
            throw Refusal.tooLarge("the comment is longer than the limit");
        }
        return comment;
    }

    private static String firstAnswer(List<String> answers) {
        if (answers == null) {
            return "";
        }
        return answers.stream().filter(v -> v != null && !v.isBlank()).map(String::trim).findFirst().orElse("");
    }

    private static List<String> nonBlank(List<String> values, CasesSettings settings) throws Refusal {
        List<String> answers = new ArrayList<>();
        for (String value : values) {
            if (value == null || value.isBlank()) {
                continue;
            }
            if (value.length() > settings.maxValueLength()) {
                throw Refusal.tooLarge("an answer is longer than the limit");
            }
            answers.add(value);
        }
        return answers;
    }

    /** The answers a step keeps: the declared ones the engine accepted, minus the case field and the decision, blanks dropped. */
    private static Map<String, List<String>> keptValues(Submission submission, CasesSettings settings) throws Refusal {
        StepConfig step = submission.step();
        Map<String, List<String>> kept = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> field : submission.values().entrySet()) {
            String name = field.getKey();
            if (name.equals(submission.caseField()) || (step.approval()
                    && (name.equals(step.decisionField()) || name.equals(step.commentField())))) {
                continue;
            }
            List<String> answers = nonBlank(field.getValue(), settings);
            if (!answers.isEmpty()) {
                kept.put(name, List.copyOf(answers));
            }
        }
        if (kept.size() > settings.maxFields()) {
            throw Refusal.tooLarge("more answers than the limit");
        }
        return kept;
    }
}
