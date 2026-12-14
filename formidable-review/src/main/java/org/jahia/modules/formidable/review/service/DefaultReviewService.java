package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.engine.api.FormAction;
import org.jahia.modules.formidable.engine.api.FormActionException;
import org.jahia.modules.formidable.engine.api.SubmittedFile;
import org.jahia.modules.formidable.review.model.ActionOutcome;
import org.jahia.modules.formidable.review.model.ActionRun;
import org.jahia.modules.formidable.review.model.ActionState;
import org.jahia.modules.formidable.review.model.AnswerDetail;
import org.jahia.modules.formidable.review.model.AnswerPage;
import org.jahia.modules.formidable.review.model.ReviewNodes;
import org.jahia.modules.formidable.review.model.ReviewRefusal;
import org.jahia.modules.formidable.review.model.ReviewRules;
import org.jahia.modules.formidable.review.model.ReviewStatus;
import org.jahia.services.content.JCRCallback;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.content.JCRSessionFactory;
import org.jahia.services.content.JCRTemplate;
import org.jahia.services.content.decorator.JCRUserNode;
import org.jahia.services.usermanager.JahiaUser;
import org.jahia.services.usermanager.JahiaUserManagerService;
import org.jahia.utils.LanguageCodeConverters;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;
import org.osgi.service.component.annotations.ReferencePolicyOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.InvalidItemStateException;
import javax.jcr.NodeIterator;
import javax.jcr.RepositoryException;
import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The review service. Every call checks the site permission first ({@link ReviewPermission}), then reads the live
 * workspace in the caller's own session: a reviewer reaches the answers of a form only when he may read them in
 * Results (the reader role on the form, copied to its results entry). Only after that read succeeded does a system
 * session write the review fields and the run records, each value validated, with the username recorded (the
 * exception of CLAUDE.md rule 1 for a write on a node the user does not own). The actions on approval never get a
 * system session: each runs in a live session of the guest user.
 *
 * <p>Threading: a singleton. The actions of the form come from the {@link FormAction} services registered with the
 * engine, held in a copy-on-write list. Calls for one answer are serialised by a striped lock; the repository itself
 * stops two cluster nodes from running one action at once ({@link RunLog}).</p>
 */
