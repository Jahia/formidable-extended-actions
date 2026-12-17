package org.jahia.modules.formidable.cases;

import org.jahia.modules.formidable.cases.CaseFlow.Outcome;
import org.jahia.modules.formidable.cases.CaseFlow.Submission;
import org.jahia.modules.formidable.engine.api.ContextualFormAction;
import org.jahia.modules.formidable.engine.api.FormAction;
import org.jahia.modules.formidable.engine.api.FormActionContext;
import org.jahia.modules.formidable.engine.api.FormActionException;
import org.jahia.modules.formidable.engine.api.FormActionResult;
import org.jahia.modules.formidable.engine.api.PageLinks;
import org.jahia.services.content.JCRNodeWrapper;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import java.util.Map;
import java.util.Optional;

/**
 * The "Case step" form action ({@code fmdbcs:caseStepAction}): one form of a multi-party process. Step 1 creates the case;
 * a later step checks on the server that the user is in the step's group and that the case is at that step, writes what
 * the step's answers hold, moves the case and mails the next group. A refusal stops the submission (the engine answers
 * the status the refusal carries) and nothing is written.
 *
 * <p><b>Where the user comes from.</b> The case is never named by the page: the browser sends a reference in the Case
 * summary field, the only thing that travels, and this action trusts nothing but what it reads here: the user of the
 * visitor's own live session ({@link FormActionContext#session()}), the step's published configuration, and the case it
 * reads from the repository. {@link CaseFlow} holds the rules.</p>
 *
 * <p><b>It must be the first action of the form</b>: the actions run in list order, and a refusal only stops those after
 * it, so a Save to JCR above it would keep a submission this action refuses. A form where it is not first refuses every
 * submission (500, logged). <b>Sensitive fields</b> are never handed to it ({@link #sensitiveFieldsConsumed} is the
 * default, none), so no password is stored in a case; files are not stored either.</p>
 *
 * <p>Threading: a stateless singleton; everything comes from the {@link FormActionContext}.</p>
 */
@Component(service = FormAction.class)
public class CaseStepAction implements ContextualFormAction {

    private static final Logger log = LoggerFactory.getLogger(CaseStepAction.class);
    static final String MODULE_ID = "formidable-cases";

    private CasesService service;
    private GroupDirectory directory;
    private CaseNotifier notifier;

    /** @param service settings and flow */
    @Reference
    public void setService(CasesService service) {
        this.service = service;
    }

    /** @param directory users and groups */
    @Reference
    public void setDirectory(GroupDirectory directory) {
        this.directory = directory;
    }

    /** @param notifier the e-mails */
    @Reference
    public void setNotifier(CaseNotifier notifier) {
        this.notifier = notifier;
    }

    @Override
    public String getNodeType() {
        return StepConfig.NODE_TYPE;
    }

    @Override
    public FormActionResult execute(FormActionContext context) throws FormActionException {
        try {
            return run(context);
        } catch (Refusal refusal) {
            throw refused(refusal);
        } catch (RepositoryException e) {
            throw FormActionException.serverError("the case step could not be recorded", e);
        }
    }

    private FormActionResult run(FormActionContext context) throws Refusal, RepositoryException {
        JCRNodeWrapper action = context.actionNode();
        JCRNodeWrapper form = context.formNode();
        if (form == null) {
            throw Refusal.misconfigured("the submitted form is not known to the action");
        }
        if (!form.getResolveSite().getInstalledModulesWithAllDependencies().contains(MODULE_ID)) {
            throw Refusal.forbidden("the module is not enabled on the form's site");
        }
        if (!CaseFields.isFirstAction(action)) {
            throw Refusal.misconfigured("the Case step action is not the first action of the form");
        }
        StepConfig step = StepConfig.read(action);
        String caseField = CaseFields.summaryFieldName(form).orElse("");
        if (!step.first() && caseField.isEmpty()) {
            throw Refusal.misconfigured("the form of a later step has no Case summary field");
        }
        Actor actor = directory.actorOf(context.session() == null ? null : context.session().getUser(), context.siteKey());
        String formTitle = form.hasProperty("jcr:title") ? form.getProperty("jcr:title").getString() : form.getName();
        // only the values the engine accepted and did not set apart: a sensitive value is not in this map
        Map<String, java.util.List<String>> values = context.parameters();
        Submission submission = new Submission(context.siteKey(), step, actor, step.first() ? null : context.parameter(caseField),
                caseField, values, form.getIdentifier(), formTitle, context.locale() == null ? "" : context.locale().toLanguageTag());
        Outcome outcome = service.flow().submit(submission, service.settings());
        notifyBestEffort(context, action, outcome);
        String key = messageKey(outcome, step);
        return FormActionResult.showMessage(Texts.fill(Texts.of(context.locale(), key),
                Map.of("reference", outcome.caseRecord().ref())));
    }

    private void notifyBestEffort(FormActionContext context, JCRNodeWrapper action, Outcome outcome) {
        try {
            CasesSettings settings = service.settings();
            Optional<String> path = Optional.empty();
            if (!settings.linkOrigin().isEmpty() && !outcome.caseRecord().status().terminal()) {
                path = nextPagePath(context, action);
            }
            notifier.afterStep(context.siteKey(), context.locale(), settings, outcome.caseRecord(), path);
        } catch (RuntimeException e) {
            log.warn("[formidable-cases] The e-mails of a step could not be sent: the step is recorded all the same.", e);
        }
    }

    /** The path of the next step's page; empty (mails without a link) when the page was deleted or cannot be resolved. */
    private static Optional<String> nextPagePath(FormActionContext context, JCRNodeWrapper action) {
        try {
            if (!action.hasProperty("nextStepPage")) {
                return Optional.empty();
            }
            JCRNodeWrapper page = (JCRNodeWrapper) action.getProperty("nextStepPage").getNode();
            return PageLinks.urlOf(page, context.request(), context.response()).flatMap(Links::pathOf);
        } catch (RepositoryException | RuntimeException e) {
            log.warn("[formidable-cases] The next step's page could not be resolved: the e-mails carry no link.", e);
            return Optional.empty();
        }
    }

    private static String messageKey(Outcome outcome, StepConfig step) {
        if (outcome.created()) {
            return "submitted";
        }
        return step.approval() ? "decisionRecorded" : "stepRecorded";
    }

    private FormActionException refused(Refusal refusal) {
        log.warn("[formidable-cases] A case step was refused ({}): {}", refusal.status(), refusal.getMessage());
        return new FormActionException("case step refused: " + refusal.getMessage(), refusal.status());
    }
}
