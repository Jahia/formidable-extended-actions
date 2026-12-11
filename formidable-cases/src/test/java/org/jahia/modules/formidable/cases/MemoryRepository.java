package org.jahia.modules.formidable.cases;

import org.jahia.modules.formidable.cases.CaseRecords.CaseRecord;
import org.jahia.modules.formidable.cases.CaseRecords.StepEntry;
import org.jahia.modules.formidable.cases.CaseRecords.Transition;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** An in-memory {@link CaseRepository} for the tests of the flow and of the notifications. */
class MemoryRepository implements CaseRepository {

    final Map<String, CaseRecord> cases = new LinkedHashMap<>();
    final Map<String, List<StepEntry>> steps = new LinkedHashMap<>();
    int sequence;
    java.util.concurrent.CyclicBarrier afterFind;

    @Override
    public CaseRecord create(String siteKey, CaseRecords.NewCase request, StepEntry first, Transition after)
            throws javax.jcr.RepositoryException {
        String ref = CaseRef.format(request.prefix(), 2026, ++sequence);
        CaseRecord theCase = new CaseRecord(ref, request.caseType(), request.applicant(), request.formTitle(), after.status(), after.currentStep(),
                after.waitingGroup(), after.waitingPage(), first.filledAt(), first.filledAt(), request.language());
        cases.put(ref, theCase);
        steps.computeIfAbsent(ref, k -> new ArrayList<>()).add(first);
        return theCase;
    }

    @Override
    public Optional<CaseRecord> find(String siteKey, String ref) {
        Optional<CaseRecord> found;
        synchronized (this) {
            found = Optional.ofNullable(cases.get(ref));
        }
        if (afterFind != null) {
            try {
                afterFind.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        return found;
    }

    @Override
    public synchronized boolean advance(String siteKey, String ref, int expectedStep, StepEntry entry, Transition after) {
        CaseRecord current = cases.get(ref);
        if (current == null || current.status().terminal() || current.currentStep() != expectedStep) {
            return false;
        }
        steps.get(ref).add(entry);
        cases.put(ref, new CaseRecord(ref, current.caseType(), current.applicant(), current.formTitle(), after.status(),
                after.currentStep(), after.waitingGroup(), after.waitingPage(), current.createdAt(), entry.filledAt(), current.language()));
        return true;
    }

    @Override
    public List<StepEntry> steps(String siteKey, String ref) {
        return steps.getOrDefault(ref, List.of());
    }

    @Override
    public List<CaseRecord> startedBy(String siteKey, String applicant, int limit) {
        return cases.values().stream().filter(c -> c.applicant().equals(applicant)).limit(limit).toList();
    }

    @Override
    public List<CaseRecord> waitingFor(String siteKey, Collection<String> groups, int limit) {
        return cases.values().stream().filter(c -> groups.contains(c.waitingGroup())).limit(limit).toList();
    }
}
