package org.jahia.modules.formidable.cases;

import org.jahia.modules.formidable.cases.CaseRecords.CaseRecord;
import org.jahia.modules.formidable.cases.CaseRecords.StepEntry;
import org.jahia.modules.formidable.engine.api.PageLinks;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.content.JCRTemplate;
import org.jahia.services.usermanager.JahiaUser;
import org.jahia.services.usermanager.JahiaUserManagerService;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.NodeIterator;
import javax.jcr.RepositoryException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * What the two views of the module show, decided on the server for the signed-in user of the request. The JSP prints the
 * model with its output escaped and decides nothing: every right is checked here, and the case reference the browser may
 * name ({@code ?case=}) is read with a strict pattern and checked against the user, the group and the step before a word
 * of the case is returned. A refusal looks the same whether the case does not exist or the user may not see it.
 *
 * <p>The views are never cached for another user (their {@code .properties} switch the cache off), and the model holds
 * no more than the user may read: the answers of a step only to the step's group when its action says so, and only to
 * the applicant when the step is shown to them.</p>
 *
 * <p>The model records carry {@code get}/{@code is} methods beside their accessors: the JSP expression language reads bean
 * properties and does not see a record's component methods.</p>
 *
 * <p>Threading: a stateless singleton; every call opens its own sessions.</p>
 */
@Component(service = CaseViews.class, immediate = true)
public class CaseViews {

    private static final String KEY_UNAVAILABLE = "summary.unavailable";
    private static final Logger log = LoggerFactory.getLogger(CaseViews.class);
    private static final int MAX_LABEL_NODES = 1000;
    private static final int DEFAULT_ROWS = 50;

    private CasesService service;
    private GroupDirectory directory;

    /** @param service settings and the repository */
    @Reference
    public void setService(CasesService service) {
        this.service = service;
    }

    /** @param directory users and groups */
    @Reference
    public void setDirectory(GroupDirectory directory) {
        this.directory = directory;
    }

    /** How the summary field renders. */
    public enum Kind {
        /** Nothing: step 1, which has no case yet. */
        NOTHING,
        /** The user may fill the step: the hidden reference, and the earlier steps when allowed. */
        ALLOWED,
        /** The user cannot fill this step on this case: a message, no hidden field. */
        REFUSED
    }

    /**
     * @param label  the field's label
     * @param value  the answers, joined with a comma and a space
     */
    public record Answer(String label, String value) {

        /** @return label, as a bean property for the JSP expression language */
        public String getLabel() {
            return label;
        }

        /** @return value, as a bean property for the JSP expression language */
        public String getValue() {
            return value;
        }
    }

    /**
     * One filled step as a user may read it.
     *
     * @param index    the position
     * @param by       who filled it
     * @param when     when, formatted
     * @param answers  the answers
     * @param decision the decision of an approval, translated, or empty
     * @param comment  the approver's reason, or empty
     */
    public record StepView(int index, String by, String when, List<Answer> answers, String decision, String comment) {

        /** @return index, as a bean property for the JSP expression language */
        public int getIndex() {
            return index;
        }

        /** @return by, as a bean property for the JSP expression language */
        public String getBy() {
            return by;
        }

        /** @return when, as a bean property for the JSP expression language */
        public String getWhen() {
            return when;
        }

        /** @return answers, as a bean property for the JSP expression language */
        public List<Answer> getAnswers() {
            return answers;
        }

        /** @return decision, as a bean property for the JSP expression language */
        public String getDecision() {
            return decision;
        }

        /** @return comment, as a bean property for the JSP expression language */
        public String getComment() {
            return comment;
        }
    }

    /**
     * The Case summary field.
     *
     * @param kind    how to render
     * @param ref     the reference to put in the hidden field, when {@code ALLOWED}
     * @param message the sentence to show, when {@code REFUSED}
     * @param heading the heading of the earlier steps
     * @param steps   the earlier steps the user may read
     */
    public record SummaryView(Kind kind, String ref, String message, String heading, List<StepView> steps) {

