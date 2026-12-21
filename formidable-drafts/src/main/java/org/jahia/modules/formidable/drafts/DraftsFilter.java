package org.jahia.modules.formidable.drafts;

import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.render.RenderContext;
import org.jahia.services.render.Resource;
import org.jahia.services.render.filter.AbstractFilter;
import org.jahia.services.render.filter.RenderChain;
import org.jahia.services.render.filter.RenderFilter;
import org.json.JSONArray;
import org.json.JSONObject;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Adds the drafts to a rendered form whose {@code fmdbdrmix:drafts} mixin is on: after the form's HTML, a JSON block
 * ({@code <script type="application/json" data-fmdbdr="<form id>">}) with the options, the names of the fields a draft
 * may hold, the endpoint and the texts in the page's language, then the stylesheet and {@code formidable-drafts.js}.
 *
 * <p>Runs in preview and live (Page Builder shows the form as it is built), on forms of a site that has the module
 * enabled. The block depends on the form, the language and the settings, never on who views the page, so the output
 * is the same for every visitor and safe to cache. Thread-safe: no state.</p>
 */
@Component(service = RenderFilter.class, immediate = true)
public class DraftsFilter extends AbstractFilter {

    private static final Logger log = LoggerFactory.getLogger(DraftsFilter.class);
    private static final String ASSETS = "/modules/" + DraftServlet.MODULE;

    private final AtomicReference<DraftService> draftService = new AtomicReference<>();

    /** @param value the settings holder */
    @Reference
    public void setService(DraftService value) {
        draftService.set(value);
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
        // declare the drafts once, where the form itself is rendered: a form that is the page (its embed view, an .ajax
        // address) renders it again as an inner module, and a wrapper, an include or an option is not the form
        setSkipOnConfigurations("page,include,wrapper,option");
    }

    @Override
    public String execute(String previousOut, RenderContext renderContext, Resource resource, RenderChain chain) {
        if (renderContext.isEditMode()) {
            return previousOut;
        }
        try {
            JCRNodeWrapper form = resource.getNode();
            if (!form.isNodeType(DraftServlet.MIXIN)
                    || !form.getResolveSite().getInstalledModulesWithAllDependencies().contains(DraftServlet.MODULE)) {
                return previousOut;
            }
            boolean browser = DraftServlet.flag(form, "browserDrafts");
            boolean server = DraftServlet.flag(form, "serverDrafts");
            if (!browser && !server) {
                return previousOut;
            }
            String context = renderContext.getRequest().getContextPath();
            JSONObject config = configOf(form, browser, server, renderContext.getMainResourceLocale(), context);
            // JSON inside a script element: a "<" could close it
            String json = config.toString().replace("<", "\\u003c");
            return previousOut + "<script type=\"application/json\" data-fmdbdr=\"" + form.getIdentifier() + "\">" + json + "</script>"
                    + "<link rel=\"stylesheet\" href=\"" + context + ASSETS + "/javascript/formidable-drafts.css\">"
                    + "<script src=\"" + context + ASSETS + "/javascript/formidable-drafts.js\" defer></script>";
        } catch (RepositoryException e) {
            log.warn("Drafts not added to form {}", resource.getNodePath(), e);
            return previousOut;
        }
    }

    private JSONObject configOf(JCRNodeWrapper form, boolean browser, boolean server, Locale locale, String context)
            throws RepositoryException {
        DraftSettings settings = draftService.get().settings();
        JSONObject messages = new JSONObject();
        for (String key : Texts.SCRIPT_KEYS) {
            messages.put(key, Texts.of(locale, key));
        }
        return new JSONObject()
                .put("formId", form.getIdentifier())
                .put("endpoint", context + "/modules" + DraftServlet.ALIAS)
                .put("browser", browser)
                .put("server", server)
                .put("guest", DraftServlet.flag(form, "guestDrafts"))
                .put("fields", new JSONArray(FormFields.draftable(form)))
                .put("fileFields", new JSONArray(FormFields.files(form)))
                .put("retentionDays", settings.retentionDays())
                .put("lang", locale == null ? "en" : locale.getLanguage())
                .put("messages", messages);
    }
}
