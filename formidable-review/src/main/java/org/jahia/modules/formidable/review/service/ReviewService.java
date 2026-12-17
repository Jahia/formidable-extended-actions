package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.ActionState;
import org.jahia.modules.formidable.review.model.AnswerDetail;
import org.jahia.modules.formidable.review.model.AnswerPage;
import org.jahia.modules.formidable.review.model.ReviewRefusal;

import javax.servlet.http.HttpServletRequest;
import java.util.List;

/**
 * The review of the answers of Formidable forms: list them by status, assign them, approve or reject them, and run
 * the form's actions on approval for the approved ones.
 *
 * <p>Who may call: every method checks, on the site node and with the calling user, that the caller holds the
 * {@code formidableReviewResults} permission, and refuses with {@link ReviewRefusal} otherwise. Answers live in the
 * live workspace and are read in the caller's own session, so a reviewer reaches only the answers he may read in
 * Results. The review fields are written by a system session once that read succeeded, with the caller's username
 * recorded as the reviewer. The actions on approval run in a live session of the guest user, never a system one.</p>
 *
 * <p>Threading: a singleton shared by every request; it keeps no per-request state. Concurrent calls for one answer
 * are serialised, so an approval never runs the actions twice.</p>
 */
public interface ReviewService {

    /**
     * Whether the calling user may review on the site. Never throws: a guest, a missing site and a missing
     * permission all answer {@code false}.
     *
     * @param siteKey the site key
     * @return the answer for the calling user
     */
    boolean canReview(String siteKey);

    /**
     * One page of the answers of a form, newest first, with the number of answers in each status.
     *
     * @param siteKey the site key
     * @param formId  the identifier of the form
     * @param status  {@code new}, {@code inReview}, {@code approved} or {@code rejected}; {@code null} for all
     * @param offset  the first answer of the page (0 when {@code null})
     * @param limit   the size of the page (25 when {@code null}, at most 100)
     * @return the page; empty when the form has no stored answer
     * @throws ReviewRefusal when the caller may not review on the site or an argument is invalid
     */
    AnswerPage answers(String siteKey, String formId, String status, Integer offset, Integer limit);

    /**
     * The actions on approval of a form, in order, as a reviewer should know them before approving: which ones ask
     * for a value that is never stored.
     *
     * @param siteKey the site key
     * @param formId  the identifier of the form
     * @return the actions; empty when the form has none
     * @throws ReviewRefusal when the caller may not review on the site or the form is not one of the site
     */
    List<ActionState> approvalActions(String siteKey, String formId);

    /**
     * One answer in full with the actions on approval and what they did for it.
     *
     * @param siteKey  the site key
     * @param answerId the identifier of the answer
     * @return the answer
     * @throws ReviewRefusal when the caller may not review on the site or the answer is not one of the site
     */
    AnswerDetail answer(String siteKey, String answerId);

    /**
     * Assigns an answer to a reviewer, or releases it. A new answer becomes {@code inReview}.
     *
     * @param siteKey  the site key
     * @param answerId the identifier of the answer
     * @param assignee the username of a user who may review on the site; {@code null} or empty releases the answer
     * @return the answer after the change
     * @throws ReviewRefusal when the caller may not review, the answer is decided, or the assignee cannot review
     */
    AnswerDetail assign(String siteKey, String answerId, String assignee);

    /**
     * Approves or rejects an answer. An approval runs the actions on approval, in order, with the stored values, and
     * stops at the first one that fails (the reviewer can retry). Approving an approved answer again, or rejecting a
     * rejected one, changes nothing and runs nothing; the other decision is refused, a decision being final.
     *
     * @param siteKey  the site key
     * @param answerId the identifier of the answer
     * @param decision {@code approved} or {@code rejected}
     * @param notes    the reviewer's notes, at most 4000 characters; may be {@code null}
     * @param request  the request of the call, handed to the actions that read one
     * @return the answer after the decision, with what each action did
     * @throws ReviewRefusal when the caller may not review, an argument is invalid, the decision is refused, or the
     *                       form is not published (an approval needs it)
     */
    AnswerDetail decide(String siteKey, String answerId, String decision, String notes, HttpServletRequest request);

    /**
     * Runs again the actions of an approved answer that have not succeeded: the failed ones and those after the
     * failure. An action that succeeded is never run again.
     *
     * @param siteKey  the site key
     * @param answerId the identifier of the answer
     * @param request  the request of the call
     * @return the answer after the run
     * @throws ReviewRefusal when the caller may not review or the answer is not approved
     */
    AnswerDetail retry(String siteKey, String answerId, HttpServletRequest request);
}
