package org.jahia.modules.formidable.review.render;

import org.jahia.modules.formidable.review.model.ReviewNodes;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.render.RenderContext;
import org.jahia.services.render.RenderException;
import org.jahia.services.render.RenderService;
import org.jahia.services.render.Resource;
import org.jahia.services.render.filter.AbstractFilter;
import org.jahia.services.render.filter.RenderChain;
import org.jahia.services.render.filter.RenderFilter;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;

/**
 * Shows a form's <b>Actions on approval</b> in the Page Builder, under the form, as Formidable shows the form's own
 * actions. The form's view renders only its {@code actions} list, so without this filter the list this module adds
 * ({@code approvalActions}) is reachable from the content tree only.
 *
 * <p>Edit mode only: in preview and live the output is left as it is, and nothing of the zone reaches visitors. The
 * filter renders the form a second time with the view {@code hidden.approvalZone} of the mixin, which includes the list
 * with a {@code template:module} tag: the list gets its own Page Builder box, so its create button adds an action to
 * the list (a placeholder resolves against the nearest box), and each action keeps its own card. That second render
 * passes through this filter too and is left as it is. The filter runs inside the output cache (priority 20, after
 * Jahia's cache filters at 16 and 16.5).
 *
 * <p>Stateless and thread-safe: each call works on the request's render context only.
 */
@Component(service = RenderFilter.class, immediate = true)
public class ApprovalActionsZoneFilter extends AbstractFilter {

    /** The view of the form, declared on the approval mixin, that includes the zone. */
    static final String VIEW = "hidden.approvalZone";

    private static final String APPROVAL_MIXIN = "fmdbrvmix:approvalActions";

    private static final Logger log = LoggerFactory.getLogger(ApprovalActionsZoneFilter.class);

    /** Applies to the HTML rendering of forms that have the approval switch on. */
    @Activate
    public void activate() {
        setPriority(20);
        setApplyOnNodeTypes(APPROVAL_MIXIN);
        setApplyOnTemplateTypes("html");
        setSkipOnConfigurations("include,wrapper,option");
    }

    /**
     * Appends the zone to the form's output in edit mode.
     *
     * @param previousOut    the form's output
     * @param renderContext  the request's render context
     * @param resource       the form being rendered
     * @param chain          the filter chain
     * @return the form's output followed by the zone, or the output unchanged outside edit mode, for a form without
     * the list, or when the list cannot be rendered (logged)
     */
    @Override
    public String execute(String previousOut, RenderContext renderContext, Resource resource, RenderChain chain) {
        if (previousOut == null || !renderContext.isEditMode() || VIEW.equals(resource.getTemplate())) {
            return previousOut;
        }
        JCRNodeWrapper form = resource.getNode();
        try {
            if (form == null || !form.hasNode(ReviewNodes.APPROVAL_ACTIONS)) {
                return previousOut;
            }
            Resource zone = new Resource(form, "html", VIEW, Resource.CONFIGURATION_MODULE);
            String out = render(zone, renderContext);
            return out == null ? previousOut : previousOut + out;
        } catch (RepositoryException | RenderException e) {
            log.warn("[formidable-review] Could not show the actions on approval of {}: {}", form.getPath(), e.getMessage());
            return previousOut;
        }
    }

    /**
     * Renders a resource through the render service; a seam for the tests.
     *
     * @param zone          the form, with the zone's view
     * @param renderContext the request's render context
     * @return the rendered markup
     * @throws RenderException when the view fails
     */
    String render(Resource zone, RenderContext renderContext) throws RenderException {
        return RenderService.getInstance().render(zone, renderContext);
    }
}