@Component(service = ReviewService.class, immediate = true)
public class DefaultReviewService implements ReviewService {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultReviewService.class);
    private static final int ATTEMPTS = 2;
    private static final String LIVE = "live";

    /** Opens a session on the live workspace and runs a callback in it: the system's, the caller's or the guest's. */
    interface LiveSessions {
        /** A system session: only for the review fields and the run records, after the caller's read succeeded. */
        <T> T asSystem(Locale locale, JCRCallback<T> callback) throws RepositoryException;

        /** A session of the user who made the call: every read of an answer goes through it. */
        <T> T asCaller(Locale locale, JCRCallback<T> callback) throws RepositoryException;

        /** A session of the guest user: the one an action on approval gets. */
        <T> T asGuest(Locale locale, JCRCallback<T> callback) throws RepositoryException;
    }

    private final List<FormAction> handlers = new CopyOnWriteArrayList<>();
    private final ConcurrentHashMap<String, HeldLock> locks = new ConcurrentHashMap<>();
    private final ReviewPermission permission;
    private final LiveSessions sessions;
    private final Answers answers;
    private final RunLog runLog;
    private final ActionInvoker invoker;

    /** The service the OSGi container creates: the platform's permission check and sessions. */
    public DefaultReviewService() {
        this(ReviewPermission.platform(),
                new PlatformSessions(),
                new Answers(), new RunLog(), new ActionInvoker());
    }

    /** The sessions of the platform. */
    private static final class PlatformSessions implements LiveSessions {
        @Override
        public <T> T asSystem(Locale locale, JCRCallback<T> callback) throws RepositoryException {
            return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, LIVE, locale, callback);
        }

        @Override
        public <T> T asCaller(Locale locale, JCRCallback<T> callback) throws RepositoryException {
            JahiaUser caller = JCRSessionFactory.getInstance().getCurrentUser();
            if (caller == null) {
                throw ReviewRefusal.permissionDenied();
            }
            return JCRTemplate.getInstance().doExecute(caller, LIVE, locale, callback);
        }

        @Override
        public <T> T asGuest(Locale locale, JCRCallback<T> callback) throws RepositoryException {
            JCRUserNode guest = JahiaUserManagerService.getInstance().lookupUser(JahiaUserManagerService.GUEST_USERNAME);
            if (guest == null) {
                throw new RepositoryException("The guest user is not available");
            }
            JahiaUser guestUser = guest.getJahiaUser();
            JCRSessionFactory factory = JCRSessionFactory.getInstance();
            JahiaUser previous = factory.getCurrentUser();
            factory.setCurrentUser(guestUser);
            try {
                return JCRTemplate.getInstance().doExecute(guestUser, LIVE, locale, callback);
            } finally {
                factory.setCurrentUser(previous);
            }
        }
    }

    DefaultReviewService(ReviewPermission permission, LiveSessions sessions, Answers answers, RunLog runLog,
                         ActionInvoker invoker) {
        this.permission = permission;
        this.sessions = sessions;
        this.answers = answers;
        this.runLog = runLog;
        this.invoker = invoker;
    }

    /**
     * Registers an action the engine knows. Called by the container, for every {@link FormAction} service present
     * now or later.
     *
     * @param action the action
     */
    @Reference(cardinality = ReferenceCardinality.MULTIPLE, policy = ReferencePolicy.DYNAMIC,
            policyOption = ReferencePolicyOption.GREEDY)
    public void bindAction(FormAction action) {
        handlers.add(action);
    }

    /**
     * Forgets an action whose service went away.
     *
     * @param action the action
     */
    public void unbindAction(FormAction action) {
        handlers.remove(action);
    }

    @Override
    public boolean canReview(String siteKey) {
        try {
            return permission.mayReview(Inputs.siteKey(siteKey));
        } catch (ReviewRefusal e) {
            return false;
        }
    }

    @Override
    public AnswerPage answers(String siteKey, String formId, String status, Integer offset, Integer limit) {
        String site = Inputs.siteKey(siteKey);
        permission.requireReviewer(site);
        String form = Inputs.identifier(formId);
        ReviewStatus filter = Inputs.statusFilter(status).orElse(null);
        int first = Inputs.offset(offset);
        int size = Inputs.limit(limit);
        AnswerPage page = asCaller(null, session -> {
            JCRNodeWrapper entry = answers.resultsEntry(session, site, form);
            return entry == null ? null : answers.page(session, entry, filter, first, size);
        });
        if (page != null) {
            return page;
        }
        // The caller sees no entry: a form with no answer yet is empty, a form whose answers he may not read is denied.
        boolean hidden = Boolean.TRUE.equals(asSystem(null, session -> answers.resultsEntry(session, site, form) != null));
        if (hidden) {
            throw ReviewRefusal.permissionDenied();
        }
        Map<ReviewStatus, Long> zero = new java.util.EnumMap<>(ReviewStatus.class);
        for (ReviewStatus each : ReviewStatus.values()) {
            zero.put(each, 0L);
        }
        return new AnswerPage(0, zero, List.of());
    }

    @Override
    public List<ActionState> approvalActions(String siteKey, String formId) {
        String site = Inputs.siteKey(siteKey);
        permission.requireReviewer(site);
        String id = Inputs.identifier(formId);
        asCaller(null, session -> {
            if (answers.resultsEntry(session, site, id) == null) {
                throw ReviewRefusal.permissionDenied();
            }
            return Boolean.TRUE;
        });
        return asSystem(null, session -> actionStates(formOfSite(session, site, id)));
    }

    @Override
    public AnswerDetail answer(String siteKey, String answerId) {
        String site = Inputs.siteKey(siteKey);
        permission.requireReviewer(site);
        String id = Inputs.identifier(answerId);
        mayRead(site, id);
        return asSystem(null, session -> detail(answers.answer(session, site, id), null));
    }

    @Override
    public AnswerDetail assign(String siteKey, String answerId, String assignee) {
        String site = Inputs.siteKey(siteKey);
        permission.requireReviewer(site);
        String id = Inputs.identifier(answerId);
        String who = assignee == null || assignee.isBlank() ? null : Inputs.username(assignee);
        if (who != null && !permission.userMayReview(who, site)) {
            throw new ReviewRefusal("assigneeCannotReview", "This user cannot review the answers of the site");
        }
        mayRead(site, id);
        return locked(id, () -> asSystem(null, session -> {
            JCRNodeWrapper answer = answers.answer(session, site, id);
            ReviewStatus current = answers.status(answer);
            if (current.isDecided()) {
                throw decisionFinal(current);
            }
            answers.writeAssignment(answer, who, ReviewRules.afterAssignment(current, who != null));
            save(session);
            return detail(answer, null);
        }));
    }

    @Override
    public AnswerDetail decide(String siteKey, String answerId, String decision, String notes,
                               HttpServletRequest request) {
        String site = Inputs.siteKey(siteKey);
        String reviewer = permission.requireReviewer(site);
        Decision taken = new Decision(site, Inputs.identifier(answerId), Inputs.decision(decision), Inputs.notes(notes),
                reviewer);
        mayRead(site, taken.answerId());
        return locked(taken.answerId(), () -> {
            Locale locale = localeOf(site, taken.answerId());
            return asSystem(locale, session -> decideIn(session, taken, request, locale));
        });
    }

    /** A validated decision: the site, the answer, what is decided, the notes and who decides. */
    private record Decision(String site, String answerId, ReviewStatus wanted, String notes, String reviewer) {
    }

    private AnswerDetail decideIn(JCRSessionWrapper session, Decision taken, HttpServletRequest request, Locale locale)
            throws RepositoryException {
        for (int attempt = 1; ; attempt++) {
            JCRNodeWrapper answer = answers.answer(session, taken.site(), taken.answerId());
            ReviewStatus current = answers.status(answer);
            ReviewRules.Move move = ReviewRules.decide(current, taken.wanted());
            if (move == ReviewRules.Move.REFUSE) {
                throw decisionFinal(current);
            }
            if (move == ReviewRules.Move.ALREADY_DECIDED) {
                return detail(answer, null);
            }
            JCRNodeWrapper form = taken.wanted() == ReviewStatus.APPROVED ? requireForm(answer) : null;
            if (!saveDecision(session, answer, taken, attempt)) {
                continue;
            }
            String notice = form == null ? null
                    : runActions(new RunContext(session, answer, form, taken.site(), taken.reviewer(), request, locale));
            return detail(answer, notice);
        }
    }

    /** Writes and saves the decision; {@code false} when the answer changed under us and a second attempt is allowed. */
    private boolean saveDecision(JCRSessionWrapper session, JCRNodeWrapper answer, Decision taken, int attempt)
            throws RepositoryException {
        try {
            answers.writeDecision(answer, taken.wanted(), taken.notes(), taken.reviewer(), Instant.now());
            session.save();
            return true;
        } catch (InvalidItemStateException e) {
            session.refresh(false);
            if (attempt >= ATTEMPTS) {
                throw changedElsewhere();
            }
            return false;
        }
    }

    @Override
    public AnswerDetail retry(String siteKey, String answerId, HttpServletRequest request) {
        String site = Inputs.siteKey(siteKey);
        String reviewer = permission.requireReviewer(site);
        String id = Inputs.identifier(answerId);
        mayRead(site, id);
        return locked(id, () -> {
            Locale locale = localeOf(site, id);
            return asSystem(locale, session -> {
                JCRNodeWrapper answer = answers.answer(session, site, id);
                if (answers.status(answer) != ReviewStatus.APPROVED) {
                    throw new ReviewRefusal("onlyApprovedRetry", "Only an approved answer has actions to run again");
                }
                JCRNodeWrapper form = requireForm(answer);
                return detail(answer, runActions(new RunContext(session, answer, form, site, reviewer, request, locale)));
            });
        });
    }

    /** Everything a run of the actions on approval needs from the call. */
    private record RunContext(JCRSessionWrapper session, JCRNodeWrapper answer, JCRNodeWrapper form, String siteKey,
                              String reviewer, HttpServletRequest request, Locale locale) {
    }

    /** What follows one action: the next one may run, the run stops, or another call holds the action. */
    private enum Flow { CONTINUE, STOP, BUSY }

    /** The notice of a run that stopped because another reviewer's call holds an action. */
    static final String NOTICE_BUSY = "busy";

    /**
     * Runs the pending actions in list order and stops at the first that fails or is being run by another call.
     *
     * @return the notice for the reviewer ({@value #NOTICE_BUSY} when another call holds an action), or {@code null}
     */
    private String runActions(RunContext context) throws RepositoryException {
        List<JCRNodeWrapper> actions = actionNodes(context.form());
        List<String> ids = new ArrayList<>();
        for (JCRNodeWrapper action : actions) {
            ids.add(action.getIdentifier());
        }
        List<RunPlan.Planned> plan = RunPlan.plan(ids, runLog.read(context.answer()), Instant.now());
        StoredAnswer stored = new StoredAnswer();
        for (int i = 0; i < actions.size(); i++) {
            RunPlan.Planned planned = plan.get(i);
            if (planned.step() == RunPlan.Step.DONE) {
                continue;
            }
            Flow flow = planned.step() == RunPlan.Step.BUSY ? Flow.BUSY
                    : runOne(context, actions.get(i), planned.actionId(), stored);
            if (flow != Flow.CONTINUE) {
                return flow == Flow.BUSY ? NOTICE_BUSY : null;
            }
        }
        return null;
    }

    /** The values and files of the answer, read once and only when an action runs. */
    private final class StoredAnswer {
        private Map<String, List<String>> values;
        private List<SubmittedFile> files;

        void load(JCRNodeWrapper answer) throws RepositoryException, IOException {
            if (values == null) {
                values = answers.values(answer, 0);
                files = invoker.files(answer);
            }
        }
    }

    /** Carries the failure of an action out of the callback of a session, which declares no other checked exception. */
    private static final class ActionFailure extends RuntimeException {
        private static final long serialVersionUID = 1L;

        ActionFailure(FormActionException cause) {
            super(cause);
        }
    }

    /** Runs one action in its own session and records how it ended. */
    private Flow runOne(RunContext context, JCRNodeWrapper action, String actionId, StoredAnswer stored)
            throws RepositoryException {
        FormAction handler = handlerFor(action);
        String type = action.getPrimaryNodeTypeName();
        if (!runLog.begin(context.session(), context.answer(), actionId, type, title(action), context.reviewer(),
                Instant.now())) {
            return Flow.BUSY;
        }
        if (handler == null) {
            finish(context, actionId, ActionOutcome.ERROR, "noHandler", "No installed module runs actions of type " + type);
            return Flow.STOP;
        }
        try {
            stored.load(context.answer());
            runAsGuest(context, context.form().getIdentifier(), actionId, handler, stored);
            finish(context, actionId, ActionOutcome.SUCCESS, null, null);
            return Flow.CONTINUE;
        } catch (ReviewRefusal e) {
            finish(context, actionId, ActionOutcome.ERROR, e.code(), e.getMessage());
        } catch (FormActionException | IOException e) {
            LOG.warn("[formidable-review] Action {} failed for an answer of site {}: {}", type, context.siteKey(), e.toString());
            finish(context, actionId, ActionOutcome.ERROR, null, Inputs.message(e));
        } catch (javax.jcr.ItemNotFoundException | javax.jcr.PathNotFoundException | javax.jcr.AccessDeniedException e) {
            finish(context, actionId, ActionOutcome.ERROR, "guestCannotRead",
                    "The action or its form cannot be read as a visitor: the action cannot run on approval");
        } catch (RepositoryException e) {
            LOG.warn("[formidable-review] A repository call failed while running action {} for an answer of site {}: {}",
                    type, context.siteKey(), e.toString());
            finish(context, actionId, ActionOutcome.ERROR, null, "The action could not run: the repository failed");
        } catch (RuntimeException e) {
            LOG.warn("[formidable-review] Action {} failed unexpectedly for an answer of site {}", type, context.siteKey(), e);
            finish(context, actionId, ActionOutcome.ERROR, null, "Unexpected error: " + e.getClass().getSimpleName());
        }
        return Flow.STOP;
    }

    /**
     * Runs the action in a live session of the guest user, opened for this action alone (as the pipeline does for the
     * actions of a submission). The form and the action are read again in that session, so that the action sees what
     * a visitor sees; a failed action leaves nothing unsaved behind.
     */
    private void runAsGuest(RunContext context, String formId, String actionId, FormAction handler, StoredAnswer stored)
            throws FormActionException, RepositoryException {
        try {
            sessions.asGuest(context.locale(), guest -> {
                try {
                    JCRNodeWrapper form = guest.getNodeByIdentifier(formId);
                    JCRNodeWrapper action = guest.getNodeByIdentifier(actionId);
                    invoker.invoke(new ActionInvoker.Call(handler, action, form, guest, withoutReviewer(context.request()),
                            context.locale(), context.siteKey()), stored.values, stored.files);
                    return Boolean.TRUE;
                } catch (FormActionException e) {
                    guest.refresh(false);
                    throw new ActionFailure(e);
                } catch (RuntimeException e) {
                    guest.refresh(false);
                    throw e;
                }
            });
        } catch (ActionFailure e) {
            throw (FormActionException) e.getCause();
        }
    }

    /** The request an action sees: the reviewer's request with no session, principal or remote user, as a visitor's. */
    private static HttpServletRequest withoutReviewer(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        return new javax.servlet.http.HttpServletRequestWrapper(request) {
            @Override
            public javax.servlet.http.HttpSession getSession(boolean create) {
                return null;
            }

            @Override
            public javax.servlet.http.HttpSession getSession() {
                return null;
            }

            @Override
            public java.security.Principal getUserPrincipal() {
                return null;
            }

            @Override
            public String getRemoteUser() {
                return null;
            }
        };
    }

    private void finish(RunContext context, String actionId, ActionOutcome outcome, String key, String message)
            throws RepositoryException {
        runLog.finish(context.session(), context.answer(), actionId, outcome, key, message);
    }

    private AnswerDetail detail(JCRNodeWrapper answer, String notice) throws RepositoryException {
        JCRNodeWrapper form = formOf(answer);
        List<ActionState> states = new ArrayList<>();
        String problem = null;
        if (form == null) {
            problem = "formNotPublished";
        } else {
            Map<String, ActionRun> recorded = runLog.read(answer);
            for (ActionState state : actionStates(form)) {
                states.add(state.withRun(recorded.get(state.actionId())));
            }
        }
        return new AnswerDetail(answers.summary(answer, 0), answers.notes(answer), answers.fileNames(answer), states, problem, notice);
    }

    private List<ActionState> actionStates(JCRNodeWrapper form) throws RepositoryException {
        List<ActionState> states = new ArrayList<>();
        for (JCRNodeWrapper action : actionNodes(form)) {
            FormAction handler = handlerFor(action);
            String type = action.getPrimaryNodeTypeName();
            states.add(new ActionState(action.getIdentifier(), title(action), type,
                    handler != null && ActionInvoker.needsSensitiveValue(handler, action),
                    ActionInvoker.dependsOnSubmitter(type), handler != null, null));
        }
        return states;
    }

    private static List<JCRNodeWrapper> actionNodes(JCRNodeWrapper form) throws RepositoryException {
        List<JCRNodeWrapper> nodes = new ArrayList<>();
        if (!form.hasNode(ReviewNodes.APPROVAL_ACTIONS)) {
            return nodes;
        }
        NodeIterator children = form.getNode(ReviewNodes.APPROVAL_ACTIONS).getNodes();
        while (children.hasNext()) {
            JCRNodeWrapper child = (JCRNodeWrapper) children.nextNode();
            if (child.isNodeType("fmdbmix:formAction")) {
                nodes.add(child);
            }
        }
        return nodes;
    }

    private FormAction handlerFor(JCRNodeWrapper action) throws RepositoryException {
        String type = action.getPrimaryNodeTypeName();
        for (FormAction handler : handlers) {
            if (type.equals(handler.getNodeType())) {
                return handler;
            }
        }
        return null;
    }

    /** The name of an action node: the title Content Editor shows is a type label that depends on the session's locale. */
    private static String title(JCRNodeWrapper action) {
        return action.getName();
    }

    /** The form of an answer in live, or {@code null} when its results entry has none there. */
    private static JCRNodeWrapper formOf(JCRNodeWrapper answer) {
        try {
            javax.jcr.Node current = answer.getParent();
            while (current instanceof JCRNodeWrapper wrapper && !wrapper.isNodeType(ReviewNodes.FORM_RESULTS)) {
                current = wrapper.getParent();
            }
            if (current instanceof JCRNodeWrapper entry && entry.hasProperty(ReviewNodes.PARENT_FORM)) {
                return (JCRNodeWrapper) entry.getProperty(ReviewNodes.PARENT_FORM).getNode();
            }
        } catch (RepositoryException e) {
            LOG.debug("[formidable-review] The form of an answer is not in live: {}", e.toString());
        }
        return null;
    }

    private static JCRNodeWrapper requireForm(JCRNodeWrapper answer) {
        JCRNodeWrapper form = formOf(answer);
        if (form == null) {
            throw new ReviewRefusal("formNotPublished", "The form is not published: publish it, then approve the answer");
        }
        return form;
    }

    private JCRNodeWrapper formOfSite(JCRSessionWrapper session, String siteKey, String formId) throws RepositoryException {
        JCRNodeWrapper form;
        try {
            form = session.getNodeByIdentifier(formId);
        } catch (javax.jcr.ItemNotFoundException | javax.jcr.PathNotFoundException | javax.jcr.AccessDeniedException e) {
            throw ReviewRefusal.permissionDenied();
        }
        if (!form.isNodeType(ReviewNodes.FORM_ROOT) || !form.getPath().startsWith("/sites/" + siteKey + "/")) {
            throw ReviewRefusal.permissionDenied();
        }
        return form;
    }

    private Locale localeOf(String siteKey, String answerId) {
        return asSystem(null, session -> {
            JCRNodeWrapper answer = answers.answer(session, siteKey, answerId);
            String language = Answers.string(answer, "locale");
            return language == null || language.isBlank() ? Locale.ENGLISH : LanguageCodeConverters.languageCodeToLocale(language);
        });
    }

    private void save(JCRSessionWrapper session) throws RepositoryException {
        try {
            session.save();
        } catch (InvalidItemStateException e) {
            session.refresh(false);
            throw changedElsewhere();
        }
    }

    private static ReviewRefusal changedElsewhere() {
        return new ReviewRefusal("changedElsewhere", "The answer was changed by someone else: reload it and try again");
    }

    private static ReviewRefusal decisionFinal(ReviewStatus current) {
        return new ReviewRefusal("decisionFinal", "This answer is already " + current.value() + ": a decision is final",
                Map.of("status", current.value()));
    }

    /**
     * Reads the answer in the caller's own session: the proof that he may read it in Results. Refuses with the
     * generic denial when he cannot, so that the call never tells whether the answer exists.
     */
    private void mayRead(String site, String answerId) {
        asCaller(null, session -> answers.answer(session, site, answerId).getIdentifier());
    }

    private <T> T asSystem(Locale locale, JCRCallback<T> callback) {
        return run(sessions::asSystem, locale, callback);
    }

    private <T> T asCaller(Locale locale, JCRCallback<T> callback) {
        return run(sessions::asCaller, locale, callback);
    }

    /** A way to open a session on the live workspace. */
    private interface Opener {
        <T> T open(Locale locale, JCRCallback<T> callback) throws RepositoryException;
    }

    private <T> T run(Opener opener, Locale locale, JCRCallback<T> callback) {
        try {
            return opener.open(locale, callback);
        } catch (RepositoryException e) {
            LOG.warn("[formidable-review] A repository call failed: {}", e.toString());
            throw new ReviewRefusal("repository", "The review could not read or write the answers");
        }
    }

    /** The lock of one answer and the number of calls that hold or wait for it, so that the entry can be dropped. */
    private static final class HeldLock {
        private final ReentrantLock lock = new ReentrantLock();
        private int users;
    }

    /** Runs the work holding the lock of this answer alone: a slow action on one answer never delays another. */
    private <T> T locked(String answerId, java.util.function.Supplier<T> work) {
        HeldLock held = locks.compute(answerId, (key, current) -> {
            HeldLock next = current == null ? new HeldLock() : current;
            next.users++;
            return next;
        });
        held.lock.lock();
        try {
            return work.get();
        } finally {
            held.lock.unlock();
            locks.compute(answerId, (key, current) -> current == null || --current.users > 0 ? current : null);
        }
    }
}
