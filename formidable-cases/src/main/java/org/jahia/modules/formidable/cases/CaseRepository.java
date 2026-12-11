package org.jahia.modules.formidable.cases;

import org.jahia.modules.formidable.cases.CaseRecords.CaseRecord;
import org.jahia.modules.formidable.cases.CaseRecords.NewCase;
import org.jahia.modules.formidable.cases.CaseRecords.StepEntry;
import org.jahia.modules.formidable.cases.CaseRecords.Transition;

import javax.jcr.RepositoryException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Where the cases live. Every method answers for one site. The implementation reads and writes with the system
 * session: the caller has already decided that the user may, so nothing here checks a user.
 *
 * <p>Implementations are stateless singletons and thread-safe.</p>
 */
public interface CaseRepository {

    /**
     * Creates a case with its first step and gives it the next reference of the year.
     *
     * @param siteKey the form's site
     * @param request what to create
     * @param first   the first step
     * @param after   the state after step 1
     * @return the new case
     * @throws RepositoryException when the repository refuses the write
     */
    CaseRecord create(String siteKey, NewCase request, StepEntry first, Transition after) throws RepositoryException;

    /**
     * @param siteKey the site
     * @param ref     a valid reference
     * @return the case, or empty when there is none
     * @throws RepositoryException when the repository cannot be read
     */
    Optional<CaseRecord> find(String siteKey, String ref) throws RepositoryException;

    /**
     * Writes a step and moves the case, in one save, only while the case is still at {@code expectedStep} and not over.
     *
     * @param siteKey      the site
     * @param ref          a valid reference
     * @param expectedStep the step the case must be at
     * @param entry        the step to write
     * @param after        the state after it
     * @return false when the case is not at that step any more (another user filled it first)
     * @throws RepositoryException when the repository refuses the write
     */
    boolean advance(String siteKey, String ref, int expectedStep, StepEntry entry, Transition after)
            throws RepositoryException;

    /**
     * @param siteKey the site
     * @param ref     a valid reference
     * @return the steps filled so far, in order
     * @throws RepositoryException when the repository cannot be read
     */
    List<StepEntry> steps(String siteKey, String ref) throws RepositoryException;

    /**
     * @param siteKey   the site
     * @param applicant a user name
     * @param limit     the most cases to return
     * @return the cases that user started, newest first
     * @throws RepositoryException when the query fails
     */
    List<CaseRecord> startedBy(String siteKey, String applicant, int limit) throws RepositoryException;

    /**
     * @param siteKey the site
     * @param groups  group names
     * @param limit   the most cases to return
     * @return the cases waiting for one of those groups, newest first
     * @throws RepositoryException when the query fails
     */
    List<CaseRecord> waitingFor(String siteKey, Collection<String> groups, int limit) throws RepositoryException;
}
