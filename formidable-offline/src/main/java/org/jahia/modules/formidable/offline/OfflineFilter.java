package org.jahia.modules.formidable.offline;

import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.render.RenderContext;
import org.jahia.services.render.Resource;
import org.jahia.services.render.filter.AbstractFilter;
import org.jahia.services.render.filter.RenderChain;
import org.jahia.services.render.filter.RenderFilter;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Makes a rendered form available offline when its {@code fmdboffmix:offline} mixin is on: after the form's HTML, a JSON
 * block ({@code <script type="application/json" data-fmdboff="<form id>">}) with the options, the names of the fields never
 * kept in the browser, the worker's and the endpoint's addresses and the texts in the page's language, then the
 * stylesheet and {@code formidable-offline.js}.
 *
 * <p>Adds the block in <b>live</b> only (never in preview: a worker registered from a preview page would keep it), on forms
 * of a site that has the module enabled, and only on a form that requires sign-in and has no CAPTCHA ({@link OfflineRules}).
 * In edit mode it adds only an authoring note when the form cannot be offline. The work is in {@link OfflineBlock}.
 * Thread-safe: no state.</p>
 */
@Component(service = RenderFilter.class, immediate = true)
public class OfflineFilter extends AbstractFilter {

    private static final Logger log = LoggerFactory.getLogger(OfflineFilter.class);

    private final AtomicReference<OfflineService> offlineService = new AtomicReference<>();

    /** @param value the settings holder */
    @Reference
    public void setService(OfflineService value) {
        offlineService.set(value);
    }

    @Override
    public boolean equals(Object other) {
        return super.equals(other);
    }

    @Override
    public int hashCode() {
        return super.hashCode();
    }

    /** Sets the filter on every form, for HTML renderings. */
    @Activate
    public void activate() {
        setPriority(10);
        setApplyOnNodeTypes("fmdbmix:formRoot");
        setApplyOnTemplateTypes("html");
        // declare the offline support once, where the form itself is rendered: a form that is the page (its embed view, an
        // .ajax address) renders it again as an inner module, and a wrapper, an include or an option is not the form
        setSkipOnConfigurations("page,include,wrapper,option");
    }

    @Override
    public String execute(String previousOut, RenderContext renderContext, Resource resource, RenderChain chain) {
        try {
            JCRNodeWrapper form = resource.getNode();
            OfflineBlock.Mode mode = OfflineBlock.Mode.OTHER;
            if (renderContext.isEditMode()) {
                mode = OfflineBlock.Mode.EDIT;
            } else if (renderContext.isLiveMode()) {
                mode = OfflineBlock.Mode.LIVE;
            }
            if (!form.isNodeType(OfflineServlet.MIXIN)) {
                return previousOut;
            }
            boolean enabled = form.getResolveSite().getInstalledModulesWithAllDependencies().contains(OfflineServlet.MODULE);
            return OfflineBlock.render(previousOut, form, mode, enabled, renderContext.getMainResourceLocale(),
                    renderContext.getRequest().getContextPath(), offlineService.get().settings());
        } catch (RepositoryException e) {
            log.warn("Offline support not added to form {}", resource.getNodePath(), e);
            return previousOut;
        }
    }
}
