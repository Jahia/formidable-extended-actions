package org.jahia.modules.formidable.drafts;

import org.jahia.services.SpringContextSingleton;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionFactory;
import org.jahia.services.render.URLResolver;
import org.jahia.services.render.URLResolverFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.PropertyIterator;
import javax.jcr.RepositoryException;
import javax.servlet.http.HttpServletRequest;
import java.util.Optional;

/**
 * Decides which page path may go into an e-mailed resume link. The path comes from the browser ({@code
 * location.pathname}) and is trusted for nothing but as a lookup key: it is accepted only when Jahia's own URL resolver
 * maps it, in the <em>live</em> workspace and for the <em>caller's own</em> rights, to a page ({@code jnt:page}) of the
 * form's site that <b>holds</b> the form (the form is below the page) or <b>references</b> it (a form reference on the
 * page, as Formidable places a form on a page). Anything else, a page of another site, a page that does not show the
 * form, a path that resolves to nothing, is refused, so the link can only lead to a page where the draft is restored.
 *
 * <p>Stateless; thread-safe.</p>
 */
final class PageResolver {

    private static final Logger log = LoggerFactory.getLogger(PageResolver.class);
    private static final String PAGE = "jnt:page";
    private static final String RENDER_LIVE = "/render/live";
    private static final String CMS = "/cms/";

    private PageResolver() {
    }

    /**
     * The path info Jahia's URL resolver expects for a public page path: {@code /render/live/<language>/...}.
     *
     * @param pathname    the path as the browser reports it, with the context path if any
     * @param contextPath the web application's context path, {@code ""} for the root
     * @return the path info
     */
    static String pathInfoOf(String pathname, String contextPath) {
        String path = pathname;
        if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath + "/")) {
            path = path.substring(contextPath.length());
        }
        return path.startsWith(CMS) ? path.substring(CMS.length() - 1) : RENDER_LIVE + path;
    }

    /**
     * @param req      the request, for the server name and the context path
     * @param pathname the path the browser sent
     * @param formId   the form's identifier
     * @param siteKey  the form's site
     * @return the path, when it is a page of that site that holds or references the form; empty otherwise
     * @throws RepositoryException when the repository cannot be read
     */
    static Optional<String> resolve(HttpServletRequest req, String pathname, String formId, String siteKey)
            throws RepositoryException {
        Optional<String> syntax = ResumeLink.pathOf(pathname);
        if (syntax.isEmpty()) {
            return Optional.empty();
        }
        JCRNodeWrapper page;
        try {
            URLResolverFactory factory = (URLResolverFactory) SpringContextSingleton.getBean("urlResolverFactory");
            URLResolver resolver = factory.createURLResolver(pathInfoOf(pathname, req.getContextPath()), req.getServerName(),
                    DraftStore.LIVE, req);
            page = resolver.getNode();
        } catch (RepositoryException | RuntimeException e) {
            log.debug("[formidable-drafts] The page path does not resolve: {}", e.getMessage());
            return Optional.empty();
        }
        if (page == null || !page.isNodeType(PAGE) || !siteKey.equals(page.getResolveSite().getSiteKey())) {
            return Optional.empty();
        }
        JCRNodeWrapper form = JCRSessionFactory.getInstance().getCurrentUserSession(DraftStore.LIVE).getNodeByIdentifier(formId);
        return showsForm(page, form) ? syntax : Optional.empty();
    }

    private static boolean showsForm(JCRNodeWrapper page, JCRNodeWrapper form) throws RepositoryException {
        String below = page.getPath() + "/";
        if (form.getPath().startsWith(below)) {
            return true;
        }
        return referencedFrom(form.getReferences(), below) || referencedFrom(form.getWeakReferences(), below);
    }

    private static boolean referencedFrom(PropertyIterator references, String below) throws RepositoryException {
        while (references.hasNext()) {
            if (references.nextProperty().getParent().getPath().startsWith(below)) {
                return true;
            }
        }
        return false;
    }
}