        /** @return kind, as a bean property for the JSP expression language */
        public Kind getKind() {
            return kind;
        }

        /** @return ref, as a bean property for the JSP expression language */
        public String getRef() {
            return ref;
        }

        /** @return message, as a bean property for the JSP expression language */
        public String getMessage() {
            return message;
        }

        /** @return heading, as a bean property for the JSP expression language */
        public String getHeading() {
            return heading;
        }

        /** @return steps, as a bean property for the JSP expression language */
        public List<StepView> getSteps() {
            return steps;
        }
    }

    /**
     * A line of a list of cases.
     *
     * @param ref    the reference
     * @param form   the form's title
     * @param status the state, translated
     * @param date   the last move, formatted
     * @param link   where to go, or empty
     */
    public record Row(String ref, String form, String status, String date, String link) {

        /** @return ref, as a bean property for the JSP expression language */
        public String getRef() {
            return ref;
        }

        /** @return form, as a bean property for the JSP expression language */
        public String getForm() {
            return form;
        }

        /** @return status, as a bean property for the JSP expression language */
        public String getStatus() {
            return status;
        }

        /** @return date, as a bean property for the JSP expression language */
        public String getDate() {
            return date;
        }

        /** @return link, as a bean property for the JSP expression language */
        public String getLink() {
            return link;
        }
    }

    /**
     * The detail of the applicant's own case.
     *
     * @param ref    the reference
     * @param status the state, translated
     * @param steps  the steps shown to the applicant
     */
    public record Detail(String ref, String status, List<StepView> steps) {

        /** @return ref, as a bean property for the JSP expression language */
        public String getRef() {
            return ref;
        }

        /** @return status, as a bean property for the JSP expression language */
        public String getStatus() {
            return status;
        }

        /** @return steps, as a bean property for the JSP expression language */
        public List<StepView> getSteps() {
            return steps;
        }
    }

    /**
     * The My applications component.
     *
     * @param signedIn    whether the user is signed in
     * @param mine        the cases the user started
     * @param waiting     the cases waiting for one of the user's groups
     * @param showWaiting whether the component lists them
     * @param detail      the detail of one of the user's own cases, or {@code null}
     * @param labels      the component's sentences, by key
     */
    public record ApplicationsView(boolean signedIn, List<Row> mine, List<Row> waiting, boolean showWaiting, Detail detail,
                                   Map<String, String> labels) {

        /** @return signedIn, as a bean property for the JSP expression language */
        public boolean isSignedIn() {
            return signedIn;
        }

        /** @return mine, as a bean property for the JSP expression language */
        public List<Row> getMine() {
            return mine;
        }

        /** @return waiting, as a bean property for the JSP expression language */
        public List<Row> getWaiting() {
            return waiting;
        }

        /** @return showWaiting, as a bean property for the JSP expression language */
        public boolean isShowWaiting() {
            return showWaiting;
        }

        /** @return detail, as a bean property for the JSP expression language */
        public Detail getDetail() {
            return detail;
        }

        /** @return labels, as a bean property for the JSP expression language */
        public Map<String, String> getLabels() {
            return labels;
        }
    }

    /**
     * @param locale the page's language
     * @param key    the key after {@code fmdbcs.}
     * @return the module's text, for a view that prints a sentence of its own
     */
    public String text(Locale locale, String key) {
        return Texts.of(locale, key);
    }

    /**
     * Decides what the Case summary field shows.
     *
     * @param request the page request (its {@code case} parameter names the case)
     * @param field   the field node being rendered
     * @param user    the user of the request
     * @param locale  the page's language
     * @return the model
     */
    public SummaryView summary(HttpServletRequest request, JCRNodeWrapper field, JahiaUser user, Locale locale) {
        try {
            String siteKey = field.getResolveSite().getSiteKey();
            Actor actor = directory.actorOf(user, siteKey);
            JCRNodeWrapper form = field;
            while (form != null && !form.isNodeType("fmdbmix:formRoot")) {
                form = form.getParent();
            }
            if (form == null) {
                return refused(locale, "summary.notInForm");
            }
            String formId = form.getIdentifier();
            return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, JcrCaseRepository.LIVE, locale,
                    session -> summaryIn(session, request, formId, siteKey, actor, locale));
        } catch (RepositoryException | RuntimeException e) {
            log.warn("[formidable-cases] The Case summary could not be built: nothing is shown.", e);
            return refused(locale, KEY_UNAVAILABLE);
        }
    }

    private SummaryView summaryIn(JCRSessionWrapper session, HttpServletRequest request, String formId, String siteKey,
                                  Actor actor, Locale locale) throws RepositoryException {
        Optional<JCRNodeWrapper> action = CaseFields.stepAction(session.getNodeByIdentifier(formId));
        if (action.isEmpty()) {
            return refused(locale, "summary.notConfigured");
        }
        StepConfig step = StepConfig.read(action.get());
        if (step.first()) {
            return new SummaryView(Kind.NOTHING, "", "", "", List.of());
        }
        if (!actor.signedIn()) {
            return refused(locale, "summary.signIn");
        }
        Optional<String> ref = CaseRef.parse(request.getParameter("case"));
        if (ref.isEmpty()) {
            return refused(locale, "summary.openFromList");
        }
        // one sentence for "not in the group", "no such case", "not at this step": the page tells nothing more
        if (!mayOpenStep(step, actor, siteKey)) {
            return refused(locale, KEY_UNAVAILABLE);
        }
        Optional<CaseRecord> found = service.repository().find(siteKey, ref.get());
        if (!caseIsOpenFor(found.orElse(null), step, actor)) {
            return refused(locale, KEY_UNAVAILABLE);
        }
        List<StepView> steps = new ArrayList<>();
        if (step.mayReadEarlier()) {
            for (StepEntry entry : service.repository().steps(siteKey, ref.get())) {
                if (entry.index() < step.stepIndex()) {
                    steps.add(stepView(session, entry, locale));
                }
            }
        }
        return new SummaryView(Kind.ALLOWED, ref.get(), "", Texts.of(locale, "summary.heading"), steps);
    }

    /**
     * The warning an editor sees in the edit view of the Case summary, so a misplaced or misconfigured action shows
     * before the form is published.
     *
     * @param field  the Case summary field node, in the editor's session
     * @param locale the page's language
     * @return the sentence, empty when the form's Case step action is the first action and its configuration is valid
     */
    public String authoringWarning(JCRNodeWrapper field, Locale locale) {
        try {
            JCRNodeWrapper form = field;
            while (form != null && !form.isNodeType("fmdbmix:formRoot")) {
                form = form.getParent();
            }
            return form == null ? "" : warningOf(CaseFields.stepAction(form), locale);
        } catch (RepositoryException | RuntimeException e) {
            log.debug("[formidable-cases] The authoring warning could not be computed.", e);
            return "";
        }
    }

    private static String warningOf(Optional<JCRNodeWrapper> action, Locale locale) throws RepositoryException {
        if (action.isEmpty()) {
            return Texts.of(locale, "summary.warn.noAction");
        }
        if (!CaseFields.isFirstAction(action.get())) {
            return Texts.of(locale, "summary.warn.notFirst");
        }
        String problem = StepConfig.read(action.get()).problem();
        return problem == null ? "" : Texts.of(locale, "summary.warn.problem") + problem;
    }

    /**
     * @param step    the step of the form
     * @param actor   the user
     * @param siteKey the site
     * @return whether the user may be shown anything for this step: a valid configuration and a member of the step's group
     */
    static boolean mayOpenStep(StepConfig step, Actor actor, String siteKey) {
        return step.problem() == null && actor.isMember(siteKey, step.group());
    }

    /**
     * The same conditions the submission checks, so the page shows nothing the action would refuse.
     *
     * @param found the case, {@code null} when there is none
     * @param step  the step of the form
     * @param actor the user
     * @return whether the case exists, is of the step's process, is not over, waits at this step and group, and the user
     *         is not its applicant when the step or the case status is an approval
     */
    static boolean caseIsOpenFor(CaseRecord found, StepConfig step, Actor actor) {
        return found != null && found.caseType().equals(step.caseType()) && !found.status().terminal()
                && found.currentStep() == step.stepIndex() && found.waitingGroup().equals(step.group())
                && !((step.approval() || found.status() == CaseStatus.WAITING_APPROVAL) && found.applicant().equals(actor.username()));
    }

    /**
     * @param found the case, {@code null} when there is none
     * @param actor the user
     * @return whether the case is the user's own: only then does the detail of a case open
     */
    static boolean isOwnCase(CaseRecord found, Actor actor) {
        return found != null && actor.signedIn() && found.applicant().equals(actor.username());
    }

    /**
     * Builds the My applications component for the user of the request.
     *
     * @param request     the page request ({@code case} names a case to open in detail)
     * @param response    the page response, for the page links
     * @param component   the component node
     * @param userSession the user's own live session, used to resolve the step pages: a page the user cannot read has no link
     * @param user        the user of the request
     * @param locale      the page's language
     * @return the model
     */
    public ApplicationsView applications(HttpServletRequest request, HttpServletResponse response, JCRNodeWrapper component,
                                         JCRSessionWrapper userSession, JahiaUser user, Locale locale) {
        Map<String, String> labels = new HashMap<>();
        for (String key : new String[]{"applications.mine", "applications.waiting", "applications.signIn", "applications.none",
                "applications.noneWaiting", "applications.reference", "applications.form", "applications.status",
                "applications.date", "applications.open", "applications.fill", "applications.detail", "applications.back",
                "applications.error", "summary.by"}) {
            labels.put(key, Texts.of(locale, key));
        }
        if (user == null || JahiaUserManagerService.isGuest(user)) {
            return new ApplicationsView(false, List.of(), List.of(), false, null, labels);
        }
        try {
            String siteKey = component.getResolveSite().getSiteKey();
            Actor actor = directory.actorOf(user, siteKey);
            if (!actor.signedIn()) {
                return new ApplicationsView(false, List.of(), List.of(), false, null, labels);
            }
            int rows = component.hasProperty("maxRows") ? (int) component.getProperty("maxRows").getLong() : DEFAULT_ROWS;
            boolean showWaiting = !component.hasProperty("showWaiting") || component.getProperty("showWaiting").getBoolean();
            List<Row> mine = new ArrayList<>();
            for (CaseRecord theCase : service.repository().startedBy(siteKey, actor.username(), rows)) {
                mine.add(row(theCase, locale, "?case=" + theCase.ref()));
            }
            List<Row> waiting = new ArrayList<>();
            if (showWaiting) {
                for (CaseRecord theCase : service.repository().waitingFor(siteKey, actor.groupNames(siteKey), rows)) {
                    if (theCase.applicant().equals(actor.username()) && theCase.status() == CaseStatus.WAITING_APPROVAL) {
                        continue;
                    }
                    waiting.add(row(theCase, locale, stepLink(userSession, request, response, theCase)));
                }
            }
            return new ApplicationsView(true, mine, waiting, showWaiting, detail(request, siteKey, actor, locale), labels);
        } catch (RepositoryException | RuntimeException e) {
            log.warn("[formidable-cases] The list of applications could not be built.", e);
            Map<String, String> failed = new HashMap<>(labels);
            failed.put("failed", "true");
            return new ApplicationsView(true, List.of(), List.of(), false, null, failed);
        }
    }

    private Detail detail(HttpServletRequest request, String siteKey, Actor actor, Locale locale) throws RepositoryException {
        Optional<String> ref = CaseRef.parse(request.getParameter("case"));
        if (ref.isEmpty()) {
            return null;
        }
        Optional<CaseRecord> found = service.repository().find(siteKey, ref.get());
        if (!isOwnCase(found.orElse(null), actor)) {
            return null;
        }
        List<StepEntry> entries = service.repository().steps(siteKey, ref.get());
        List<StepView> steps = JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, JcrCaseRepository.LIVE, locale, session -> {
            List<StepView> shown = new ArrayList<>();
            for (StepEntry entry : entries) {
                if (entry.applicantVisible()) {
                    shown.add(stepView(session, entry, locale));
                }
            }
            return shown;
        });
        return new Detail(found.get().ref(), Texts.of(locale, "status." + found.get().status().code()), steps);
    }

    private static Row row(CaseRecord theCase, Locale locale, String link) {
        return new Row(theCase.ref(), theCase.formTitle(), Texts.of(locale, "status." + theCase.status().code()),
                formatted(theCase.updatedAt(), locale), link);
    }

    private static String stepLink(JCRSessionWrapper userSession, HttpServletRequest request, HttpServletResponse response,
                                   CaseRecord theCase) {
        if (theCase.waitingPageId().isEmpty()) {
            return "";
        }
        try {
            JCRNodeWrapper page = userSession.getNodeByIdentifier(theCase.waitingPageId());
            return PageLinks.urlOf(page, request, response).flatMap(Links::pathOf).map(path -> path + "?case=" + theCase.ref())
                    .orElse("");
        } catch (RepositoryException | RuntimeException e) {
            // a page the user cannot read, or that is not published: the case is listed without a link
            return "";
        }
    }

    private StepView stepView(JCRSessionWrapper session, StepEntry entry, Locale locale) throws RepositoryException {
        Map<String, String> labels = labelsOf(session, entry.formId());
        List<Answer> answers = new ArrayList<>();
        for (Map.Entry<String, List<String>> value : entry.values().entrySet()) {
            answers.add(new Answer(labels.getOrDefault(value.getKey(), value.getKey()), String.join(", ", value.getValue())));
        }
        String decision = entry.decision().isEmpty() ? "" : Texts.of(locale, "decision." + entry.decision());
        return new StepView(entry.index(), entry.filledBy(), formatted(entry.filledAt(), locale), answers, decision,
                entry.comment());
    }

    /** The labels of a form's fields, by node name, read in the language of the session. */
    private static Map<String, String> labelsOf(JCRSessionWrapper session, String formId) throws RepositoryException {
        Map<String, String> labels = new LinkedHashMap<>();
        if (formId == null || formId.isEmpty()) {
            return labels;
        }
        try {
            JCRNodeWrapper form = session.getNodeByIdentifier(formId);
            if (form.hasNode("fields")) {
                collectLabels(form.getNode("fields"), labels, new int[]{MAX_LABEL_NODES});
            }
        } catch (javax.jcr.ItemNotFoundException e) {
            // the form was deleted: the field names stand in for the labels
            return labels;
        }
        return labels;
    }

    private static void collectLabels(JCRNodeWrapper node, Map<String, String> labels, int[] budget) throws RepositoryException {
        NodeIterator children = node.getNodes();
        while (children.hasNext() && budget[0] > 0) {
            JCRNodeWrapper child = (JCRNodeWrapper) children.nextNode();
            budget[0]--;
            if (child.hasProperty("jcr:title")) {
                String title = child.getProperty("jcr:title").getString();
                if (!title.isBlank()) {
                    labels.putIfAbsent(child.getName(), title);
                }
            }
            collectLabels(child, labels, budget);
        }
    }

    private static String formatted(java.time.Instant instant, Locale locale) {
        return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                .withLocale(locale == null ? Locale.ENGLISH : locale).withZone(ZoneId.systemDefault()).format(instant);
    }

    private static SummaryView refused(Locale locale, String key) {
        return new SummaryView(Kind.REFUSED, "", Texts.of(locale, key), "", List.of());
    }
}
